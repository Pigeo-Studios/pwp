package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.build.BuildStages;
import com.pigeostudios.pwp.warfare.build.StructureFire;
import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.entity.AGS30Entity;
import com.pigeostudios.pwp.warfare.entity.M2BrowningEntity;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.vehicles.VehicleRearm;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

// Сущность станции техники
// Строится лопатой (стадии 0-2), после постройки раз в секунду пополняет боезапас
// M2/AGS и лоудаут техники в радиусе 10 блоков, чинит повреждённые предметы.
// Готовая станция разбирается лопатой: при демонтаже стадии идут в обратном порядке,
// по завершении возвращается 50 материалов в ближайший хаб команды.
// Спавн-бункер ФОБа (HabBlockEntity) — тот же каркас стройки/разбора/огня: наследник с другими крючками
// (что делает целым, сколько возвращает разбор, мишень огня, звук).
public class VehicleStationBlockEntity extends BlockEntity {
    public static final int MAX_PROGRESS = 3000;
    private int currentProgress = 0;
    private int activeDiggers = 0;
    private String teamOwner = "NEUTRAL";
    private int dismantleProgress = 0;
    private float dismantleMultiplier = 1.0F;
    private Object clientSoundRef = null;

    public VehicleStationBlockEntity(BlockPos pos, BlockState state) {
        super((BlockEntityType) ModBlocks.VEHICLE_STATION_BE.get(), pos, state);
    }

    /** Для наследников (спавн-бункер): свой тип блок-сущности, тот же каркас стройки. */
    protected VehicleStationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Мишень огня по постройке ({@code StructureFireEvents}). */
    public StructureFire.Target fireTarget() {
        return StructureFire.Target.VEHICLE_STATION;
    }

    /** Сколько стройки возвращает ФОБу полный разбор своими. */
    protected int dismantleRefund() {
        return 50;
    }

    /** Работа целой постройки раз в секунду (станция — ремонт и БК техники рядом). */
    protected void tickWorking(Level level, BlockPos pos) {
        tickResupply(level, pos, this);
    }

    /** Гудит ли целая постройка (звук станции). */
    protected boolean hasWorkSound() {
        return true;
    }

    public void addProgress() {
        if (this.currentProgress < MAX_PROGRESS) {
            this.activeDiggers++;
            this.setChanged();
        }
    }

    public void addCreativeProgress(int amount) {
        this.currentProgress = Math.min(MAX_PROGRESS, this.currentProgress + amount);
        this.setChanged();
    }

    /** Досыпать обратно: прогресс разбора уменьшается; true — было что досыпать. */
    public boolean undoDismantle(int amount) {
        if (this.dismantleProgress <= 0) return false;
        this.dismantleProgress = Math.max(0, this.dismantleProgress - amount);
        this.setChanged();
        if (this.level != null)
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);

        return true;
    }

    public void addDismantleProgress(boolean isEnemy) {
        if (this.dismantleProgress < MAX_PROGRESS) {
            this.activeDiggers++;
            this.dismantleMultiplier = isEnemy ? 0.5F : 1.0F;
            this.setChanged();
        }
    }

    public void addCreativeDismantleProgress() {
        this.dismantleProgress = Math.min(this.dismantleProgress + 50, MAX_PROGRESS);
        this.setChanged();
    }

    public float getPercentage() {
        boolean constructed = this.level != null
                && this.level.getBlockState(this.worldPosition).hasProperty(VehicleStationBlock.CONSTRUCTED)
                && (Boolean) this.level.getBlockState(this.worldPosition).getValue(VehicleStationBlock.CONSTRUCTED);
        if (constructed && this.dismantleProgress > 0) {
            return (float) this.dismantleProgress / (float) MAX_PROGRESS;
        }
        if (constructed) {
            return 1.0F;
        }
        return this.currentProgress / (float) MAX_PROGRESS;
    }

    public boolean isDismantling() {
        return this.dismantleProgress > 0;
    }

    public String getTeam() {
        return this.teamOwner;
    }

    public void setTeam(String team) {
        this.teamOwner =
                team == null || team.isBlank() ? "NEUTRAL" : team.trim().toUpperCase();
        this.setChanged();
        if (this.level != null) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    /** Износ от огня — как у стены ({@link WallBlockEntity#takeFire}): ниже полной стадии станция не работает. */
    public void takeFire(float wear) {
        if (!(this.level instanceof ServerLevel server)) return;
        int step = StructureFire.dismantleStep(wear, MAX_PROGRESS);
        if (step <= 0) return;
        BlockState state = this.getBlockState();
        boolean constructed =
                state.hasProperty(VehicleStationBlock.CONSTRUCTED) && state.getValue(VehicleStationBlock.CONSTRUCTED);
        if (!constructed) {
            this.currentProgress = Math.max(0, this.currentProgress - step);
            this.setChanged();
            server.sendBlockUpdated(this.worldPosition, state, state, 3);
            return;
        }
        this.dismantleProgress = Math.min(MAX_PROGRESS, this.dismantleProgress + step);
        this.setChanged();
        if (this.dismantleProgress >= MAX_PROGRESS) {
            this.dismantleMultiplier = 0.5F;
            this.handleDismantleComplete(server, this.worldPosition, state);
            return;
        }
        server.sendBlockUpdated(this.worldPosition, state, state, 3);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, VehicleStationBlockEntity entity) {
        if (level.isClientSide) {
            if (entity.hasWorkSound() && com.pigeostudios.pwp.warfare.item.EntrenchingToolItem.isOperational(state)) {
                entity.handleSoundClient();
            }
            return;
        }

        if (!(Boolean) state.getValue(VehicleStationBlock.CONSTRUCTED)) {
            tickConstruction(level, pos, state, entity);
            return;
        }

        boolean working = entity.activeDiggers > 0;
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

            if (entity.dismantleProgress >= MAX_PROGRESS) {
                entity.dismantleProgress = MAX_PROGRESS;
                entity.handleDismantleComplete(level, pos, state);
                return;
            }

            if (BuildStages.shouldSync(GameClock.worldTicks(level), working, false)) {
                level.sendBlockUpdated(pos, state, state, 3);
            }
        }

        // Стадии при разборке идут обратно; досыпали — стадия возвращается (и станция снова работает)
        int newStage = BuildStages.dismantling(entity.dismantleProgress, MAX_PROGRESS);
        if (state.getValue(VehicleStationBlock.BUILD_STAGE) != newStage) {
            level.setBlock(pos, (BlockState) state.setValue(VehicleStationBlock.BUILD_STAGE, newStage), 3);
        }

        entity.activeDiggers = 0;
        entity.dismantleMultiplier = 1.0F;

        if (GameClock.worldTicks(level) % 20L != 0L) {
            return;
        }

        entity.tickWorking(level, pos);
    }

    // Строительство станции лопатой со сменой стадий
    private static void tickConstruction(
            Level level, BlockPos pos, BlockState state, VehicleStationBlockEntity entity) {
        // чертёж — голограмма до первого удара лопатой (BuildStages.building)
        if (entity.activeDiggers > 0 || entity.currentProgress > 0) {
            boolean working = entity.activeDiggers > 0;
            if (entity.activeDiggers > 0) {
                float speed = entity.activeDiggers == 1
                        ? 1.0F
                        : (entity.activeDiggers == 2 ? 1.34F : (entity.activeDiggers == 3 ? 2.0F : 4.0F));
                float multiplier = ((Double) WarfareConfig.DIGGING_SPEED_MULTIPLIER.get()).floatValue();
                entity.currentProgress += (int) Math.ceil(speed * multiplier);
            }

            if (entity.currentProgress >= MAX_PROGRESS) {
                entity.currentProgress = MAX_PROGRESS;
                com.pigeostudios.pwp.warfare.stats.BuildCredit.completed(level, pos); // очки стройки (этап 4)
                level.setBlock(
                        pos,
                        (BlockState) ((BlockState) state.setValue(VehicleStationBlock.CONSTRUCTED, true))
                                .setValue(VehicleStationBlock.BUILD_STAGE, 2),
                        3);
            } else {
                int stage = BuildStages.building(entity.currentProgress, MAX_PROGRESS);
                if (state.getValue(VehicleStationBlock.BUILD_STAGE) != stage) {
                    level.setBlock(pos, (BlockState) state.setValue(VehicleStationBlock.BUILD_STAGE, stage), 3);
                }
            }

            if (BuildStages.shouldSync(GameClock.worldTicks(level), working, entity.currentProgress >= MAX_PROGRESS)) {
                level.sendBlockUpdated(pos, state, state, 3);
            }
        }

        entity.activeDiggers = 0;
    }

    // Пополнение боезапаса техники в радиусе 10 блоков
    private static void tickResupply(Level level, BlockPos pos, VehicleStationBlockEntity entity) {
        // недострой и станция, с которой разбор снял первую стадию, не чинят и не пополняют
        if (!com.pigeostudios.pwp.warfare.item.EntrenchingToolItem.isOperational(level.getBlockState(pos))) {
            return;
        }
        // пауза матча: станция не чинит и не пополняет (не тратит запас ФОБа, пока все стоят)
        if (level instanceof net.minecraft.server.level.ServerLevel sl
                && com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isPaused(sl)) {
            return;
        }

        boolean stationHasTeam =
                entity.teamOwner != null && !entity.teamOwner.isBlank() && !entity.teamOwner.equals("NEUTRAL");
        AABB area = new AABB(pos).inflate(10.0);
        List<Player> nearbyPlayers = level.getEntitiesOfClass(Player.class, area);

        // Машина — один раз за шаг, сколько бы её экипажа ни стояло рядом (раньше чинилась и пополнялась ×N);
        // плашку видит каждый член экипажа.
        java.util.Map<Entity, List<Player>> crews = new java.util.LinkedHashMap<>();
        for (Player p : nearbyPlayers) {
            if (p.getVehicle() == null) continue;
            crews.computeIfAbsent(p.getRootVehicle(), v -> new java.util.ArrayList<>())
                    .add(p);
        }

        for (java.util.Map.Entry<Entity, List<Player>> crewEntry : crews.entrySet()) {
            Entity vehicle = crewEntry.getKey();
            List<Player> crew = crewEntry.getValue();
            if (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(vehicle)) {
                continue; // остов не чинится и не пополняется
            }

            if (vehicle instanceof SupplyCrateEntity) {
                continue;
            }

            String vTeam;
            if (WarfareData.of(vehicle).contains(WarfareKeys.VEHICLE_TEAM)) {
                vTeam = WarfareData.of(vehicle).getString(WarfareKeys.VEHICLE_TEAM);
            } else {
                // машину без команды (стрельбище лобби, чужой мод) станция не «усыновляет»: командой она не становится
                vTeam = "";
            }

            if (vTeam == null || vTeam.isBlank()) {
                sendActionBar(
                        crew, Component.translatable("pwpwarfare.message.station_no_vehicle_team"), ChatFormatting.RED);
                continue;
            }

            vTeam = vTeam.trim();
            if (!stationHasTeam) {
                sendActionBar(crew, Component.translatable("pwpwarfare.message.station_no_team"), ChatFormatting.RED);
                continue;
            }

            if (!vTeam.equalsIgnoreCase(entity.teamOwner)) {
                sendActionBar(
                        crew,
                        Component.translatable("pwpwarfare.message.station_wrong_team", entity.teamOwner),
                        ChatFormatting.RED);
                continue;
            }

            // как в Squad: ремонт — за стройку ФОБа, пополнение БК — за боеприпасы; в мейне бесплатно
            boolean free = com.pigeostudios.pwp.warfare.events.MainZoneFireGuard.inAnyMainZone(vehicle);
            HubBlockEntity pool = free ? null : nearestHub(level, pos, entity.teamOwner);
            if (pool == null && !free) {
                sendActionBar(crew, Component.translatable("pwpwarfare.message.station_no_fob"), ChatFormatting.RED);
                continue;
            }
            // вторая своя станция рядом в тот же шаг машину не обслуживает (ремонт и БК не складываются, запас ФОБа
            // не списывается дважды); отметка — только после проверок команды и ФОБа выше
            long step = GameClock.worldTicks(level);
            Long servedAt = SERVED_AT.get(vehicle);
            if (servedAt != null && servedAt == step) continue;
            SERVED_AT.put(vehicle, step);
            boolean repaired = repair(vehicle, pool, free);

            boolean didAmmoUpdate = false;
            int shownCurrent = -1;
            int shownMax = -1;
            boolean canRearm = free || pool.getAmmo() >= REARM_STEP_COST;
            if (!canRearm) {
                sendActionBar(
                        crew,
                        Component.translatable(
                                repaired
                                        ? "pwpwarfare.message.station_repairing"
                                        : "pwpwarfare.message.station_no_ammo"),
                        repaired ? ChatFormatting.YELLOW : ChatFormatting.RED);
                continue;
            }

            if (vehicle instanceof M2BrowningEntity m2) {
                int cur = m2.getAmmoCount();
                shownMax = 200;
                if (cur < shownMax) {
                    m2.setAmmoCount(Math.min(shownMax, cur + 5));
                    didAmmoUpdate = true;
                }
                shownCurrent = m2.getAmmoCount();
            } else if (vehicle instanceof AGS30Entity ags) {
                int cur = ags.getAmmoCount();
                shownMax = 30;
                if (cur < shownMax) {
                    ags.setAmmoCount(Math.min(shownMax, cur + 1));
                    didAmmoUpdate = true;
                }
                shownCurrent = ags.getAmmoCount();
            }

            LoadoutResult loadoutResult = resupplyFromLoadout(vehicle);
            if (!free && (didAmmoUpdate || (loadoutResult != null && loadoutResult.changed))) {
                pool.consumeAmmo(REARM_STEP_COST);
            }
            if (loadoutResult != null && loadoutResult.targetTotal > 0) {
                didAmmoUpdate = didAmmoUpdate || loadoutResult.changed;
                if (shownMax == -1) {
                    shownCurrent = loadoutResult.currentTotal;
                    shownMax = loadoutResult.targetTotal;
                }
            }

            boolean[] repairedMags = new boolean[] {false};
            if (loadoutResult == null) {
                vehicle.getCapability(ForgeCapabilities.ITEM_HANDLER).ifPresent(h -> {
                    for (int i = 0; i < h.getSlots(); i++) {
                        ItemStack s = h.getStackInSlot(i);
                        if (s.isEmpty() || !s.isDamaged()) {
                            continue;
                        }
                        s.setDamageValue(0);
                        repairedMags[0] = true;
                    }
                });
            }

            if (shownMax != -1) {
                if (shownCurrent < shownMax) {
                    sendActionBar(
                            crew,
                            Component.translatable("pwpwarfare.message.station_resupplying", shownCurrent, shownMax),
                            ChatFormatting.YELLOW);
                    continue;
                }
                // БК полный, но корпус ещё чинится — так и сказать (раньше «боезапас полон» при идущем ремонте)
                sendActionBar(
                        crew,
                        Component.translatable(
                                repaired
                                        ? "pwpwarfare.message.station_repairing_full"
                                        : "pwpwarfare.message.station_ammo_full"),
                        repaired ? ChatFormatting.YELLOW : ChatFormatting.GREEN);
                continue;
            }

            if (didAmmoUpdate || repairedMags[0] || repaired) {
                sendActionBar(
                        crew,
                        Component.translatable("pwpwarfare.message.station_resupplying_generic"),
                        ChatFormatting.YELLOW);
                continue;
            }

            sendActionBar(crew, Component.translatable("pwpwarfare.message.station_ammo_full"), ChatFormatting.GREEN);
        }
    }

    /**
     * Машина → тик мира, в который её уже обслужила станция (только серверный поток; слабые ключи — ушедшая из мира
     * машина забывается сама).
     */
    private static final java.util.Map<Entity, Long> SERVED_AT = new java.util.WeakHashMap<>();

    /** Боеприпасы ФОБа за один шаг пополнения БК (раз в секунду, ~1% боекомплекта каждого слота). */
    static final int REARM_STEP_COST = 2;

    /** Здоровья за секунду ремонта на станции. */
    static final float REPAIR_HP_PER_SECOND = 20F;

    /** Ближайший построенный ФОБ своей команды в радиусе стройки — он платит за ремонт и БК. */
    private static HubBlockEntity nearestHub(Level level, BlockPos pos, String team) {
        WarfareWorldData data = WarfareWorldData.get((ServerLevel) level);
        double r = WarfareConfig.HUB_BUILD_RADIUS.get();
        HubBlockEntity best = null;
        double bestD = r * r;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || h.team == null || !h.team.equalsIgnoreCase(team)) continue;
            double d = h.pos.distSqr(pos);
            // горящая рация (FobRadio) за ремонт не платит
            if (d <= bestD && level.getBlockEntity(h.pos) instanceof HubBlockEntity hub && !hub.isBurning()) {
                best = hub;
                bestD = d;
            }
        }
        return best;
    }

    /** Ремонт машины SBW: до {@link #REPAIR_HP_PER_SECOND} в секунду, за стройку ФОБа (частично при нехватке). */
    private static boolean repair(Entity vehicle, HubBlockEntity pool, boolean free) {
        if (!(vehicle instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve)) return false;
        float missing = ve.getMaxHealth() - ve.getHealth();
        if (missing <= 0.01F) return false;
        float heal = Math.min(missing, REPAIR_HP_PER_SECOND);
        if (!free) {
            int cost = com.pigeostudios.pwp.warfare.build.FobSupply.repairCost(heal);
            int have = pool.getMaterials();
            if (have <= 0) return false;
            if (have < cost) {
                heal = com.pigeostudios.pwp.warfare.build.FobSupply.repairFor(have);
                cost = have;
            }
            pool.consumeMaterials(cost);
        }
        ve.setHealth(Math.min(ve.getMaxHealth(), ve.getHealth() + heal));
        return true;
    }

    // Восстановление лоудаута техники из сохранённого при спавне списка
    private static LoadoutResult resupplyFromLoadout(Entity vehicle) {
        if (!WarfareData.of(vehicle).contains(WarfareKeys.INITIAL_LOADOUT)) {
            return null;
        }

        ListTag loadoutTag = WarfareData.of(vehicle).getList(WarfareKeys.INITIAL_LOADOUT);
        if (loadoutTag.isEmpty()) {
            return null;
        }

        IItemHandler rawHandler =
                vehicle.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
        if (!(rawHandler instanceof IItemHandlerModifiable handler)) {
            return null;
        }

        LoadoutResult result = new LoadoutResult();
        for (int i = 0; i < loadoutTag.size(); i++) {
            CompoundTag itemTag = loadoutTag.getCompound(i);
            int slot = itemTag.getByte("Slot") & 0xFF;
            if (slot >= handler.getSlots()) {
                continue;
            }

            ItemStack targetStack = ItemStack.of(itemTag);
            if (targetStack.isEmpty()) {
                continue;
            }

            ItemStack currentStack = handler.getStackInSlot(slot);
            if (!currentStack.isEmpty() && !ItemStack.isSameItem(currentStack, targetStack)) {
                result.targetTotal += amount(targetStack);
                result.currentTotal += amount(currentStack);
                continue;
            }
            if (isAmmoBox(targetStack)) {
                rearmAmmoBox(handler, slot, targetStack, currentStack, result);
                continue;
            }

            int targetCount = targetStack.getCount();
            result.targetTotal += targetCount;
            int currentCount = currentStack.isEmpty() ? 0 : currentStack.getCount();
            int next = VehicleRearm.next(targetCount, currentCount);
            if (next != currentCount) {
                ItemStack newStack = targetStack.copy();
                newStack.setCount(next);
                handler.setStackInSlot(slot, newStack);
                result.changed = true;
            }
            result.currentTotal += next;
        }

        return result;
    }

    /** Коробка патронов SBW: запас — патроны по типу в NBT ({@link VehicleRearm#AMMO_KEYS}), а не число предметов. */
    private static boolean isAmmoBox(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return false;
        for (String key : VehicleRearm.AMMO_KEYS) {
            if (tag.contains(key, net.minecraft.nbt.Tag.TAG_INT)) return true;
        }
        return false;
    }

    /** Запас слота: патроны коробки или число предметов. */
    private static int amount(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        if (!isAmmoBox(stack)) return stack.getCount();
        int sum = 0;
        for (String key : VehicleRearm.AMMO_KEYS) sum += stack.getTag().getInt(key);
        return sum;
    }

    /** Шаг пополнения коробки: каждый тип патронов из сохранённой коробки — до её запаса. */
    private static void rearmAmmoBox(
            IItemHandlerModifiable handler, int slot, ItemStack target, ItemStack current, LoadoutResult result) {
        // SBW обнуляет ключ израсходованного типа, но коробку оставляет; пропавшую коробку кладём заново
        ItemStack box = current.isEmpty() ? target.copy() : current.copy();
        CompoundTag have = current.isEmpty() ? new CompoundTag() : current.getOrCreateTag();
        CompoundTag boxTag = box.getOrCreateTag();
        CompoundTag want = target.getTag();
        boolean changed = current.isEmpty();
        for (String key : VehicleRearm.AMMO_KEYS) {
            int goal = want.getInt(key);
            if (goal <= 0) continue;
            int cur = have.getInt(key);
            int next = VehicleRearm.next(goal, cur);
            boxTag.putInt(key, next);
            changed |= next != cur;
            result.targetTotal += goal;
            result.currentTotal += next;
        }
        if (changed) {
            handler.setStackInSlot(slot, box);
            result.changed = true;
        }
    }

    // Завершение разборки: возврат стройки (dismantleRefund) в ближайший хаб команды и удаление
    private void handleDismantleComplete(Level level, BlockPos pos, BlockState state) {
        if (level.getBlockState(pos).isAir()) return;
        if (this.dismantleMultiplier >= 1.0F)
            com.pigeostudios.pwp.warfare.stats.BuildCredit.dismantledByOwnTeam(level, pos);
        if (this.dismantleMultiplier >= 1.0F && level instanceof ServerLevel serverLevel) {
            // возврат — только построенному ФОБу своей команды в радиусе стройки и в том же измерении, иначе никуда
            HubBlockEntity hub =
                    com.pigeostudios.pwp.warfare.server.LogisticsService.nearbyFob(serverLevel, pos, this.teamOwner);
            if (hub != null) hub.addMaterials(this.dismantleRefund());
        }

        level.destroyBlock(pos, false);
    }

    private static void sendActionBar(Player player, Component msg, ChatFormatting color) {
        player.displayClientMessage(msg.copy().withStyle(color), true);
    }

    /** Плашка всему экипажу машины у станции. */
    private static void sendActionBar(List<Player> crew, Component msg, ChatFormatting color) {
        for (Player player : crew) sendActionBar(player, msg, color);
    }

    private void handleSoundClient() {
        DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> this.clientSoundRef = ClientHooks.playStationSound(this, this.clientSoundRef));
    }

    public void setRemoved() {
        if (this.level != null && this.level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.stopStationSound(this.clientSoundRef));
        }

        super.setRemoved();
    }

    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("BuildProgress", this.currentProgress);
        tag.putString("TeamOwner", this.teamOwner);
        tag.putInt("DismantleProgress", this.dismantleProgress);
    }

    public void load(CompoundTag tag) {
        super.load(tag);
        this.currentProgress = tag.getInt("BuildProgress");
        if (tag.contains("TeamOwner")) {
            String loaded = tag.getString("TeamOwner");
            this.teamOwner = loaded == null || loaded.isBlank()
                    ? "NEUTRAL"
                    : loaded.trim().toUpperCase();
        }

        if (tag.contains("DismantleProgress")) {
            this.dismantleProgress = tag.getInt("DismantleProgress");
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

    private static class LoadoutResult {
        boolean changed;
        int currentTotal;
        int targetTotal;
    }
}
