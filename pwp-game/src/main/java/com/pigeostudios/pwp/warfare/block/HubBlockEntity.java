package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.build.BuildStages;
import com.pigeostudios.pwp.warfare.build.FobDamage;
import com.pigeostudios.pwp.warfare.build.FobRadio;
import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

// Сущность блока передовой операционной базы
// Управляет прогрессом строительства, ресурсами и кулдаунами спауна техники
public class HubBlockEntity extends BlockEntity {
    // Максимальный прогресс строительства (2400 тиков)
    public static final int MAX_PROGRESS = 2400;
    private int currentProgress = 0;
    private int activeDiggers = 0;
    private String teamOwner = "NEUTRAL";
    // Количество строительных материалов (до 3000)
    /** Очки стройки («молоточки», NBT «Materials» — прежнее имя). */
    private int constructionMaterials = com.pigeostudios.pwp.warfare.build.FobSupply.START;
    /** Боеприпасы ФОБа (пополнение кита, мины, ПТУР) — отдельный пул (пункт 8, как в Squad). */
    private int ammoPoints = com.pigeostudios.pwp.warfare.build.FobSupply.START;
    // Кулдаун спауна АГС-30 (тики)
    public int cooldownAGS = 0;
    // Кулдаун спауна M2 Browning (тики)
    public int cooldownM2 = 0;
    // Кулдаун спауна миномёта (тики)
    public int cooldownMortar = 0;
    // Кулдаун спауна TOW (тики)
    public int cooldownTOW = 0;
    public boolean wasDismantled = false;
    private int dismantleProgress = 0;
    private float dismantleMultiplier = 1.0F;
    private Object clientSoundRef = null;
    /** Полученный урон от взрывов и пуль (NBT «Damage»), чинится лопатой. */
    private float damageTaken = 0F;
    /** Остаток прочности в процентах — клиенту (конфиг прочности у него может отличаться). */
    private int healthPercent = 100;

    public HubBlockEntity(BlockPos pos, BlockState state) {
        super((BlockEntityType) ModBlocks.HUB_BE.get(), pos, state);
    }

    public void addProgress() {
        if (this.currentProgress < 2400) {
            this.activeDiggers++;
        }
    }

    public void addCreativeProgress(int amount) {
        if (this.currentProgress < 2400) {
            this.currentProgress += amount;
            if (this.currentProgress >= 2400) {
                this.currentProgress = 2400;
            }
        }
    }

    /** Досыпать обратно: сначала разбор, потом урон от огня; true — было что чинить. */
    public boolean undoDismantle(int amount) {
        boolean sync = true;
        if (this.dismantleProgress > 0) {
            this.dismantleProgress = Math.max(0, this.dismantleProgress - amount);
        } else if (this.damageTaken > 0) {
            int max = WarfareConfig.FOB_HEALTH.get();
            float before = this.damageTaken;
            this.damageTaken = FobDamage.repair(before, amount, max);
            this.healthPercent = FobDamage.percent(this.damageTaken, max);
            sync = FobDamage.needsSync(before, this.damageTaken, max);
        } else {
            return false;
        }
        this.setChanged();
        if (sync && this.level != null)
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);

        return true;
    }

    /**
     * Урон от взрыва или пули (свои рацию не бьют — {@code StructureFireEvents}). Рация на нуле не исчезает, а горит
     * ({@link FobRadio}); горящую огнём больше не добить — только догорит или её отстроят.
     */
    public void takeDamage(ServerLevel level, float amount) {
        if (amount <= 0 || this.isRemoved() || this.isBurning()) return;
        int max = WarfareConfig.FOB_HEALTH.get();
        float before = this.damageTaken;
        this.damageTaken = Math.min(max, before + amount);
        this.healthPercent = FobDamage.percent(this.damageTaken, max);
        this.setChanged();
        if (FobRadio.atZero(this.wear())) {
            this.startBleed(level);
            return;
        }
        if (FobDamage.needsSync(before, this.damageTaken, max)) {
            level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
        this.alertUnderFire(level);
    }

    public int getHealthPercent() {
        return this.healthPercent;
    }

    public boolean isDamaged() {
        return this.healthPercent < 100;
    }

    public void addDismantleProgress(boolean isEnemy) {
        if (this.isBurning()) {
            // горящую рацию враг не копает (Squad); свои — сносят её без потери тикетов
            if (!isEnemy) this.bleedDiggers++;
            return;
        }
        if (this.dismantleProgress < 2400) {
            this.activeDiggers++;
            this.dismantleMultiplier = isEnemy ? 0.5F : 1.0F;
            this.setChanged();
        }
    }

    public void addCreativeDismantleProgress() {
        if (this.isBurning()) {
            this.bleedDig = FobRadio.BLEED_DIG_TICKS;
            return;
        }
        this.dismantleProgress = Math.min(this.dismantleProgress + 50, 2400);
        this.setChanged();
    }

    // ================================================================ рация как в Squad (FobRadio)

    /** До какого тика мира горит рация (NBT «BleedUntil»); 0 — не горит. */
    private long bleedUntil = 0L;
    /** Свои с лопатой (ЛКМ) по горящей рации в этот тик и сколько тиков уже сносят (в памяти). */
    private int bleedDiggers = 0;

    private int bleedDig = 0;

    /** Износ рации 0..1: подкоп/разбор лопатой + потерянная прочность ({@link FobRadio#wear}). */
    public float wear() {
        return FobRadio.wear(this.dismantleProgress, MAX_PROGRESS, this.healthPercent);
    }

    public boolean isBurning() {
        return this.bleedUntil > 0L;
    }

    /** Секунд до конца горения (клиенту — по тикам мира). */
    public int bleedSecondsLeft() {
        return this.level == null ? 0 : FobRadio.secondsLeft(GameClock.worldTicks(this.level), this.bleedUntil);
    }

    /** Можно ли спавниться по состоянию рации: достроена, не горит, прочность не ниже 75 %. */
    public boolean spawnAllowed() {
        boolean constructed = this.getBlockState().hasProperty(HubBlock.CONSTRUCTED)
                && this.getBlockState().getValue(HubBlock.CONSTRUCTED);
        return FobRadio.spawnAllowed(constructed, this.isBurning(), this.wear());
    }

    /** Враг довёл рацию до нуля — горит {@link FobRadio#BLEED_SECONDS} с; своим — тревога. */
    private void startBleed(ServerLevel level) {
        if (this.isBurning()) return;
        this.bleedUntil = FobRadio.bleedUntil(GameClock.worldTicks(level));
        this.bleedDig = 0;
        this.setChanged();
        level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        this.alertTeam(
                level,
                Component.translatable(
                        "pwpwarfare.msg.fob.burning",
                        this.worldPosition.getX(),
                        this.worldPosition.getZ(),
                        FobRadio.BLEED_SECONDS));
        this.syncSpawn(level, this.worldPosition);
    }

    /** Тик горящей рации: снесли свои / отстроили / догорела. */
    private void tickBleed(ServerLevel level, BlockPos pos, long now) {
        this.bleedDig = this.bleedDiggers > 0 ? this.bleedDig + 1 : Math.max(0, this.bleedDig - 1);
        this.bleedDiggers = 0;
        this.activeDiggers = 0;
        if (this.bleedDig >= FobRadio.BLEED_DIG_TICKS) {
            // свои снесли горящую рацию — без потери тикетов; очки — врагу, который довёл её до нуля
            this.wasDismantled = true;
            if (!"NEUTRAL".equals(this.teamOwner))
                com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get()
                        .recordStructureKilled(level, pos, this.teamOwner, true);
            level.destroyBlock(pos, false);
            return;
        }
        if (FobRadio.saved(this.wear())) {
            this.bleedUntil = 0L;
            this.setChanged();
            level.sendBlockUpdated(pos, this.getBlockState(), this.getBlockState(), 3);
            tellTeam(
                    level,
                    this.teamOwner,
                    Component.translatable("pwpwarfare.msg.fob.saved", pos.getX(), pos.getZ()),
                    ChatFormatting.GREEN);
            this.syncSpawn(level, pos);
            return;
        }
        if (now >= this.bleedUntil) {
            level.destroyBlock(pos, false); // догорела: тикеты, очки врагу, снос построек — HubBlock.onRemove
            return;
        }
        if (now % 10L == 0L) {
            level.sendParticles(
                    ParticleTypes.LARGE_SMOKE,
                    pos.getX() + 0.5,
                    pos.getY() + 1.0,
                    pos.getZ() + 0.5,
                    3,
                    0.3,
                    0.2,
                    0.3,
                    0.02);
            level.sendParticles(
                    ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 4, 0.3, 0.2, 0.3, 0.01);
        }
    }

    public void setTeam(String team) {
        this.teamOwner = team;
        this.setChanged();
        if (this.level != null) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    public String getTeam() {
        return this.teamOwner;
    }

    // Устанавливает кулдаун для указанного типа техники (1=AGS, 2=M2, 3=Mortar, 4=TOW)
    public void setCooldown(int type, int ticks) {
        if (type == 1) {
            this.cooldownAGS = ticks;
        }

        if (type == 2) {
            this.cooldownM2 = ticks;
        }

        if (type == 3) {
            this.cooldownMortar = ticks;
        }

        if (type == 4) {
            this.cooldownTOW = ticks;
        }

        this.setChanged();
        this.sendTeamData();
    }

    // Возвращает количество строительных материалов
    public int getMaterials() {
        return this.constructionMaterials;
    }

    // Тратит указанное количество материалов на постройку
    public void consumeMaterials(int amount) {
        this.constructionMaterials = Math.max(0, this.constructionMaterials - amount);
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
        }
    }

    public void addMaterials(int amount) {
        this.constructionMaterials =
                com.pigeostudios.pwp.warfare.build.FobSupply.add(this.constructionMaterials, amount);

        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
        }
    }

    public int getAmmo() {
        return this.ammoPoints;
    }

    public void consumeAmmo(int amount) {
        this.ammoPoints = Math.max(0, this.ammoPoints - Math.max(0, amount));
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
        }
    }

    public void addAmmo(int amount) {
        this.ammoPoints = com.pigeostudios.pwp.warfare.build.FobSupply.add(this.ammoPoints, amount);
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
        }
    }

    /**
     * Запасы ФОБа — в реестр и клиентам своей команды через SyncGameData ({@code HubInfo.materials/ammo}, фильтр по
     * команде): в общий тег блока, который получает всякий, кто прогрузил чанк, они не идут ({@link #getUpdateTag}).
     */
    /** Измерения, где запасы ФОБа изменились после последнего синка (снимает секундный validateAndSync). */
    private static final java.util.Set<String> SUPPLY_DIRTY = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** true — запасы ФОБа в измерении изменились с прошлого вызова; флаг снимается. */
    public static boolean takeSupplyDirty(String dimKey) {
        return SUPPLY_DIRTY.remove(dimKey);
    }

    private void syncHubMaterials() {
        if (this.level instanceof ServerLevel serverLevel) {
            WarfareWorldData data = WarfareWorldData.get(serverLevel);
            for (WarfareWorldData.HubInfo h : data.structures.hubs) {
                if (h.pos.equals(this.worldPosition)) {
                    boolean changed = h.materials != this.constructionMaterials || h.ammo != this.ammoPoints;
                    h.materials = this.constructionMaterials;
                    h.ammo = this.ammoPoints;
                    data.setDirty();
                    // клиентам — секундным GameLogicEvents.validateAndSync, а не сразу: пополнение и спавн у ФОБа
                    // меняют запасы почти каждый тик, а SyncGameData — полный пакет всем
                    if (changed)
                        SUPPLY_DIRTY.add(serverLevel.dimension().location().toString());
                    break;
                }
            }
        }
    }

    // Тик хаба: обновляет кулдауны, прогресс строительства и звуки на клиенте
    public static void tick(Level level, BlockPos pos, BlockState state, HubBlockEntity entity) {
        boolean needsSync = false;
        if (entity.cooldownAGS > 0) {
            entity.cooldownAGS--;
            if (entity.cooldownAGS == 0) {
                needsSync = true;
            }
        }

        if (entity.cooldownM2 > 0) {
            entity.cooldownM2--;
            if (entity.cooldownM2 == 0) {
                needsSync = true;
            }
        }

        if (entity.cooldownMortar > 0) {
            entity.cooldownMortar--;
            if (entity.cooldownMortar == 0) {
                needsSync = true;
            }
        }

        if (entity.cooldownTOW > 0) {
            entity.cooldownTOW--;
            if (entity.cooldownTOW == 0) {
                needsSync = true;
            }
        }

        if (!level.isClientSide && needsSync) {
            // кулдауны установок — только своей команде (общий тег их не несёт)
            entity.sendTeamData();
        }

        if (level.isClientSide) {
            // гул рации — у достроенной и не горящей
            if ((Boolean) state.getValue(HubBlock.CONSTRUCTED) && !entity.isBurning()) {
                entity.handleSoundClient();
            }
        } else if (!(Boolean) state.getValue(HubBlock.CONSTRUCTED)) {
            // чертёж — голограмма до первого удара лопатой (BuildStages.building), без мигания «чертёж → каркас»
            if (entity.activeDiggers > 0 || entity.currentProgress > 0) {
                boolean working = entity.activeDiggers > 0;
                if (entity.activeDiggers > 0) {
                    float speed = entity.activeDiggers == 1
                            ? 1.0F
                            : (entity.activeDiggers == 2 ? 1.34F : (entity.activeDiggers == 3 ? 2.0F : 4.0F));
                    float multiplier = ((Double) WarfareConfig.DIGGING_SPEED_MULTIPLIER.get()).floatValue();
                    speed *= multiplier;
                    entity.currentProgress = entity.currentProgress + (int) Math.ceil(speed);
                }

                if (entity.currentProgress >= 2400) {
                    entity.currentProgress = 2400;
                    // очки стройки (этап 4) и «ФОБ достроен» строителям и поставившему радио
                    com.pigeostudios.pwp.warfare.stats.BuildCredit.completedFob(level, pos, hubOwner(level, pos));
                    level.setBlock(
                            pos,
                            (BlockState) ((BlockState) state.setValue(HubBlock.CONSTRUCTED, true))
                                    .setValue(HubBlock.BUILD_STAGE, 2),
                            3);
                    if (!level.isClientSide) {
                        ((ServerLevel) level)
                                .sendParticles(
                                        ParticleTypes.CAMPFIRE_COSY_SMOKE,
                                        pos.getX() + 0.5,
                                        pos.getY() + 0.5,
                                        pos.getZ() + 0.5,
                                        50,
                                        1.2,
                                        0.5,
                                        1.2,
                                        0.05);
                        WarfareWorldData data = WarfareWorldData.get((ServerLevel) level);

                        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
                            if (h.pos.equals(pos)) {
                                h.constructed = true;
                                data.setDirty();
                                PacketHandler.sendToAllClients((ServerLevel) level, data);
                                // как в Squad: рация сама спавна не даёт — подсказка поставить спавн-бункер
                                if (com.pigeostudios.pwp.warfare.server.FobSpawnService.habNeeded(data, h.team)
                                        && com.pigeostudios.pwp.warfare.server.FobSpawnService.habOf(
                                                        data, pos, h.team, h.dimension)
                                                == null)
                                    tellTeam(
                                            (ServerLevel) level,
                                            h.team,
                                            Component.translatable(
                                                    "pwpwarfare.msg.fob.need_hab", pos.getX(), pos.getZ()),
                                            ChatFormatting.YELLOW);
                                break;
                            }
                        }
                    }
                } else {
                    int newStage = BuildStages.building(entity.currentProgress, MAX_PROGRESS);
                    if (state.getValue(HubBlock.BUILD_STAGE) != newStage) {
                        level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, newStage), 3);
                    }
                }

                if (BuildStages.shouldSync(
                        GameClock.worldTicks(level), working, entity.currentProgress >= MAX_PROGRESS)) {
                    level.sendBlockUpdated(pos, state, state, 3);
                }
            }

            entity.activeDiggers = 0;
        } else {
            ServerLevel sl = (ServerLevel) level;
            long now = GameClock.worldTicks(level);
            if (entity.isBurning()) {
                entity.tickBleed(sl, pos, now);
                return;
            }
            boolean working = entity.activeDiggers > 0;
            if (working) {
                float speed = entity.activeDiggers == 1
                        ? 1.0F
                        : (entity.activeDiggers == 2 ? 1.34F : (entity.activeDiggers == 3 ? 2.0F : 4.0F));
                float multiplier = ((Double) WarfareConfig.DIGGING_SPEED_MULTIPLIER.get()).floatValue();
                speed *= multiplier;
                speed *= entity.dismantleMultiplier;
                entity.dismantleProgress = Math.min(MAX_PROGRESS, entity.dismantleProgress + (int) Math.ceil(speed));
                entity.setChanged();
            }

            float wear = entity.wear();
            if (FobRadio.atZero(wear)) {
                if (entity.dismantleMultiplier < 1.0F) {
                    // враг довёл рацию до нуля — не исчезает, а горит (Squad)
                    entity.startBleed(sl);
                } else {
                    // свои разобрали целиком — сразу и без тикетов
                    entity.handleDismantleComplete(level, pos, state);
                    entity.activeDiggers = 0;
                    entity.dismantleMultiplier = 1.0F;
                    return;
                }
            } else if (BuildStages.shouldSync(now, working, false)) {
                level.sendBlockUpdated(pos, state, state, 3);
            }

            // Вид — по износу рации (подкоп + огонь), обратно стройке; починили — стадия возвращается.
            // Старые сейвы (построен, стадия 0, износа нет) — тоже сюда: полная стадия.
            int newStage = BuildStages.dismantling(Math.round(wear * MAX_PROGRESS), MAX_PROGRESS);
            if (state.getValue(HubBlock.BUILD_STAGE) != newStage) {
                level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, newStage), 3);
            }
            entity.syncSpawn(sl, pos);

            // враг подкапывает радио — тревога команде ФОБа, как в Squad (этап 17e)
            if (entity.activeDiggers > 0 && entity.dismantleMultiplier < 1.0F) {
                entity.alertDigging(sl, pos);
            }
            entity.activeDiggers = 0;
            entity.dismantleMultiplier = 1.0F;
        }
    }

    /** Последнее «спавн по рации можно», записанное в реестр (null — после загрузки ещё не сверяли). */
    private Boolean spawnOn = null;

    /**
     * Спавн на ФОБе по состоянию рации ({@link FobRadio#spawnAllowed}) — в {@code HubInfo.isBlocked} через {@code
     * FobSpawnService} (там же спавн-бункер и враги рядом): экран возрождения и карта видят ФОБ заблокированным.
     * Своим — строка в чат.
     */
    private void syncSpawn(ServerLevel level, BlockPos pos) {
        boolean now = this.spawnAllowed();
        if (this.spawnOn != null && this.spawnOn == now) return;
        boolean announce = this.spawnOn != null;
        this.spawnOn = now;
        // рация, спавн-бункер и враги — одно правило FobSpawn
        com.pigeostudios.pwp.warfare.server.FobSpawnService.refreshAt(level, pos);
        // горение объявляет startBleed; здесь — «повреждён» и «снова работает»
        if (announce && !this.isBurning() && !"NEUTRAL".equals(this.teamOwner)) {
            String key = now ? "pwpwarfare.msg.fob.online" : "pwpwarfare.msg.fob.offline";
            tellTeam(
                    level,
                    this.teamOwner,
                    Component.translatable(key, pos.getX(), pos.getZ()),
                    now ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        }
    }

    /** Последняя тревога «ФОБ подкапывают» (серверные тики, в памяти). */
    private long lastDigAlert = Long.MIN_VALUE;

    private static final long DIG_ALERT_TICKS = 20L * 15L;

    private void alertDigging(ServerLevel level, BlockPos pos) {
        long now = GameClock.serverTicks(level.getServer());
        if (now - this.lastDigAlert < DIG_ALERT_TICKS) return;
        this.lastDigAlert = now;
        int percent = Math.min(100, this.dismantleProgress * 100 / 2400);
        this.alertTeam(
                level, Component.translatable("pwpwarfare.msg.fob.under_attack", pos.getX(), pos.getZ(), percent));
    }

    /** Последняя тревога «ФОБ под огнём» (серверные тики, в памяти). */
    private long lastFireAlert = Long.MIN_VALUE;

    private void alertUnderFire(ServerLevel level) {
        long now = GameClock.serverTicks(level.getServer());
        if (this.lastFireAlert != Long.MIN_VALUE && now - this.lastFireAlert < DIG_ALERT_TICKS) return;
        this.lastFireAlert = now;
        this.alertTeam(
                level,
                Component.translatable(
                        "pwpwarfare.msg.fob.under_fire",
                        this.worldPosition.getX(),
                        this.worldPosition.getZ(),
                        this.healthPercent));
    }

    private void alertTeam(ServerLevel level, net.minecraft.network.chat.MutableComponent text) {
        String team = this.getTeam();
        Component msg = text.withStyle(ChatFormatting.RED);
        for (net.minecraft.server.level.ServerPlayer p :
                level.getServer().getPlayerList().getPlayers()) {
            if (p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(team)) {
                p.sendSystemMessage(msg);
                p.displayClientMessage(msg, true);
            }
        }
    }

    private void handleSoundClient() {
        DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> this.clientSoundRef = ClientHooks.playHubSound(this, this.clientSoundRef));
    }

    private void handleDismantleComplete(Level level, BlockPos pos, BlockState state) {
        if (level.getBlockState(pos).isAir()) return;
        if (level instanceof ServerLevel serverLevel) {
            WarfareWorldData data = WarfareWorldData.get(serverLevel);
            String hubTeam = this.getTeam();

            if (this.dismantleMultiplier >= 1.0F) {
                this.wasDismantled = true;
                com.pigeostudios.pwp.warfare.stats.BuildCredit.dismantledByOwnTeam(level, pos);
                com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get().forgetStructure(level, pos);
                // как в Squad: свои разобрали рацию — без потери тикетов (fobDismantlePenalty, по умолчанию 0)
                int penalty = data.match.ticketCost(WarfareConfig.FOB_DISMANTLE_PENALTY.get());
                if (!hubTeam.equals("NEUTRAL") && penalty > 0) {
                    if (hubTeam.equalsIgnoreCase("BLUE")) {
                        data.match.blueTickets = Math.max(0, data.match.blueTickets - penalty);
                        tellTeam(
                                serverLevel,
                                "BLUE",
                                Component.translatable("pwpwarfare.msg.fob.dismantled.blue", penalty),
                                ChatFormatting.BLUE);
                    } else if (hubTeam.equalsIgnoreCase("RED")) {
                        data.match.redTickets = Math.max(0, data.match.redTickets - penalty);
                        tellTeam(
                                serverLevel,
                                "RED",
                                Component.translatable("pwpwarfare.msg.fob.dismantled.red", penalty),
                                ChatFormatting.RED);
                    }
                    data.setDirty();
                    PacketHandler.sendToAllClients(serverLevel, data);
                }
            }
        }

        level.destroyBlock(pos, false);
    }

    // Потери (ФОБ, ралли, тикеты) — только своей команде и наблюдателям: враг о них не узнаёт
    /** Кто поставил радио (uuid из реестра ФОБов) или "". */
    static String hubOwner(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl)) return "";
        for (WarfareWorldData.HubInfo h : WarfareWorldData.get(sl).structures.hubs) {
            if (h.pos.equals(pos)) return h.owner == null ? "" : h.owner;
        }
        return "";
    }

    private static void tellTeam(ServerLevel level, String team, Component text, ChatFormatting color) {
        PacketHandler.tellTeam(level.getServer(), team, text.copy().withStyle(color));
    }

    public void setRemoved() {
        if (this.level != null && this.level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.stopHubSound(this.clientSoundRef));
        }

        super.setRemoved();
    }

    public float getPercentage() {
        boolean constructed = this.level != null
                && this.level.getBlockState(this.worldPosition).hasProperty(HubBlock.CONSTRUCTED)
                && (Boolean) this.level.getBlockState(this.worldPosition).getValue(HubBlock.CONSTRUCTED);
        if (constructed && this.dismantleProgress > 0) {
            return (float) this.dismantleProgress / 2400.0F;
        }
        if (constructed) {
            return 1.0F;
        }
        return this.currentProgress / 2400.0F;
    }

    public boolean isDismantling() {
        return this.dismantleProgress > 0;
    }

    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("BuildProgress", this.currentProgress);
        tag.putString("TeamOwner", this.teamOwner);
        tag.putInt("Materials", this.constructionMaterials);
        tag.putInt("Ammo", this.ammoPoints);
        tag.putInt("CooldownAGS", this.cooldownAGS);
        tag.putInt("CooldownM2", this.cooldownM2);
        tag.putInt("CooldownMortar", this.cooldownMortar);
        tag.putInt("CooldownTOW", this.cooldownTOW);
        tag.putInt("DismantleProgress", this.dismantleProgress);
        tag.putFloat("Damage", this.damageTaken);
        tag.putInt("HealthPercent", this.healthPercent);
        tag.putLong("BleedUntil", this.bleedUntil);
    }

    public void load(CompoundTag tag) {
        super.load(tag);
        this.currentProgress = tag.getInt("BuildProgress");
        if (tag.contains("TeamOwner")) {
            this.teamOwner = tag.getString("TeamOwner");
        }

        if (tag.contains("Materials")) {
            this.constructionMaterials = tag.getInt("Materials");
        }
        if (tag.contains("Ammo")) {
            this.ammoPoints = tag.getInt("Ammo");
        }

        if (tag.contains("CooldownAGS")) {
            this.cooldownAGS = tag.getInt("CooldownAGS");
        }

        if (tag.contains("CooldownM2")) {
            this.cooldownM2 = tag.getInt("CooldownM2");
        }

        if (tag.contains("CooldownMortar")) {
            this.cooldownMortar = tag.getInt("CooldownMortar");
        }

        if (tag.contains("CooldownTOW")) {
            this.cooldownTOW = tag.getInt("CooldownTOW");
        }

        if (tag.contains("DismantleProgress")) {
            this.dismantleProgress = tag.getInt("DismantleProgress");
        }

        if (tag.contains("HealthPercent")) {
            this.damageTaken = tag.getFloat("Damage");
            this.healthPercent = tag.getInt("HealthPercent");
        }
        this.bleedUntil = tag.getLong("BleedUntil");
    }

    /**
     * Общий тег клиенту — его получает всякий, кто прогрузил чанк, и враг тоже (мимо фильтра ФОБов в SyncGameData).
     * Только то, что видно глазом или нужно всем для подсказок у прицела: команда, ход стройки и разбора (стадия видна
     * моделью), прочность (по ней же стадия износа) и горение (огонь и дым видны). Запасы стройки и патронов —
     * своей команде через SyncGameData ({@code HubInfo}), кулдауны установок — {@link #sendTeamData}. Диск — полный
     * {@link #saveAdditional}.
     */
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("BuildProgress", this.currentProgress);
        tag.putString("TeamOwner", this.teamOwner);
        tag.putInt("DismantleProgress", this.dismantleProgress);
        tag.putInt("HealthPercent", this.healthPercent);
        tag.putLong("BleedUntil", this.bleedUntil);
        return tag;
    }

    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Полный тег (с кулдаунами установок) одному игроку: свой открыл меню ФОБа ({@code HubBlock.use}). */
    public void sendTeamData(ServerPlayer player) {
        if (player.connection == null) return;
        player.connection.send(ClientboundBlockEntityDataPacket.create(this, be -> be.saveWithoutMetadata()));
    }

    /**
     * Полный тег своей команде (и модератору-наблюдателю) из тех, у кого чанк рации прогружен: кулдауны установок
     * сменились. Клиент берёт из пакета только пришедшие ключи ({@link #load}), общий тег их не затирает.
     */
    private void sendTeamData() {
        if (!(this.level instanceof ServerLevel sl)) return;
        for (ServerPlayer p : sl.getChunkSource().chunkMap.getPlayers(new ChunkPos(this.worldPosition), false)) {
            if (TeamVisibility.visible(this.teamOwner, PacketHandler.viewerKey(p))) this.sendTeamData(p);
        }
    }
}
