package ru.lavafrai.uncomplicatedfpv.entity;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.atsuishio.superbwarfare.tools.EntityFindUtil;
import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.lavafrai.uncomplicatedfpv.api.DroneLinkPolicy;
import ru.lavafrai.uncomplicatedfpv.compat.SbwCompat;
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.flight.BatteryModel;
import ru.lavafrai.uncomplicatedfpv.entity.flight.VerticalFlight;
import ru.lavafrai.uncomplicatedfpv.entity.relay.RelayRules;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;

/**
 * Общая база дронов мода поверх SBW {@link DroneEntity}: сессия управления с монитора, связь оператор → дрон
 * (качество, обрыв, падение без связи), разборка, зарядка, звук изнутри.
 *
 * <p>PWP-форк:</p>
 * <ul>
 *   <li>сигнал пересчитывается раз в {@code signal_recalc_ticks} (было — каждый тик), между пересчётами качество
 *       держится, OSD догоняет его плавно;</li>
 *   <li>оператор ищется по разобранному UUID, без разбора строки каждый тик;</li>
 *   <li>правила игры ({@link DroneLinkPolicy}) — прямо в точках входа: отказ взять под управление, обрыв связи
 *       по правилу, дальность карты (раньше — миксин PWP на {@code beginRemoteControl});</li>
 *   <li>поля SBW (боезапас, подвес) читаются напрямую — в SBW 0.8.9 они публичные, рефлексия не нужна.</li>
 * </ul>
 */
public abstract class AddonDroneEntity extends DroneEntity {
    private static final Logger LOG = LoggerFactory.getLogger("uncomplicatedfpv");

    private static final GameProfile DRONE_LOADER_FAKE_PROFILE = new GameProfile(
            UUID.nameUUIDFromBytes("UncomplicatedFPV-DroneLoader".getBytes(StandardCharsets.UTF_8)), "[UFPV_Drone]");

    // Позиция оператора в метаданные сущности не идёт (PWP, античит): их ванильный трекинг шлёт всем, кто видит
    // дрон, и враг получал точку, где лежит безоружный оператор. Клиенту-оператору она и так известна — это его
    // собственные глаза (управление с монитора не двигает игрока), см. DroneOverlayContext.getDistanceFromOperator.
    private static final EntityDataAccessor<Float> SIGNAL_QUALITY =
            SynchedEntityData.defineId(AddonDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> SIGNAL_LOST =
            SynchedEntityData.defineId(AddonDroneEntity.class, EntityDataSerializers.BOOLEAN);
    /** PWP: связь сейчас идёт через ретранслятор своей команды (OSD пишет «RLY»). */
    private static final EntityDataAccessor<Boolean> VIA_RELAY =
            SynchedEntityData.defineId(AddonDroneEntity.class, EntityDataSerializers.BOOLEAN);

    @NotNull
    public static final Companion Companion = new Companion();

    @Nullable
    private ControlSession controlSession;

    @Nullable
    private Vec3 operatorPosition;

    private int signalRecalcTicks;

    /** Разобранный UUID контроллера из {@link DroneEntity#CONTROLLER} (строка разбирается только при смене). */
    @Nullable
    private String cachedControllerString;

    @Nullable
    private UUID cachedControllerUuid;

    /** Сколько тиков подряд оператора нет в мире или он мёртв (связь держится {@link #OPERATOR_ABSENT_TICKS}). */
    private int operatorAbsentTicks;

    /** Оператор вышел/умер дольше этого — дрон теряет связь и свободен для другого оператора. */
    private static final int OPERATOR_ABSENT_TICKS = 100;

    protected AddonDroneEntity(@NotNull EntityType<? extends DroneEntity> type, @NotNull Level level) {
        super(type, level);
        this.entityData.define(SIGNAL_QUALITY, 1.0F);
        this.entityData.define(SIGNAL_LOST, false);
        this.entityData.define(VIA_RELAY, false);
    }

    // ---- базовые свойства ----

    @NotNull
    @Override
    public SoundEvent getEngineSound() {
        return ModSounds.FPV_DRONE_ENGINE.get();
    }

    @Override
    public float getEngineSoundVolume() {
        if (level().isClientSide) return ClientAudio.adjustExteriorVolume(this, super.getEngineSoundVolume());
        return super.getEngineSoundVolume();
    }

    @Override
    public float getMaxHealth() {
        return 2.5F;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    @Override
    public boolean canCollideWith(@NotNull Entity entity) {
        return !isSpectatorPlayer(entity) && super.canCollideWith(entity);
    }

    @Override
    public void push(@NotNull Entity entity) {
        if (!isSpectatorPlayer(entity)) super.push(entity);
    }

    @Override
    protected boolean canAddPassenger(@NotNull Entity passenger) {
        return !isSpectatorPlayer(passenger) && super.canAddPassenger(passenger);
    }

    @Override
    public void hitEntityCrash(@Nullable Player player, @NotNull Entity target) {
        if (!isSpectatorPlayer(target)) super.hitEntityCrash(player, target);
    }

    private static boolean isSpectatorPlayer(Entity entity) {
        return entity instanceof Player p && p.isSpectator();
    }

    @NotNull
    public abstract ResourceLocation getModelResource();

    @NotNull
    public abstract ResourceLocation getTextureResource();

    @NotNull
    public ResourceLocation getAnimationResource() {
        return ModEntityTypes.DEFAULT_ANIMATION;
    }

    public void applySpawnLoadout() {}

    /** Разрешённые подвесы SBW (id предметов) или {@code null} — любые. */
    @Nullable
    protected Set<String> getAllowedAttachments() {
        return null;
    }

    protected final boolean canAcceptAttachment(@NotNull ItemStack stack) {
        Set<String> allowed = getAllowedAttachments();
        return allowed == null || allowed.contains(itemIdOf(stack));
    }

    /** Id предмета строкой ({@code namespace:path}), пусто для неизвестного. */
    @NotNull
    protected static String itemIdOf(@NotNull ItemStack stack) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return key != null ? key.toString() : "";
    }

    @NotNull
    private ItemStack droneItem() {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(getType());
        if (key == null) return ItemStack.EMPTY;
        return switch (key.toString()) {
            case "uncomplicatedfpv:fpv_drone" -> new ItemStack(ModItems.FPV_DRONE.get());
            case "uncomplicatedfpv:mavic_drone_no_drop" -> new ItemStack(ModItems.MAVIC_DRONE_NO_DROP.get());
            case "uncomplicatedfpv:mavic_drone_with_drop" -> new ItemStack(ModItems.MAVIC_DRONE_WITH_DROP.get());
            default -> ItemStack.EMPTY;
        };
    }

    // ---- взаимодействие ----

    @NotNull
    @Override
    public InteractionResult interact(@NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getMainHandItem();

        // Зарядка от предмета с энергией
        int needed = Math.max(0, SbwVehicleCompat.getMaxEnergy(this) - SbwVehicleCompat.getEnergy(this));
        if (!stack.isEmpty() && hasEnergyStorage() && needed > 0) {
            IEnergyStorage energy =
                    stack.getCapability(ForgeCapabilities.ENERGY).resolve().orElse(null);
            if (energy != null) {
                int received = energy.extractEnergy(needed, false);
                if (received > 0) {
                    if (!level().isClientSide) {
                        SbwVehicleCompat.setEnergy(this, SbwVehicleCompat.getEnergy(this) + received);
                        player.displayClientMessage(
                                Component.translatable("message.uncomplicatedfpv.drone.energy_received", received),
                                true);
                    }
                    return InteractionResult.sidedSuccess(level().isClientSide);
                }
            }
        }

        String itemId = itemIdOf(stack);
        if (itemId.equals("superbwarfare:monitor")) {
            if (!player.isCrouching()) {
                if (!level().isClientSide && player instanceof ServerPlayer sp) {
                    Component deny = DroneLinkPolicy.get().denyControl(sp, this);
                    if (deny != null) {
                        sp.displayClientMessage(deny, true);
                        return InteractionResult.FAIL;
                    }
                }
                InteractionResult result = super.interact(player, hand);
                if (result.consumesAction()
                        && !level().isClientSide
                        && player instanceof ServerPlayer sp
                        && entityData.get(DroneEntity.LINKED)
                        && sp.getStringUUID().equals(entityData.get(DroneEntity.CONTROLLER))) {
                    beginRemoteControl(sp);
                }
                return result;
            }
            if (!level().isClientSide
                    && player instanceof ServerPlayer sp
                    && sp.getStringUUID().equals(entityData.get(DroneEntity.CONTROLLER))) {
                endRemoteControl(sp);
            }
            return super.interact(player, hand);
        }
        if (player.isCrouching() && stack.isEmpty()) return handleDisassembly(player);
        if (!stack.isEmpty()
                && !player.isCrouching()
                && itemId.startsWith("superbwarfare:")
                && !canAcceptAttachment(stack)) {
            player.displayClientMessage(
                    Component.translatable("tips.uncomplicatedfpv.drone.attachment_not_allowed")
                            .withStyle(ChatFormatting.RED),
                    true);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.interact(player, hand);
    }

    private InteractionResult handleDisassembly(Player player) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        // PWP: дрон, которым сейчас управляет другой (монитор привязан), не разобрать — раньше любой прохожий
        // Shift+ПКМ уносил чужой дрон в инвентарь прямо из-под оператора.
        String controller = entityData.get(DroneEntity.CONTROLLER);
        if (isPlayerId(controller) && !player.getStringUUID().equals(controller)) {
            player.displayClientMessage(
                    Component.translatable("tips.uncomplicatedfpv.drone.controlled_by_other")
                            .withStyle(ChatFormatting.RED),
                    true);
            return InteractionResult.FAIL;
        }
        if (player instanceof ServerPlayer sp && sp.getStringUUID().equals(entityData.get(DroneEntity.CONTROLLER))) {
            endRemoteControl(sp);
        }
        ItemStack item = droneItem();
        if (item.isEmpty()) return super.interact(player, InteractionHand.MAIN_HAND);
        ItemHandlerHelper.giveItemToPlayer(player, item);
        giveLoadedAttachmentToPlayer(player);
        Item monitor = com.atsuishio.superbwarfare.init.ModItems.MONITOR.get();
        for (ItemStack s : player.getInventory().items) {
            CompoundTag tag = s.getTag();
            if (s.getItem() == monitor && tag != null && getStringUUID().equals(tag.getString("LinkedDrone"))) {
                SbwCompat.INSTANCE.disLinkMonitor(s, player);
            }
        }
        discard();
        return InteractionResult.SUCCESS;
    }

    private void giveLoadedAttachmentToPlayer(Player player) {
        ItemStack attached = currentAttachedItem();
        if (attached == null || attached.isEmpty()) return;
        int count = entityData.get(DroneEntity.AMMO);
        if (count <= 0) count = attached.getCount();
        if (count > 0) ItemHandlerHelper.giveItemToPlayer(player, attached.copyWithCount(count));
    }

    @Nullable
    protected final ItemStack currentAttachedItem() {
        return getCurrentItem();
    }

    /** Итог {@link #autoLinkMonitor}. */
    public enum MonitorLink {
        /** Монитор привязан (или уже был привязан к этому дрону). */
        LINKED,
        /** Монитора в инвентаре нет. */
        NO_MONITOR,
        /** Мониторы есть, но все заняты: в руках включён или привязан к другому дрону в воздухе. */
        MONITOR_BUSY,
        /** Дроном уже управляет другой игрок. */
        DRONE_BUSY
    }

    /**
     * PWP: привязать монитор SBW из инвентаря игрока к этому дрону без ПКМ монитором по дрону. Раньше после каждой
     * установки монитор надо было подключать руками, а монитор, оставшийся привязанным к погибшему дрону, отказывал
     * («уже привязан») — приходилось отвязывать. Выбор: свободный монитор → привязанный к дрону, которого больше нет →
     * привязанный к дрону, что стоит на земле (тот отвязывается). Включённый монитор и дрон в воздухе не трогаем.
     */
    @NotNull
    public MonitorLink autoLinkMonitor(@NotNull ServerPlayer player) {
        if (!(level() instanceof ServerLevel server)) return MonitorLink.DRONE_BUSY;
        String controller = entityData.get(DroneEntity.CONTROLLER);
        if (entityData.get(DroneEntity.LINKED)
                && isPlayerId(controller)
                && !player.getStringUUID().equals(controller)) {
            return MonitorLink.DRONE_BUSY;
        }
        Item monitorItem = com.atsuishio.superbwarfare.init.ModItems.MONITOR.get();
        String selfId = getStringUUID();
        ItemStack best = null;
        DroneEntity bestPrevious = null;
        int bestRank = Integer.MAX_VALUE;
        boolean anyMonitor = false;
        List<ItemStack> stacks = new java.util.ArrayList<>(player.getInventory().items);
        stacks.addAll(player.getInventory().offhand);
        for (ItemStack stack : stacks) {
            if (stack.isEmpty() || !stack.is(monitorItem)) continue;
            anyMonitor = true;
            CompoundTag tag = stack.getTag();
            if (tag != null && tag.getBoolean("Using")) continue;
            boolean linked = tag != null && tag.getBoolean("Linked");
            String linkedId = linked ? tag.getString("LinkedDrone") : "";
            if (linked && selfId.equals(linkedId)) {
                setControllerLink(player);
                takeMonitorInHand(player, stack);
                return MonitorLink.LINKED;
            }
            int rank;
            DroneEntity previous = null;
            if (!linked) {
                rank = 0;
            } else if (!(findServerDrone(server, linkedId) instanceof DroneEntity other) || other.isRemoved()) {
                rank = 1;
            } else if (other.onGround()) {
                rank = 2;
                previous = other;
            } else {
                continue; // привязан к дрону в воздухе — не отбираем
            }
            if (rank < bestRank) {
                bestRank = rank;
                best = stack;
                bestPrevious = previous;
            }
        }
        if (best == null) return anyMonitor ? MonitorLink.MONITOR_BUSY : MonitorLink.NO_MONITOR;
        if (bestPrevious != null) {
            bestPrevious.getEntityData().set(DroneEntity.LINKED, false);
            bestPrevious.getEntityData().set(DroneEntity.CONTROLLER, "none");
        }
        best.getOrCreateTag().putBoolean("Using", false);
        com.atsuishio.superbwarfare.item.misc.MonitorItem.link(best, selfId);
        setControllerLink(player);
        takeMonitorInHand(player, best);
        return MonitorLink.LINKED;
    }

    /**
     * PWP: привязанный монитор — сразу в руку. Уже в хотбаре — выбрать его слот; иначе переложить в пустой слот хотбара
     * (сначала текущий) и выбрать; пустого нет — поменять местами с предметом в текущем слоте.
     */
    private static void takeMonitorInHand(ServerPlayer player, ItemStack monitor) {
        net.minecraft.world.entity.player.Inventory inv = player.getInventory();
        int hotbar = net.minecraft.world.entity.player.Inventory.getSelectionSize();
        int from = -1;
        boolean offhand = false;
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i) == monitor) {
                from = i;
                break;
            }
        }
        if (from < 0) {
            for (int i = 0; i < inv.offhand.size(); i++) {
                if (inv.offhand.get(i) == monitor) {
                    from = i;
                    offhand = true;
                    break;
                }
            }
        }
        if (from < 0) return;
        int target;
        if (!offhand && from < hotbar) {
            target = from;
        } else {
            target = inv.items.get(inv.selected).isEmpty() ? inv.selected : -1;
            for (int i = 0; target < 0 && i < hotbar; i++) {
                if (inv.items.get(i).isEmpty()) target = i;
            }
            if (target < 0) target = inv.selected;
            ItemStack displaced = inv.items.get(target);
            inv.items.set(target, monitor);
            if (offhand) inv.offhand.set(from, displaced);
            else inv.items.set(from, displaced);
        }
        if (inv.selected != target) {
            inv.selected = target;
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(target));
        }
        player.inventoryMenu.broadcastChanges();
    }

    private void setControllerLink(ServerPlayer player) {
        entityData.set(DroneEntity.LINKED, true);
        entityData.set(DroneEntity.CONTROLLER, player.getStringUUID());
    }

    @Nullable
    private static Entity findServerDrone(ServerLevel server, String id) {
        if (id == null || id.length() != 36) return null;
        try {
            return server.getEntity(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Зарядить подвес штатной логикой SBW (через служебного игрока), как будто игрок ткнул дрон предметом. */
    public void quickLoadAttachment(@NotNull ItemStack stack) {
        if (!(level() instanceof ServerLevel server) || stack.isEmpty()) return;
        FakePlayer fake = FakePlayerFactory.get(server, DRONE_LOADER_FAKE_PROFILE);
        ItemStack previous = fake.getMainHandItem();
        fake.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        interact(fake, InteractionHand.MAIN_HAND);
        fake.setItemInHand(InteractionHand.MAIN_HAND, previous);
    }

    // ---- связь ----

    /** Откуда оператор управляет (точка глаз в момент подключения); на клиенте — null (не синхронизируется). */
    @Nullable
    public Vec3 getOperatorPosition() {
        if (level().isClientSide) return null;
        if (controlSession != null) return controlSession.originPos();
        return operatorPosition;
    }

    /** Оператор сейчас смотрит через монитор (идёт сессия управления). Только сервер. */
    public boolean isBeingPiloted() {
        return controlSession != null;
    }

    public double getSignalQuality() {
        return Mth.clamp(entityData.get(SIGNAL_QUALITY), 0.0, 1.0);
    }

    public boolean isSignalLost() {
        return entityData.get(SIGNAL_LOST);
    }

    /** Связь идёт через ретранслятор своей команды ({@link DroneRelayLink}). */
    public boolean isViaRelay() {
        return entityData.get(VIA_RELAY);
    }

    private void updateOperatorPosition() {
        Vec3 pos = controlSession != null ? controlSession.originPos() : operatorPosition;
        operatorPosition = pos;
    }

    /** Синхронизируемое поле — только если значение правда изменилось (не будить отправку данных сущности). */
    private <T> void setIfChanged(EntityDataAccessor<T> key, T value) {
        if (!value.equals(entityData.get(key))) entityData.set(key, value);
    }

    private void updateSignalQuality(boolean force) {
        if (level().isClientSide) return;
        Vec3 origin = getOperatorPosition();
        if (origin == null) {
            setIfChanged(SIGNAL_QUALITY, 1.0F);
            setIfChanged(VIA_RELAY, false);
            signalRecalcTicks = 0;
            return;
        }
        if (!force && signalRecalcTicks > 0) {
            signalRecalcTicks--;
            return;
        }
        signalRecalcTicks = Math.max(ServerConfig.intOr(ServerConfig.SIGNAL_RECALC_INTERVAL_TICKS, 4), 1) - 1;
        DroneSignalSample sample = DroneSignalModel.INSTANCE.evaluate(level(), this, origin);
        // PWP: ретранслятор своей команды — второй путь связи, берётся лучший
        boolean viaRelay = false;
        if (level() instanceof ServerLevel server) {
            ServerPlayer operator = controllerPlayer(server);
            DroneSignalSample relayed = operator == null ? null : DroneRelayLink.best(server, this, operator);
            if (relayed != null && RelayRules.relayWins(sample.getQuality(), relayed.getQuality())) {
                sample = relayed;
                viaRelay = true;
            }
        }
        setIfChanged(VIA_RELAY, viaRelay);
        double smoothing = Mth.clamp(ServerConfig.doubleOr(ServerConfig.SIGNAL_QUALITY_SMOOTHING, 0.6), 0.0, 1.0);
        double quality = DroneSignalRules.INSTANCE.smoothSignalQuality(
                getSignalQuality(), sample.getQuality(), smoothing, force);
        setIfChanged(SIGNAL_QUALITY, (float) quality);
    }

    /** Начать сессию управления. {@code false} — дрон занят другим оператором или правило игры не пускает. */
    public boolean beginRemoteControl(@NotNull ServerPlayer player) {
        String controllerId = entityData.get(DroneEntity.CONTROLLER);
        if (controllerId != null
                && !controllerId.isEmpty()
                && !controllerId.equals("undefined")
                && !controllerId.equals(player.getStringUUID())) {
            return false;
        }
        if (DroneLinkPolicy.get().denyControl(player, this) != null) return false;
        if (controlSession == null) {
            controlSession = new ControlSession(
                    player.level().dimension(),
                    player.getEyePosition(),
                    player.getYRot(),
                    player.getXRot(),
                    player.gameMode.getGameModeForPlayer());
            updateOperatorPosition();
            updateSignalQuality(true);
        }
        return true;
    }

    public void endRemoteControl(@NotNull ServerPlayer player) {
        if (controlSession == null) return;
        boolean wasSignalLost = isSignalLost();
        String controllerId = entityData.get(DroneEntity.CONTROLLER);
        if (controllerId == null
                || controllerId.isEmpty()
                || controllerId.equals("undefined")
                || controllerId.equals(player.getStringUUID())) {
            controlSession = null;
            operatorPosition = null;
            updateOperatorPosition();
            if (!wasSignalLost) {
                entityData.set(SIGNAL_LOST, false);
                updateSignalQuality(true);
            }
        }
    }

    /** Обрыв связи: монитор отвязывается, дрон уходит в режим без связи (падение/взрыв — у наследника). */
    public void handleSignalLoss(@Nullable ServerPlayer source) {
        if (!(level() instanceof ServerLevel server) || isRemoved()) return;
        String previousControllerId = entityData.get(DroneEntity.CONTROLLER);
        resetControlInputs();
        entityData.set(SIGNAL_LOST, true);
        entityData.set(SIGNAL_QUALITY, 0.0F);
        entityData.set(DroneEntity.LINKED, false);
        entityData.set(DroneEntity.CONTROLLER, "none");
        Item monitor = com.atsuishio.superbwarfare.init.ModItems.MONITOR.get();
        if (source != null) {
            unlinkMonitorsFromPlayer(source, getStringUUID(), monitor);
        } else if (isPlayerId(previousControllerId)) {
            Player previous = EntityFindUtil.findPlayer(server, previousControllerId);
            if (previous instanceof ServerPlayer sp) unlinkMonitorsFromPlayer(sp, getStringUUID(), monitor);
        }
        controlSession = null;
        operatorPosition = null;
        updateOperatorPosition();
        unlinkAllLinkedMonitors(server);
    }

    private static boolean isPlayerId(@Nullable String id) {
        return id != null && !id.isEmpty() && !id.equals("undefined") && !id.equals("none");
    }

    /** Игрок-контроллер по {@link DroneEntity#CONTROLLER}: строка разбирается в UUID только когда меняется. */
    @Nullable
    private ServerPlayer controllerPlayer(ServerLevel server) {
        String id = entityData.get(DroneEntity.CONTROLLER);
        if (!id.equals(cachedControllerString)) {
            cachedControllerString = id;
            cachedControllerUuid = null;
            if (id.length() == 36) {
                try {
                    cachedControllerUuid = UUID.fromString(id);
                } catch (IllegalArgumentException e) {
                    LOG.debug("Дрон {}: контроллер не UUID: {}", getStringUUID(), id);
                }
            }
        }
        return cachedControllerUuid != null && server.getEntity(cachedControllerUuid) instanceof ServerPlayer sp
                ? sp
                : null;
    }

    @Override
    public void baseTick() {
        super.baseTick();
        if (!(level() instanceof ServerLevel server)) return;
        ServerPlayer controller = controllerPlayer(server);
        if (dropAbsentOperator(server, controller)) return;
        if (!isPlayerId(entityData.get(DroneEntity.CONTROLLER))) controller = null; // привязку только что сняли
        if (controller != null) {
            ItemStack held = controller.getMainHandItem();
            CompoundTag tag = held.getTag();
            boolean usingMonitor = tag != null
                    && held.is(com.atsuishio.superbwarfare.init.ModItems.MONITOR.get())
                    && tag.getBoolean("Linked")
                    && tag.getBoolean("Using")
                    && getStringUUID().equals(tag.getString("LinkedDrone"));
            if (usingMonitor && controlSession == null) beginRemoteControl(controller);
            if (!usingMonitor && controlSession != null) endRemoteControl(controller);

            boolean recalc = signalRecalcTicks <= 0;
            updateSignalQuality(false);
            if (usingMonitor && controlSession != null) {
                boolean linkDenied = recalc && !DroneLinkPolicy.get().keepsLink(controller, this);
                if (linkDenied) entityData.set(SIGNAL_QUALITY, 0.0F);
                if (linkDenied || DroneSignalRules.INSTANCE.isPastMaxDistance(this, getOperatorPosition())) {
                    if (!isSignalLost()) {
                        entityData.set(SIGNAL_LOST, true);
                        if (enterSignalLostState(controller)) return;
                    }
                    tickSignalLostState(controller);
                } else if (isSignalLost()) {
                    entityData.set(SIGNAL_LOST, false);
                    exitSignalLostState(controller);
                }
            }
        }
        updateOperatorPosition();
    }

    /**
     * Оператор вышел из сети или мёртв дольше {@link #OPERATOR_ABSENT_TICKS}: иначе CONTROLLER остаётся, дрон летит по
     * последним вводам, держит чанки и другой оператор его не возьмёт. В воздухе — обычный обрыв связи (падение),
     * на земле — только снять привязку (FPV при обрыве на земле взорвался бы). Живой оператор с монитором в кармане
     * связь держит, как в SBW. {@code true} — дрон обработал обрыв и тик дальше не нужен.
     */
    private boolean dropAbsentOperator(ServerLevel server, @Nullable ServerPlayer controller) {
        if (!isPlayerId(entityData.get(DroneEntity.CONTROLLER)) || (controller != null && controller.isAlive())) {
            operatorAbsentTicks = 0;
            return false;
        }
        if (++operatorAbsentTicks < OPERATOR_ABSENT_TICKS) return false;
        operatorAbsentTicks = 0;
        if (!onGround()) {
            entityData.set(SIGNAL_LOST, true);
            return enterSignalLostState(null);
        }
        resetControlInputs();
        entityData.set(DroneEntity.LINKED, false);
        entityData.set(DroneEntity.CONTROLLER, "none");
        controlSession = null;
        operatorPosition = null;
        updateOperatorPosition();
        unlinkAllLinkedMonitors(server);
        return false;
    }

    // ---- полёт ----

    /** Скорость вертикали прошлого тика — от неё считается разгон/торможение. */
    private double lastVerticalSpeed;

    /** Параметры вертикали этого типа дрона (FPV — резкий, Mavic — плавный). */
    @NotNull
    protected VerticalFlight.Tuning flightTuning() {
        return VerticalFlight.Tuning.FPV;
    }

    /**
     * Физика SBW + наша вертикаль: потолок подъёма/спуска, инерция, мягкая посадка у земли. Без связи (падение,
     * failsafe) вертикаль не трогаем — там своя физика падения.
     */
    @Override
    public void travel() {
        super.travel();
        // SBW вычитает гравитацию (0,06 б/т) ПОСЛЕ travel, прямо перед move. Раньше VerticalFlight считал скорость без
        // неё: с земли Mavic (разгон 0,03 б/т) не отрывался вовсе, FPV (0,06) — впритык. Считаем чистую скорость
        // (после гравитации) и возвращаем её с прибавкой гравитации.
        double gravity = vehicleGravity();
        Vec3 motion = getDeltaMovement();
        if (isSignalLost() || !ServerConfig.boolOr(ServerConfig.SMOOTH_VERTICAL_FLIGHT, true)) {
            lastVerticalSpeed = motion.y - gravity;
            return;
        }
        double net = VerticalFlight.next(
                lastVerticalSpeed,
                motion.y - gravity,
                heightAboveGround(flightTuning().groundEffectHeight()),
                flightTuning());
        setDeltaMovement(motion.x, net + gravity, motion.z);
        lastVerticalSpeed = net;
    }

    /** Гравитация SBW для этой машины (из данных техники, по умолчанию 0,06 б/т). */
    private double vehicleGravity() {
        try {
            return computed().getGravity();
        } catch (RuntimeException e) {
            LOG.debug("Дрон {}: нет данных техники SBW, гравитация по умолчанию", getStringUUID(), e);
            return 0.06;
        }
    }

    @Override
    public void move(@NotNull net.minecraft.world.entity.MoverType type, @NotNull Vec3 movement) {
        super.move(type, movement);
        // Упёрлись в землю/потолок — вертикаль гаснет сразу, иначе «разгон» продолжится от старой скорости.
        if (verticalCollision) lastVerticalSpeed = getDeltaMovement().y;
    }

    /** Высота над первым твёрдым блоком снизу в пределах {@code limit} (дальше — бесконечность). */
    private double heightAboveGround(double limit) {
        Level level = level();
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        double y = getY();
        int top = (int) Math.floor(y);
        int bottom = (int) Math.floor(y - limit - 1.0);
        for (int by = top; by >= bottom && by >= level.getMinBuildHeight(); by--) {
            pos.set(getBlockX(), by, getBlockZ());
            var state = level.getBlockState(pos);
            if (!state.getCollisionShape(level, pos).isEmpty()) {
                return Math.max(
                        0.0, y - (by + state.getCollisionShape(level, pos).max(net.minecraft.core.Direction.Axis.Y)));
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** Связь пропала. {@code true} — дрон обработал обрыв и тик дальше не нужен. */
    protected boolean enterSignalLostState(@Nullable ServerPlayer controller) {
        handleSignalLoss(controller);
        return true;
    }

    protected void tickSignalLostState(@Nullable ServerPlayer controller) {}

    protected void exitSignalLostState(@Nullable ServerPlayer controller) {}

    protected final void prepareSignalLostFallTick() {
        resetControlInputs();
        SbwVehicleCompat.setPower(this, 0.0F);
        setNoGravity(false);
    }

    protected final void applySignalLostFall(double gravity, double airDrag, double maxFallSpeed) {
        setNoGravity(false);
        if (onGround()) {
            setDeltaMovement(0.0, 0.0, 0.0);
        } else {
            Vec3 motion = getDeltaMovement();
            setDeltaMovement(motion.x * airDrag, Math.max(motion.y - gravity, -maxFallSpeed), motion.z * airDrag);
        }
    }

    @Override
    public void remove(@NotNull RemovalReason reason) {
        if (level() instanceof ServerLevel server && controlSession != null) {
            ServerPlayer controller = controllerPlayer(server);
            if (controller != null) endRemoteControl(controller);
        }
        super.remove(reason);
    }

    private void unlinkAllLinkedMonitors(ServerLevel server) {
        Item monitor = com.atsuishio.superbwarfare.init.ModItems.MONITOR.get();
        String droneId = getStringUUID();
        for (ServerPlayer player : server.players()) unlinkMonitorsFromPlayer(player, droneId, monitor);
    }

    private void unlinkMonitorsFromPlayer(ServerPlayer player, String droneId, Item monitor) {
        unlinkMonitorCollection(player.getInventory().items, player, droneId, monitor);
        unlinkMonitorCollection(player.getInventory().offhand, player, droneId, monitor);
    }

    private static void unlinkMonitorCollection(
            List<ItemStack> stacks, ServerPlayer player, String droneId, Item monitor) {
        for (ItemStack stack : stacks) {
            CompoundTag tag = stack.getTag();
            if (!stack.isEmpty() && stack.is(monitor) && tag != null && droneId.equals(tag.getString("LinkedDrone"))) {
                tag.putBoolean("Using", false);
                SbwCompat.INSTANCE.disLinkMonitor(stack, player);
            }
        }
    }

    protected final void resetControlInputs() {
        SbwVehicleCompat.resetControlInputs(this);
        setFire(false);
        CompoundTag data = getPersistentData();
        data.putBoolean("left", false);
        data.putBoolean("right", false);
        data.putBoolean("forward", false);
        data.putBoolean("backward", false);
        data.putBoolean("up", false);
        data.putBoolean("down", false);
    }

    // ---- доступ к полям SBW (API для рендера, OSD и PWP; раньше — рефлексией) ----

    @Nullable
    public static EntityDataAccessor<String> getDisplayEntityAccessor() {
        return DroneEntity.DISPLAY_ENTITY;
    }

    @Nullable
    public static EntityDataAccessor<CompoundTag> getDisplayEntityTagAccessor() {
        return DroneEntity.DISPLAY_ENTITY_TAG;
    }

    @Nullable
    public static EntityDataAccessor<List<Float>> getDisplayDataAccessor() {
        return DroneEntity.DISPLAY_DATA;
    }

    @Nullable
    public static EntityDataAccessor<Integer> getMaxAmmoAccessor() {
        return DroneEntity.MAX_AMMO;
    }

    @Nullable
    public static EntityDataAccessor<Integer> getAmmoAccessor() {
        return DroneEntity.AMMO;
    }

    public static final class Companion {
        private Companion() {}

        @Nullable
        public EntityDataAccessor<String> getDisplayEntityAccessor() {
            return DroneEntity.DISPLAY_ENTITY;
        }

        @Nullable
        public EntityDataAccessor<CompoundTag> getDisplayEntityTagAccessor() {
            return DroneEntity.DISPLAY_ENTITY_TAG;
        }

        @Nullable
        public EntityDataAccessor<List<Float>> getDisplayDataAccessor() {
            return DroneEntity.DISPLAY_DATA;
        }

        @Nullable
        public EntityDataAccessor<Integer> getMaxAmmoAccessor() {
            return DroneEntity.MAX_AMMO;
        }

        @Nullable
        public EntityDataAccessor<Integer> getAmmoAccessor() {
            return DroneEntity.AMMO;
        }

        @Nullable
        public ItemStack getCurrentItem(@NotNull DroneEntity drone) {
            return drone.getCurrentItem();
        }
    }

    private record ControlSession(
            ResourceKey<Level> dimension, Vec3 originPos, float originYaw, float originPitch, GameType gameMode) {}

    /** Клиент: подписать звук изнутри и сигналы связи (зовёт {@code ClientBootstrap}). */
    @OnlyIn(Dist.CLIENT)
    public static void initClientAudio() {
        ClientAudio.ensureRegistered();
    }

    // ---- звук управляемого дрона изнутри и сигналы связи (клиент) ----

    @OnlyIn(Dist.CLIENT)
    private static final class ClientAudio {
        private static final WeakHashMap<AddonDroneEntity, InteriorSound> INTERIOR = new WeakHashMap<>();
        private static final WeakHashMap<AddonDroneEntity, AlertState> ALERTS = new WeakHashMap<>();
        private static boolean registered;

        private ClientAudio() {}

        static float adjustExteriorVolume(AddonDroneEntity drone, float baseVolume) {
            ensureRegistered();
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null) return baseVolume;
            if (isControlling(player, drone)) return 0.0F;
            double distance = Math.sqrt(drone.distanceToSqr(player));
            return distance >= 48.0 ? 0.0F : (float) (baseVolume * (1.0 - distance / 48.0));
        }

        private static synchronized void ensureRegistered() {
            if (registered) return;
            registered = true;
            MinecraftForge.EVENT_BUS.addListener(ClientAudio::onClientTick);
        }

        private static void onClientTick(ClientTickEvent event) {
            if (event.phase != Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                INTERIOR.clear();
                return;
            }
            AddonDroneEntity controlled = controlledDrone(mc);
            if (controlled != null && controlled.isRemoved()) controlled = null;
            if (controlled != null) {
                InteriorSound sound = INTERIOR.get(controlled);
                // PWP: звук мог погаснуть без tick() (перезагрузка звука F3+T, лимит каналов) — тогда «terminated» не
                // ставится и мотор изнутри молчал до следующего подключения.
                if (sound == null || sound.terminated || !mc.getSoundManager().isActive(sound)) {
                    if (sound != null) sound.shouldStop = true;
                    sound = new InteriorSound(controlled);
                    INTERIOR.put(controlled, sound);
                    mc.getSoundManager().play(sound);
                }
                tickAlerts(mc, controlled);
            }
            final AddonDroneEntity current = controlled;
            INTERIOR.entrySet().removeIf(e -> {
                if (current == null || e.getKey() != current || e.getKey().isRemoved()) {
                    e.getValue().shouldStop = true;
                    return true;
                }
                return false;
            });
            ALERTS.keySet().removeIf(d -> current == null || d != current || d.isRemoved());
        }

        /** Дрон под управлением — из кэша OSD (поиск сущности по UUID только при смене дрона, не каждый тик). */
        @Nullable
        private static AddonDroneEntity controlledDrone(Minecraft mc) {
            var context = ru.lavafrai.uncomplicatedfpv.client.overlay.DroneOverlayContext.Companion.current(mc);
            return context != null ? context.getDrone() : null;
        }

        static boolean isControlling(@Nullable LocalPlayer listener, AddonDroneEntity drone) {
            if (listener == null) return false;
            ItemStack stack = listener.getMainHandItem();
            if (!stack.is(com.atsuishio.superbwarfare.init.ModItems.MONITOR.get())) return false;
            CompoundTag tag = stack.getTag();
            return tag != null
                    && tag.getBoolean("Linked")
                    && tag.getBoolean("Using")
                    && drone.getStringUUID().equals(tag.getString("LinkedDrone"));
        }

        private static boolean isMavic(AddonDroneEntity drone) {
            return drone instanceof MavicDroneWithDropEntity || drone instanceof MavicDroneNoDropEntity;
        }

        private static void tickAlerts(Minecraft mc, AddonDroneEntity drone) {
            if (!(drone instanceof FpvDroneEntity) && !isMavic(drone)) return;
            AlertState state = ALERTS.computeIfAbsent(drone, d -> new AlertState());
            int percent = DroneSignalRules.INSTANCE.signalPercent(drone.getSignalQuality());
            boolean lost = drone.isSignalLost();
            if (lost) {
                if (!state.wasSignalLost) {
                    playAlert(mc, drone, ModSounds.FPV_SIGNAL_LOST.get(), 1.0F);
                    state.cooldown = 60;
                } else if (state.cooldown <= 0) {
                    playAlert(mc, drone, ModSounds.FPV_SIGNAL_LOST.get(), 0.8F);
                    state.cooldown = 60;
                }
            } else {
                SoundEvent sound = alertSound(drone, percent);
                if (sound == null) {
                    state.cooldown = 0;
                } else if (state.cooldown <= 0) {
                    playAlert(mc, drone, sound, 0.9F);
                    state.cooldown = isMavic(drone) ? 180 : (percent <= 18 ? 45 : 80);
                }
            }
            if (state.cooldown > 0) state.cooldown--;
            state.wasSignalLost = lost;

            // Разряд батареи: писк FPV раз в 5 с, Mavic (DJI) — раз в 10 с
            int max = SbwVehicleCompat.getMaxEnergy(drone);
            boolean low =
                    !lost && max > 0 && (double) SbwVehicleCompat.getEnergy(drone) / max < BatteryModel.LOW_FRACTION;
            if (low && state.batteryCooldown <= 0) {
                playAlert(
                        mc,
                        drone,
                        (isMavic(drone) ? ModSounds.MAVIC_LOW_BATTERY : ModSounds.FPV_LOW_BATTERY).get(),
                        0.8F);
                state.batteryCooldown = isMavic(drone) ? 200 : 100;
            }
            if (state.batteryCooldown > 0) state.batteryCooldown--;
        }

        @Nullable
        private static SoundEvent alertSound(AddonDroneEntity drone, int percent) {
            if (drone instanceof FpvDroneEntity) {
                if (percent <= 18) return ModSounds.FPV_SIGNAL_CRITICAL.get();
                if (percent <= 35) return ModSounds.FPV_SIGNAL_LOW.get();
                return null;
            }
            if (isMavic(drone)) return percent <= 20 ? ModSounds.MAVIC_SIGNAL_CRITICAL.get() : null;
            return null;
        }

        private static void playAlert(Minecraft mc, AddonDroneEntity drone, SoundEvent sound, float volume) {
            mc.getSoundManager().play(new InteriorAlertSound(drone, sound, volume));
        }

        private static final class AlertState {
            boolean wasSignalLost;
            int cooldown;
            int batteryCooldown;
        }

        private static final class InteriorAlertSound extends AbstractTickableSoundInstance {
            private final AddonDroneEntity drone;
            private int age;

            InteriorAlertSound(AddonDroneEntity drone, SoundEvent sound, float volume) {
                super(sound, SoundSource.PLAYERS, drone.level().random);
                this.drone = drone;
                this.looping = false;
                this.delay = 0;
                this.relative = true;
                this.volume = volume;
                this.pitch = 1.0F;
            }

            @Override
            public void tick() {
                age++;
                if (drone.isRemoved() || !isControlling(Minecraft.getInstance().player, drone) || age > 200) {
                    this.volume = 0.0F;
                    stop();
                }
            }
        }

        private static final class InteriorSound extends AbstractTickableSoundInstance {
            private final AddonDroneEntity drone;
            boolean shouldStop;
            boolean terminated;

            InteriorSound(AddonDroneEntity drone) {
                super(ModSounds.FPV_DRONE_ENGINE_INT.get(), SoundSource.PLAYERS, drone.level().random);
                this.drone = drone;
                this.looping = true;
                this.delay = 0;
                this.relative = true;
                this.volume = 0.2F;
                this.pitch = 1.0F;
            }

            @Override
            public void tick() {
                if (!shouldStop && !drone.isRemoved() && isControlling(Minecraft.getInstance().player, drone)) {
                    float power = Math.abs(SbwVehicleCompat.getPower(drone));
                    this.volume = Mth.clamp(0.2F + power * 1.2F, 0.2F, 1.0F);
                    this.pitch = Mth.clamp(0.8F + power * 0.6F, 0.8F, 1.4F);
                } else {
                    terminated = true;
                    this.volume = 0.0F;
                    stop();
                }
            }
        }
    }
}
