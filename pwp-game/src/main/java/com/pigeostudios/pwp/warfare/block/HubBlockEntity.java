package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.build.FobDamage;
import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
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

    /** Урон от взрыва или пули; на нуле радио уничтожено (штраф и сообщение — {@code HubBlock.onRemove}). */
    public void takeDamage(ServerLevel level, float amount) {
        if (amount <= 0 || this.isRemoved()) return;
        int max = WarfareConfig.FOB_HEALTH.get();
        float before = this.damageTaken;
        this.damageTaken = before + amount;
        this.healthPercent = FobDamage.percent(this.damageTaken, max);
        this.setChanged();
        if (this.damageTaken >= max) {
            level.destroyBlock(this.worldPosition, false);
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
        if (this.dismantleProgress < 2400) {
            this.activeDiggers++;
            this.dismantleMultiplier = isEnemy ? 0.5F : 1.0F;
            this.setChanged();
        }
    }

    public void addCreativeDismantleProgress() {
        this.dismantleProgress = Math.min(this.dismantleProgress + 50, 2400);
        this.setChanged();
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
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    public void addMaterials(int amount) {
        this.constructionMaterials =
                com.pigeostudios.pwp.warfare.build.FobSupply.add(this.constructionMaterials, amount);

        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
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
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    public void addAmmo(int amount) {
        this.ammoPoints = com.pigeostudios.pwp.warfare.build.FobSupply.add(this.ammoPoints, amount);
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.syncHubMaterials();
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    private void syncHubMaterials() {
        if (this.level instanceof ServerLevel serverLevel) {
            WarfareWorldData data = WarfareWorldData.get(serverLevel);
            for (WarfareWorldData.HubInfo h : data.structures.hubs) {
                if (h.pos.equals(this.worldPosition)) {
                    h.materials = this.constructionMaterials;
                    h.ammo = this.ammoPoints;
                    data.setDirty();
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
            level.sendBlockUpdated(pos, state, state, 3);
        }

        if (level.isClientSide) {
            if ((Boolean) state.getValue(HubBlock.CONSTRUCTED)) {
                entity.handleSoundClient();
            }
        } else if (!(Boolean) state.getValue(HubBlock.CONSTRUCTED)) {
            if (state.getValue(HubBlock.BUILD_STAGE) == 0) {
                level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, 1), 3);
            }

            if (entity.activeDiggers > 0 || entity.currentProgress > 0) {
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
                                break;
                            }
                        }
                    }
                } else {
                    int newStage = entity.currentProgress >= 1200 ? 2 : 1;
                    if (state.getValue(HubBlock.BUILD_STAGE) != newStage) {
                        level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, newStage), 3);
                    }
                }

                if (GameClock.worldTicks(level) % 5L == 0L || entity.currentProgress >= 2400) {
                    level.sendBlockUpdated(pos, state, state, 3);
                }
            }

            entity.activeDiggers = 0;
        } else {
            // Миграция старых сейвов: построенный хаб без стадии -> полная стадия
            if (state.getValue(HubBlock.BUILD_STAGE) == 0 && entity.dismantleProgress == 0) {
                level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, 2), 3);
            }

            if (entity.activeDiggers > 0 || entity.dismantleProgress > 0) {
                if (entity.activeDiggers > 0) {
                    float speed = entity.activeDiggers == 1
                            ? 1.0F
                            : (entity.activeDiggers == 2 ? 1.34F : (entity.activeDiggers == 3 ? 2.0F : 4.0F));
                    float multiplier = ((Double) WarfareConfig.DIGGING_SPEED_MULTIPLIER.get()).floatValue();
                    speed *= multiplier;
                    speed *= entity.dismantleMultiplier;
                    entity.dismantleProgress = entity.dismantleProgress + (int) Math.ceil(speed);
                    entity.setChanged();
                }

                if (entity.dismantleProgress >= 2400) {
                    entity.dismantleProgress = 2400;
                    entity.handleDismantleComplete(level, pos, state);
                } else {
                    // Стадии при разборке идут в обратном порядке
                    int newStage = entity.dismantleProgress >= 1600 ? 0 : (entity.dismantleProgress >= 800 ? 1 : 2);
                    if (state.getValue(HubBlock.BUILD_STAGE) != newStage) {
                        level.setBlock(pos, (BlockState) state.setValue(HubBlock.BUILD_STAGE, newStage), 3);
                    }
                }

                if (GameClock.worldTicks(level) % 5L == 0L || entity.dismantleProgress >= 2400) {
                    level.sendBlockUpdated(pos, state, state, 3);
                }
            }

            // враг подкапывает радио — тревога команде ФОБа, как в Squad (этап 17e)
            if (entity.activeDiggers > 0 && entity.dismantleMultiplier < 1.0F && level instanceof ServerLevel sl) {
                entity.alertDigging(sl, pos);
            }
            entity.activeDiggers = 0;
            entity.dismantleMultiplier = 1.0F;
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
                if (!hubTeam.equals("NEUTRAL")) {
                    int penalty = 10;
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
    }

    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        this.saveAdditional(tag);
        return tag;
    }

    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
