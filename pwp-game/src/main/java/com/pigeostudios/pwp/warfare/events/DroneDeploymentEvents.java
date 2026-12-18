package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKey;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.network.PacketDroneDeployState;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

// Система деплоя дронов uncomplicated-fpv (FPV/Mavic).
//
// Штатный спавн UFPV (мгновенный useOn предмета) блокируется на сервере —
// вместо него канальный деплой: ПКМ по земле дроном в руке -> проверки ->
// дрон сразу спавнится в точке (лежит, неуязвим, флаг WARFARE_DroneDeploying),
// установка занимает DRONE_DEPLOY_TIME_TICKS -> готов: полный боезапас,
// энергия, теги команды/владельца.
//
// Анти-абьюз:
// - Разбор дрона (снифт+ПКМ пустой рукой, возврат предмета) запрещён.
// - Кулдаун 45с ОТ СТАРТА установки (потеря дрона его не продлевает).
// - Лимит активных: DRONE_MAX_ACTIVE_PER_PLAYER всего, DRONE_MAX_ACTIVE_PER_TYPE
//   на тип (1 FPV + 1 мавик одновременно).
// - Отмена (сдвиг/смерть/смена предмета/выход) = потеря предмета.
// - Брошенный дрон (на земле без управления) — авто-деспаун.
// - Чанк-страховка: управляемый дрон в чанке, который не тикается ->
//   принудительный обрыв связи (handleSignalLoss) + дисконнект монитора.
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public class DroneDeploymentEvents {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(DroneDeploymentEvents.class);
    private static final String[] DRONE_ENTITY_IDS = {
        "uncomplicatedfpv:fpv_drone", "uncomplicatedfpv:mavic_drone_no_drop", "uncomplicatedfpv:mavic_drone_with_drop"
    };
    private static final Set<String> DRONE_ITEMS = Set.of(
            "uncomplicatedfpv:fpv_drone",
            "uncomplicatedfpv:mavic_drone_no_drop",
            "uncomplicatedfpv:mavic_drone_with_drop");

    // persistentData игрока
    private static final WarfareKey<String> P_DEPLOY_TYPE = WarfareKeys.DRONE_DEPLOY_TYPE;
    private static final WarfareKey<Long> P_DEPLOY_START = WarfareKeys.DRONE_DEPLOY_START;
    private static final WarfareKey<Double> P_DEPLOY_X = WarfareKeys.DRONE_DEPLOY_X;
    private static final WarfareKey<Double> P_DEPLOY_Y = WarfareKeys.DRONE_DEPLOY_Y;
    private static final WarfareKey<Double> P_DEPLOY_Z = WarfareKeys.DRONE_DEPLOY_Z;
    private static final WarfareKey<Integer> P_DEPLOY_ENTITY = WarfareKeys.DRONE_DEPLOY_ENTITY;
    // Канал перезарядки мавика дрон-подсумком
    private static final WarfareKey<String> P_RELOAD_TYPE = WarfareKeys.DRONE_RELOAD_TYPE;
    private static final WarfareKey<Long> P_RELOAD_START = WarfareKeys.DRONE_RELOAD_START;
    private static final WarfareKey<Double> P_RELOAD_X = WarfareKeys.DRONE_RELOAD_X;
    private static final WarfareKey<Double> P_RELOAD_Y = WarfareKeys.DRONE_RELOAD_Y;
    private static final WarfareKey<Double> P_RELOAD_Z = WarfareKeys.DRONE_RELOAD_Z;
    private static final WarfareKey<Integer> P_RELOAD_ENTITY = WarfareKeys.DRONE_RELOAD_ENTITY;

    // persistentData дрона
    private static final WarfareKey<Boolean> E_DEPLOYING = WarfareKeys.DRONE_DEPLOYING;
    private static final WarfareKey<String> E_OWNER = WarfareKeys.DRONE_OWNER;
    private static final WarfareKey<Integer> E_IDLE_TICKS = WarfareKeys.DRONE_IDLE_TICKS;
    private static final WarfareKey<String> E_TEAM = WarfareKeys.VEHICLE_TEAM;
    private static final WarfareKey<String> E_TYPE = WarfareKeys.VEHICLE_TYPE;
    private static final WarfareKey<Integer> E_FALLBACK_TICKS = WarfareKeys.DRONE_FALLBACK_TICKS;

    private static final Set<String> DRONE_KITS = Set.of("Drone Operator", "Scout");

    private DroneDeploymentEvents() {}

    // ===== Блокировка штатного спавна UFPV + старт деплоя =====

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (itemId == null || !DRONE_ITEMS.contains(itemId.toString())) return;

        // Штатный useOn UFPV не должен сработать ни на одной стороне.
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player.level() instanceof ServerLevel serverLevel)) return;
        if (player instanceof FakePlayer || !(player instanceof ServerPlayer serverPlayer)) return;

        if (event.getPos() == null || event.getFace() == null) return;
        startDeploy(serverPlayer, serverLevel, stack, event.getPos().relative(event.getFace()), itemId.toString());
    }

    private static void startDeploy(
            ServerPlayer player, ServerLevel level, ItemStack stack, BlockPos placePos, String droneId) {
        if (!isDroneEntity(droneId)) return;

        // Игра должна идти.
        WarfareWorldData data = WarfareWorldData.get(level);
        if (!data.match.isGameStarted && !player.isCreative()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.match.not_started")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }

        // Мейн-зона: установка дрона (снаряжается ракетой/гранатами) приравнена
        // к стрельбе — тот же гейт MainZoneFireGuard, что и у всего оружия.
        if (MainZoneFireGuard.isFireBlocked(player)) {
            MainZoneFireGuard.notifyBlocked(player);
            return;
        }

        // Кит: только оператор дрона / разведчик.
        if (!player.isCreative()) {
            String kit = KitUtil.getEffectiveKit(player);
            if (!DRONE_KITS.contains(kit)) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.role_required")
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
                return;
            }
        }

        // Уже деплоим — проверка РАНЬШЕ кулдауна (спам ПКМ во время установки
        // не должен показывать «Кулдаун» вместо «Установка уже идёт»).
        if (!WarfareData.of(player).getString(P_DEPLOY_TYPE).isEmpty()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.deploy_in_progress")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }

        // Кулдаун от старта установки. Время — МИРОВОЕ (GameClock.worldTicks(level), тики
        // сохраняются в level.dat): серверный tickCount сбрасывается при рестарте
        // сервера/матча, а cdUntil в persistentData игрока переживает рестарт —
        // после него tickCount мал, cdUntil велик, и кулдаун «висел» бесконечно.
        // Каждый новый деплой ПЕРЕЗАПИСЫВАЕТ cdUntil абсолютным значением
        // (gameTime + CD) — обновление, а не прибавление к старому значению.
        // ВАЖНО: это НЕ тот же gameTime, что в P_DEPLOY_START — прогресс деплоя
        // считает elapsed от серверного tickCount (сессионно, чистится при логине).
        long now = GameClock.worldTicks(level);
        // Кулдаун у FPV и Mavic свой (раньше общий: поставил Mavic — FPV ждёт 45 с)
        WarfareKey<Long> cdKey = cooldownKey(droneId);
        long cdUntil = WarfareData.of(player).getLong(cdKey);
        if (!player.isCreative() && now < cdUntil) {
            long sec = (cdUntil - now) / 20L;
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.deploy_cooldown", sec)
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        // Прогресс установки — ОТДЕЛЬНЫЙ источник: серверный tickCount (сессия).
        // НЕ GameClock.worldTicks(level) — иначе elapsed = tick - start вечно отрицательный
        // и установка зависает на полном прогрессе (инцидент 06.08.2026).
        long deployStartTick = GameClock.serverTicks(level.getServer());

        // Лимиты активных дронов.
        int activeTotal = 0;
        int activeType = 0;
        String ownerUuid = player.getStringUUID();
        String deployType = droneId;
        // Свой старый дрон, что просто лежит на земле (не летит, им не управляют), — на лимите не мешает новому:
        // раньше забытый где-то FPV держал лимит «1 на тип», и поставить новый было нельзя, пока не дойдёшь до старого.
        Entity spareSameType = null;
        Entity spareAny = null;
        for (Entity e : level.getEntities().getAll()) {
            if (!WarfareData.of(e).contains(E_OWNER)) continue;
            if (!ownerUuid.equals(WarfareData.of(e).getString(E_OWNER))) continue;
            activeTotal++;
            ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            boolean sameType = eid != null && eid.toString().equals(deployType);
            if (sameType) activeType++;
            boolean spare = e.onGround()
                    && !WarfareData.of(e).getBoolean(E_DEPLOYING)
                    && !com.pigeostudios.pwp.warfare.util.DroneCompat.isPiloted(e);
            if (spare && sameType && spareSameType == null) spareSameType = e;
            if (spare && spareAny == null) spareAny = e;
        }
        if (activeType >= WarfareConfig.DRONE_MAX_ACTIVE_PER_TYPE.get() && spareSameType != null) {
            retireDrone(player, spareSameType);
            activeType--;
            activeTotal--;
            if (spareAny == spareSameType) spareAny = null;
        }
        if (activeTotal >= WarfareConfig.DRONE_MAX_ACTIVE_PER_PLAYER.get() && spareAny != null) {
            retireDrone(player, spareAny);
            activeTotal--;
        }
        if (activeTotal >= WarfareConfig.DRONE_MAX_ACTIVE_PER_PLAYER.get()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.too_many")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (activeType >= WarfareConfig.DRONE_MAX_ACTIVE_PER_TYPE.get()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.type_active")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }

        // Спавн дрона в точке установки (на земле).
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(droneId));
        if (type == null) return;

        // Точка — там, куда кликнул игрок, на первой опоре под ней. Раньше бралась верхушка карты высот колонки:
        // под крышей, навесом или деревом дрон появлялся НА крыше/листве, а на открытом месте — в блоке над землёй.
        double x = placePos.getX() + 0.5;
        double z = placePos.getZ() + 0.5;
        double y = groundY(level, placePos);
        if (!level.noCollision(type.getDimensions().makeBoundingBox(x, y, z))) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.no_space")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        Entity drone = type.create(level);
        if (drone == null) return;
        drone.setPos(x, y, z);
        drone.setYRot(player.getYRot() + 180.0F);

        WarfareData.of(drone).putBoolean(E_DEPLOYING, true);
        WarfareData.of(drone).putString(E_OWNER, ownerUuid);
        WarfareData.of(drone).putInt(E_IDLE_TICKS, 0);
        drone.setInvulnerable(true);
        level.addFreshEntity(drone);

        // Предмет тратится сразу.
        if (!player.isCreative()) {
            ItemStack main = player.getMainHandItem();
            if (!main.isEmpty()) main.shrink(1);
        }

        // Состояние деплоя.
        WarfareData.of(player).putString(P_DEPLOY_TYPE, droneId);
        WarfareData.of(player).putLong(P_DEPLOY_START, deployStartTick);
        WarfareData.of(player).putDouble(P_DEPLOY_X, x);
        WarfareData.of(player).putDouble(P_DEPLOY_Y, y);
        WarfareData.of(player).putDouble(P_DEPLOY_Z, z);
        WarfareData.of(player).putInt(P_DEPLOY_ENTITY, drone.getId());

        // Кулдаун СЧИТАЕТСЯ ОТ СТАРТА установки (потеря дрона его не продлевает).
        if (!player.isCreative()) {
            WarfareData.of(player).putLong(cdKey, now + WarfareConfig.DRONE_DEPLOY_CD_TICKS.get());
        }

        level.playSound(null, x, y, z, sound("pwpwarfare:drone_deploy_start"), SoundSource.PLAYERS, 1.0F, 1.0F);
        sendDeployState(player, true, 0.0F, x, y, z, droneId, 0);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.deploying")
                        .withStyle(net.minecraft.ChatFormatting.YELLOW),
                true);
    }

    // ===== Серверный тикер: прогресс деплоя, отмены, завершение =====

    private static int deploySyncCounter = 0;

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        int tick = (int) GameClock.serverTicks(event.getServer());

        boolean syncNow = ++deploySyncCounter >= 5;
        if (syncNow) deploySyncCounter = 0;

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            tickPlayerDeploy(player, tick, syncNow);
            tickPlayerReload(player, tick, syncNow);
        }

        if (tick % 20L == 0L) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                // один обход всех сущностей уровня на оба прохода (раньше — два полных обхода в секунду)
                List<Entity> drones = collectDrones(level);
                if (drones.isEmpty()) continue;
                tickIdleDespawn(level, tick, drones);
                tickChunkFallback(level, tick, drones);
            }
        }
    }

    private static void tickPlayerDeploy(ServerPlayer player, int tick, boolean syncNow) {
        var data = WarfareData.of(player);
        String deployType = data.getString(P_DEPLOY_TYPE);
        if (deployType.isEmpty()) return;

        int droneEntityId = data.getInt(P_DEPLOY_ENTITY);
        Entity drone = player.serverLevel().getEntity(droneEntityId);
        double x = data.getDouble(P_DEPLOY_X);
        double y = data.getDouble(P_DEPLOY_Y);
        double z = data.getDouble(P_DEPLOY_Z);

        // Отмена: смерть игрока или уход с места установки (юзер: «должен стоять
        // на месте»). Движение/смена предмета деплой НЕ прерывают в остальном —
        // предмет уже израсходован при старте. Порог 2.5 блока по XZ (прыжок
        // с места не считается — Y не проверяется).
        boolean dead = !player.isAlive();
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        boolean moved = dx * dx + dz * dz > 6.25;
        // Вход в мейн-зону во время канала тоже отменяет установку (флаг
        // пересчитывается раз в 0.5с — без этого дрон «добилдился» бы в зоне,
        // если канал стартовал впритык к границе).
        boolean inMainZone = MainZoneFireGuard.isFireBlocked(player);

        if (dead || moved || inMainZone) {
            cancelDeploy(player, drone, tick, moved, inMainZone);
            return;
        }

        long start = data.getLong(P_DEPLOY_START);
        int total = WarfareConfig.DRONE_DEPLOY_TIME_TICKS.get();
        long elapsed = tick - start;
        float progress = total <= 0 ? 1.0F : Math.min(1.0F, (float) elapsed / total);

        // Звук-гул установки (каждые 20 тиков). Партиклы во время канала НЕ
        // спавним вообще — ELECTRIC_SPARK каждые 4 тика у точки, на которую
        // смотрит игрок, заметно ронял ФПС (юзер: «партиклы очень лагают,
        // смотришь и фпс в 9»). Одноразовые партиклы остались на старте/завершении.
        if (elapsed % 20L == 0L) {
            player.level()
                    .playSound(null, x, y, z, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.5F, 1.0F);
        }

        if (syncNow) {
            sendDeployState(player, true, progress, x, y, z, deployType, 0);
        }

        if (elapsed >= total) {
            completeDeploy(player, drone, deployType, tick);
        }
    }

    /** Списать свой старый дрон на земле ради нового (на лимите): мониторы отвязываются, дрон исчезает. */
    private static void retireDrone(ServerPlayer player, Entity drone) {
        com.pigeostudios.pwp.warfare.util.DroneCompat.forceSignalLoss(drone);
        drone.remove(Entity.RemovalReason.DISCARDED);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.old_retired")
                        .withStyle(net.minecraft.ChatFormatting.YELLOW),
                false);
    }

    /** Ключ кулдауна по типу: FPV — свой, оба Mavic — общий. */
    private static WarfareKey<Long> cooldownKey(String droneId) {
        return "uncomplicatedfpv:fpv_drone".equals(droneId)
                ? WarfareKeys.DRONE_DEPLOY_CD
                : WarfareKeys.DRONE_DEPLOY_CD_MAVIC;
    }

    private static void cancelDeploy(
            ServerPlayer player, Entity drone, int tick, boolean movedAway, boolean inMainZone) {
        var data = WarfareData.of(player);
        String droneId = data.getString(P_DEPLOY_TYPE);
        data.remove(P_DEPLOY_TYPE);
        data.remove(P_DEPLOY_START);
        data.remove(P_DEPLOY_X);
        data.remove(P_DEPLOY_Y);
        data.remove(P_DEPLOY_Z);
        data.remove(P_DEPLOY_ENTITY);
        if (drone != null && !drone.isRemoved()) {
            drone.remove(Entity.RemovalReason.DISCARDED);
        }
        // Установка не удалась — возвращаем предмет дрона (в инвентарь, если
        // живы, иначе дроп рядом). Кулдаун при этом остаётся (от старта) —
        // анти-спам по-прежнему работает.
        returnDroneItem(player, droneId);
        sendDeployState(player, false, 0.0F, 0, 0, 0, "", 0);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(
                                inMainZone
                                        ? "pwpwarfare.msg.drone.deploy_cancel_main"
                                        : movedAway
                                                ? "pwpwarfare.msg.drone.deploy_cancel_moved"
                                                : "pwpwarfare.msg.drone.deploy_cancel")
                        .withStyle(net.minecraft.ChatFormatting.RED),
                true);
    }

    private static void returnDroneItem(ServerPlayer player, String droneId) {
        if (droneId == null || droneId.isEmpty() || player.isCreative()) return;
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(droneId));
        if (item == null) return;
        ItemStack stack = new ItemStack(item, 1);
        if (player.isAlive()) {
            if (!player.addItem(stack)) {
                player.drop(stack, false);
            }
        } else {
            player.drop(stack, false);
        }
    }

    private static void completeDeploy(ServerPlayer player, Entity drone, String deployType, int tick) {
        var data = WarfareData.of(player);
        data.remove(P_DEPLOY_TYPE);
        data.remove(P_DEPLOY_START);
        data.remove(P_DEPLOY_X);
        data.remove(P_DEPLOY_Y);
        data.remove(P_DEPLOY_Z);
        data.remove(P_DEPLOY_ENTITY);

        if (drone == null || drone.isRemoved()) {
            sendDeployState(player, false, 0.0F, 0, 0, 0, "", 0);
            return;
        }

        WarfareData.of(drone).remove(WarfareKeys.DRONE_DEPLOYING);
        drone.setInvulnerable(false);
        // Тег команды обязателен (AGENTS.md): без него дрон «без команды» и
        // будущие проверки фракций не сработают.
        String team = player.getTeam() != null ? player.getTeam().getName() : "NONE";
        WarfareData.of(drone).putString(E_TEAM, team);
        applySpawnLoadout(drone, deployType);
        drone.setYRot(player.getYRot() + 180.0F);

        ServerLevel level = (ServerLevel) player.level();
        level.sendParticles(
                ParticleTypes.CAMPFIRE_COSY_SMOKE,
                drone.getX(),
                drone.getY() + 0.5,
                drone.getZ(),
                6,
                0.4,
                0.3,
                0.4,
                0.02);
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK, drone.getX(), drone.getY() + 0.5, drone.getZ(), 8, 0.5, 0.3, 0.5, 0.1);
        level.playSound(
                null,
                drone.getX(),
                drone.getY(),
                drone.getZ(),
                sound("pwpwarfare:drone_ready"),
                SoundSource.PLAYERS,
                1.0F,
                1.0F);

        sendDeployState(player, false, 1.0F, 0, 0, 0, "", 0);
        // Монитор подключается сам (раньше — ПКМ монитором по дрону после каждой установки).
        String link = com.pigeostudios.pwp.warfare.util.DroneCompat.autoLinkMonitor(drone, player);
        String readyKey =
                switch (link) {
                    case "LINKED" -> "pwpwarfare.msg.drone.ready_linked";
                    case "MONITOR_BUSY" -> "pwpwarfare.msg.drone.ready_monitor_busy";
                    default -> "pwpwarfare.msg.drone.ready";
                };
        if ("LINKED".equals(link)) {
            player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.6F, 1.8F);
        }
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(readyKey)
                        .withStyle(net.minecraft.ChatFormatting.GREEN),
                true);
    }

    /** Высота опоры под точкой клика (до 4 блоков вниз): верх формы столкновения первого твёрдого блока. */
    private static double groundY(ServerLevel level, BlockPos placePos) {
        BlockPos.MutableBlockPos p = placePos.mutable();
        for (int i = 0; i < 4 && p.getY() > level.getMinBuildHeight(); i++) {
            BlockPos below = p.below();
            if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) break;
            p.move(net.minecraft.core.Direction.DOWN);
        }
        BlockPos below = p.below();
        var shape = level.getBlockState(below).getCollisionShape(level, below);
        return shape.isEmpty() ? p.getY() : below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
    }

    // ===== Боезапас и энергия при спавне =====

    private static void applySpawnLoadout(Entity drone, String droneType) {
        try {
            switch (droneType) {
                case "uncomplicatedfpv:fpv_drone" -> {
                    quickLoad(drone, "superbwarfare:rpg_rocket_standard", 1);
                }
                case "uncomplicatedfpv:mavic_drone_with_drop" -> {
                    // UFPV quickLoadAttachment кладёт ОДНУ штуку за вызов (штатный
                    // interact fake-player'а) — два вызова = 2 гранаты.
                    quickLoad(drone, "superbwarfare:rgo_grenade", 1);
                    quickLoad(drone, "superbwarfare:rgo_grenade", 1);
                }
                default -> {}
            }
            com.pigeostudios.pwp.warfare.util.DroneCompat.setEnergyFull(drone);
        } catch (Throwable ignored) {
            com.pwp.api.util.LogOnce.warn(
                    PWP_LOG,
                    "DroneDeploymentEvents:398",
                    "DroneDeploymentEvents.applySpawnLoadout: исключение (UFPV/SBW не загружены — без лоаута, но дрон жив.)",
                    ignored);
        }
    }

    private static void quickLoad(Entity drone, String itemId, int count) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
        if (item == null) return;
        com.pigeostudios.pwp.warfare.util.DroneCompat.quickLoadAttachment(drone, new ItemStack(item, count));
    }

    // ===== Разбор запрещён / гейт установки / перезарядка мавика =====

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null) return;
        Entity target = event.getTarget();
        if (target == null) return;
        ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(target.getType());
        if (eid == null || !DRONE_ITEMS.contains(eid.toString())) return;

        // Снифт + пустая рука = штатный разбор UFPV с возвратом предмета — запрещён. Исключение — трофей: упавший
        // и уцелевший дрон противника без связи можно забрать (предмет дрона себе, у противника он пропадает).
        if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty()) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!event.getLevel().isClientSide
                    && player instanceof ServerPlayer sp
                    && event.getLevel() instanceof ServerLevel sl
                    && tryCaptureEnemyDrone(sp, sl, target, eid.toString())) {
                return;
            }
            if (!event.getLevel().isClientSide && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.no_dismantle")
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
            }
            return;
        }

        // Дрон ещё устанавливается: блокируем ВСЕ взаимодействия (монитор не
        // подключится, инвентарь не откроется, разбор не пройдёт) — юзер:
        // «монитор не подключать, пока дрон не забилдится».
        if (WarfareData.of(target).getBoolean(E_DEPLOYING)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!event.getLevel().isClientSide && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.being_deployed")
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
            }
            return;
        }

        // Перезарядка мавика дрон-подсумком (только mavic_drone_with_drop).
        ItemStack stack = player.getMainHandItem();
        if (!stack.isEmpty() && stack.is(ModItems.DRONE_AMMO_POUCH.get())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!event.getLevel().isClientSide
                    && player instanceof ServerPlayer sp
                    && event.getLevel() instanceof ServerLevel sl) {
                startReload(sp, sl, target);
            }
        }
    }

    /**
     * Трофей: дрон чужой команды, установленный, на земле и без связи (оператор не держит монитор привязанным) —
     * игрок забирает предмет дрона, мониторы противника отвязываются, владелец узнаёт о потере. {@code false} — это
     * не чужой дрон (свой/союзный разбирать по-прежнему нельзя).
     */
    private static boolean tryCaptureEnemyDrone(ServerPlayer player, ServerLevel level, Entity drone, String droneId) {
        if (player.isSpectator() || !player.isAlive()) return false;
        if (WarfareData.of(drone).getBoolean(E_DEPLOYING)) return false;
        String droneTeam = WarfareData.of(drone).getString(E_TEAM);
        String playerTeam = player.getTeam() != null ? player.getTeam().getName() : "NONE";
        if (droneTeam == null || droneTeam.isEmpty() || "NONE".equals(droneTeam) || droneTeam.equals(playerTeam)) {
            return false;
        }
        if (isDroneControlled(drone) || !drone.onGround()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.capture_linked")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return true;
        }
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(droneId));
        if (item == null) return false;
        ServerPlayer owner = findOwner(level, drone);
        com.pigeostudios.pwp.warfare.util.DroneCompat.forceSignalLoss(drone);
        drone.remove(Entity.RemovalReason.DISCARDED);
        ItemStack trophy = new ItemStack(item, 1);
        if (!player.addItem(trophy)) player.drop(trophy, false);
        level.playSound(
                null,
                drone.getX(),
                drone.getY(),
                drone.getZ(),
                SoundEvents.ITEM_PICKUP,
                SoundSource.PLAYERS,
                0.8F,
                0.8F);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.captured")
                        .withStyle(net.minecraft.ChatFormatting.GREEN),
                true);
        if (owner != null) {
            owner.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.captured_by_enemy")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            sendDeployState(owner, false, 0.0F, 0, 0, 0, "", 0);
        }
        return true;
    }

    // ===== Перезарядка мавика (дрон-подсумок) =====

    private static void startReload(ServerPlayer player, ServerLevel level, Entity drone) {
        ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(drone.getType());
        if (eid == null || !"uncomplicatedfpv:mavic_drone_with_drop".equals(eid.toString())) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.reload_wrong_type")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        String owner = WarfareData.of(drone).getString(E_OWNER);
        if (owner == null || owner.isEmpty() || !player.getStringUUID().equals(owner)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.not_yours")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (!drone.onGround()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.must_land")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (isDroneControlled(drone)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.controlled")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (com.pigeostudios.pwp.warfare.util.DroneCompat.isFullyLoaded(drone)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.already_loaded")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (WarfareData.of(drone).getBoolean(E_DEPLOYING)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.still_deploying")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        var data = WarfareData.of(player);
        if (!data.getString(P_DEPLOY_TYPE).isEmpty()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.finish_deploy_first")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        if (!data.getString(P_RELOAD_TYPE).isEmpty()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.reload_in_progress")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
            return;
        }
        // Мейн-зона: перезарядка снаряжает мавик гранатами — тот же гейт, что у деплоя.
        if (MainZoneFireGuard.isFireBlocked(player)) {
            MainZoneFireGuard.notifyBlocked(player);
            return;
        }
        if (!player.isCreative()) {
            ItemStack stack = player.getMainHandItem();
            if (stack.isEmpty() || !stack.is(ModItems.DRONE_AMMO_POUCH.get())) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.pouch_required")
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
                return;
            }
        }

        long now = GameClock.serverTicks(level.getServer());
        data.putString(P_RELOAD_TYPE, eid.toString());
        data.putLong(P_RELOAD_START, now);
        data.putDouble(P_RELOAD_X, drone.getX());
        data.putDouble(P_RELOAD_Y, drone.getY());
        data.putDouble(P_RELOAD_Z, drone.getZ());
        data.putInt(P_RELOAD_ENTITY, drone.getId());
        // Подсумок тратится сразу (канал запущен — анти-спам, как у деплоя).
        if (!player.isCreative()) {
            player.getMainHandItem().shrink(1);
        }

        level.playSound(
                null,
                drone.getX(),
                drone.getY(),
                drone.getZ(),
                sound("pwpwarfare:drone_deploy_start"),
                SoundSource.PLAYERS,
                1.0F,
                1.0F);
        sendDeployState(player, true, 0.0F, drone.getX(), drone.getY(), drone.getZ(), eid.toString(), 1);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.reloading")
                        .withStyle(net.minecraft.ChatFormatting.YELLOW),
                true);
    }

    private static void tickPlayerReload(ServerPlayer player, int tick, boolean syncNow) {
        var data = WarfareData.of(player);
        String reloadType = data.getString(P_RELOAD_TYPE);
        if (reloadType.isEmpty()) return;

        int entityId = data.getInt(P_RELOAD_ENTITY);
        Entity drone = player.serverLevel().getEntity(entityId);
        double x = data.getDouble(P_RELOAD_X);
        double y = data.getDouble(P_RELOAD_Y);
        double z = data.getDouble(P_RELOAD_Z);

        // Отмена: смерть игрока, дрон пропал/взлетел/под управлением/в установке,
        // или игрок вошёл в мейн-зону (канал снаряжает дрон гранатами).
        boolean cancelled = !player.isAlive()
                || drone == null
                || drone.isRemoved()
                || isDroneControlled(drone)
                || !drone.onGround()
                || WarfareData.of(drone).getBoolean(E_DEPLOYING)
                || MainZoneFireGuard.isFireBlocked(player);
        if (cancelled) {
            cancelReload(player);
            return;
        }

        long start = data.getLong(P_RELOAD_START);
        int total = WarfareConfig.DRONE_RELOAD_TIME_TICKS.get();
        long elapsed = tick - start;
        float progress = total <= 0 ? 1.0F : Math.min(1.0F, (float) elapsed / total);

        // Звук-гул перезарядки. Партиклы не спавним (см. tickPlayerDeploy — лагают).
        if (elapsed % 20L == 0L) {
            player.level()
                    .playSound(null, x, y, z, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.5F, 1.0F);
        }

        if (syncNow) {
            sendDeployState(player, true, progress, x, y, z, reloadType, 1);
        }

        if (elapsed >= total) {
            completeReload(player, drone);
        }
    }

    private static void cancelReload(ServerPlayer player) {
        var data = WarfareData.of(player);
        data.remove(P_RELOAD_TYPE);
        data.remove(P_RELOAD_START);
        data.remove(P_RELOAD_X);
        data.remove(P_RELOAD_Y);
        data.remove(P_RELOAD_Z);
        data.remove(P_RELOAD_ENTITY);
        sendDeployState(player, false, 0.0F, 0, 0, 0, "", 1);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.reload_cancel")
                        .withStyle(net.minecraft.ChatFormatting.RED),
                true);
    }

    private static void completeReload(ServerPlayer player, Entity drone) {
        var data = WarfareData.of(player);
        data.remove(P_RELOAD_TYPE);
        data.remove(P_RELOAD_START);
        data.remove(P_RELOAD_X);
        data.remove(P_RELOAD_Y);
        data.remove(P_RELOAD_Z);
        data.remove(P_RELOAD_ENTITY);

        if (drone == null || drone.isRemoved() || !drone.onGround() || isDroneControlled(drone)) {
            sendDeployState(player, false, 0.0F, 0, 0, 0, "", 1);
            return;
        }

        try {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare:rgo_grenade"));
            if (item != null) {
                // Две гранаты = два вызова (quickLoadAttachment кладёт 1 шт/вызов).
                com.pigeostudios.pwp.warfare.util.DroneCompat.quickLoadAttachment(drone, new ItemStack(item, 1));
                com.pigeostudios.pwp.warfare.util.DroneCompat.quickLoadAttachment(drone, new ItemStack(item, 1));
            }
        } catch (Throwable ignored) {
            com.pwp.api.util.LogOnce.warn(
                    PWP_LOG, "DroneDeploymentEvents:599", "DroneDeploymentEvents.completeReload: исключение", ignored);
        }

        ServerLevel level = (ServerLevel) player.level();
        level.sendParticles(
                ParticleTypes.CAMPFIRE_COSY_SMOKE,
                drone.getX(),
                drone.getY() + 0.5,
                drone.getZ(),
                6,
                0.4,
                0.3,
                0.4,
                0.02);
        level.playSound(
                null,
                drone.getX(),
                drone.getY(),
                drone.getZ(),
                sound("pwpwarfare:drone_ready"),
                SoundSource.PLAYERS,
                1.0F,
                1.0F);
        sendDeployState(player, false, 1.0F, 0, 0, 0, "", 1);
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.reloaded")
                        .withStyle(net.minecraft.ChatFormatting.GREEN),
                true);
    }

    // ===== Кулдаун при потере дрона НЕ ставится — CD идёт от старта установки.
    // Здесь только чистим состояние, если что-то пошло не так.

    // ===== Авто-деспаун брошенных дронов + чанк-страховка =====

    /** Дроны уровня — снимок одного обхода сущностей (в бою их тысячи, дронов — единицы). */
    private static List<Entity> collectDrones(ServerLevel level) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : level.getEntities().getAll()) {
            if (isDroneType(e.getType())) out.add(e);
        }
        return out;
    }

    private static void tickIdleDespawn(ServerLevel level, int tick, List<Entity> drones) {
        int threshold = WarfareConfig.DRONE_IDLE_DESPAWN_TICKS.get();
        for (Entity e : drones) {
            if (e.isRemoved()) continue;

            // Дрон-зомби: установка не завершилась (игрок вышел/умер при деплое),
            // а флаг E_DEPLOYING вечно защищал дрон от деспауна и делал его
            // неуязвимым. Если владелец не деплоит ИМЕННО этого дрона — сносим.
            if (WarfareData.of(e).getBoolean(E_DEPLOYING)) {
                ServerPlayer owner = findOwner(level, e);
                boolean activeDeploy = owner != null && WarfareData.of(owner).getInt(P_DEPLOY_ENTITY) == e.getId();
                if (activeDeploy) continue;
                e.remove(Entity.RemovalReason.DISCARDED);
                if (owner != null) {
                    owner.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable(
                                            "pwpwarfare.msg.drone.deploy_cancel_removed")
                                    .withStyle(net.minecraft.ChatFormatting.RED),
                            true);
                }
                continue;
            }

            boolean controlled = isDroneControlled(e);
            if (!e.onGround() || controlled) {
                WarfareData.of(e).putInt(E_IDLE_TICKS, 0);
                continue;
            }

            int idle = WarfareData.of(e).getInt(E_IDLE_TICKS) + 20;
            WarfareData.of(e).putInt(E_IDLE_TICKS, idle);
            if (idle >= threshold) {
                e.remove(Entity.RemovalReason.DISCARDED);
                ServerPlayer owner = findOwner(level, e);
                if (owner != null) {
                    owner.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.idle_despawn")
                                    .withStyle(net.minecraft.ChatFormatting.RED),
                            true);
                    sendDeployState(owner, false, 0.0F, 0, 0, 0, "", 0);
                }
            }
        }
    }

    private static void tickChunkFallback(ServerLevel level, int tick, List<Entity> drones) {
        for (Entity e : drones) {
            // снесённый проходом деспауна раньше и так выпадал из обхода уровня
            if (e.isRemoved()) continue;
            if (WarfareData.of(e).getBoolean(E_DEPLOYING)) continue;
            if (!isDroneControlled(e)) continue;

            // Чанк дрона не тикается (между view и sim, или трекинг чанков выключен).
            // НЕ удаляем мгновенно (grace): в микро-окнах после взлёта/подключения
            // монитора трекер чанков (sbwchunkload) ещё не успел поставить тикеты —
            // ложное удаление управляемого дрона. Сносим только после 40 тиков
            // непрерывного не-тикания (трекер гарантированно подхватил бы за 2с;
            // не подхватил — честный обрыв связи).
            boolean ticking = level.isPositionEntityTicking(e.blockPosition());
            int fb = WarfareData.of(e).getInt(E_FALLBACK_TICKS);
            if (ticking) {
                if (fb != 0) {
                    WarfareData.of(e).putInt(E_FALLBACK_TICKS, 0);
                }
                continue;
            }
            fb += 20;
            WarfareData.of(e).putInt(E_FALLBACK_TICKS, fb);
            if (fb < 40) continue;

            com.pigeostudios.pwp.warfare.util.DroneCompat.forceSignalLoss(e);
            e.remove(Entity.RemovalReason.DISCARDED);
            ServerPlayer owner = findOwner(level, e);
            if (owner != null) {
                owner.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.drone.signal_lost")
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
                sendDeployState(owner, false, 0.0F, 0, 0, 0, "", 0);
            }
        }
    }

    // ===== Хелперы =====

    // раз в секунду обходятся все сущности уровня (в бою — тысячи): ключ реестра строкой — один раз на тип
    private static final java.util.Map<net.minecraft.world.entity.EntityType<?>, Boolean> DRONE_TYPES =
            new java.util.IdentityHashMap<>();

    private static boolean isDroneType(net.minecraft.world.entity.EntityType<?> type) {
        return DRONE_TYPES.computeIfAbsent(type, t -> {
            ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(t);
            return eid != null && DRONE_ITEMS.contains(eid.toString());
        });
    }

    private static boolean isDroneEntity(String id) {
        for (String d : DRONE_ENTITY_IDS) {
            if (d.equals(id)) return true;
        }
        return false;
    }

    private static boolean isDroneControlled(Entity drone) {
        try {
            return com.pigeostudios.pwp.warfare.util.DroneCompat.isControlled(drone);
        } catch (Throwable t) {
            return false;
        }
    }

    private static ServerPlayer findOwner(ServerLevel level, Entity drone) {
        String owner = WarfareData.of(drone).getString(E_OWNER);
        if (owner == null || owner.isEmpty()) return null;
        try {
            return level.getServer().getPlayerList().getPlayer(UUID.fromString(owner));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void sendDeployState(
            ServerPlayer player,
            boolean active,
            float progress,
            double x,
            double y,
            double z,
            String typeId,
            int mode) {
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                new PacketDroneDeployState(
                        active,
                        progress,
                        (int) x,
                        (int) y,
                        (int) z,
                        typeId,
                        WarfareConfig.DRONE_DEPLOY_TIME_TICKS.get(),
                        mode));
    }

    // ===== Чистка залипшего состояния при входе =====

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        var data = WarfareData.of(sp);
        boolean deployActive = !data.getString(P_DEPLOY_TYPE).isEmpty();
        boolean reloadActive = !data.getString(P_RELOAD_TYPE).isEmpty();
        if (!deployActive && !reloadActive) return;

        // Дрон уже не наш: мир пережил выход игрока, сущность могла исчезнуть —
        // но если жива (зомби-деплой), сносим, чтобы не остался вечный дрон.
        if (deployActive) {
            int droneId = data.getInt(P_DEPLOY_ENTITY);
            Entity drone = sp.serverLevel().getEntity(droneId);
            if (drone != null && !drone.isRemoved()) {
                drone.remove(Entity.RemovalReason.DISCARDED);
            }
            data.remove(P_DEPLOY_TYPE);
            data.remove(P_DEPLOY_START);
            data.remove(P_DEPLOY_X);
            data.remove(P_DEPLOY_Y);
            data.remove(P_DEPLOY_Z);
            data.remove(P_DEPLOY_ENTITY);
        }
        if (reloadActive) {
            data.remove(P_RELOAD_TYPE);
            data.remove(P_RELOAD_START);
            data.remove(P_RELOAD_X);
            data.remove(P_RELOAD_Y);
            data.remove(P_RELOAD_Z);
            data.remove(P_RELOAD_ENTITY);
        }
        sendDeployState(sp, false, 0.0F, 0, 0, 0, "", 0);
    }

    private static SoundEvent sound(String id) {
        return SoundEvent.createVariableRangeEvent(new ResourceLocation(id));
    }
}
