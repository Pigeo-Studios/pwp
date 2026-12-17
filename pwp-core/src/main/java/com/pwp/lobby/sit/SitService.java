package com.pwp.lobby.sit;

import com.pwp.api.ServerRole;
import com.pwp.api.lobby.LobbyGadget;
import com.pwp.api.lobby.LobbySit;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.lobby.gadget.LobbyGadgets;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * «Сесть» в лобби ({@link LobbySit}): ПКМ предметом «Сесть» из хотбара лобби ({@link LobbyGadgets}) — на месте или
 * на ступеньку/нижнюю плиту, в которую смотришь; то же пустой рукой по ступеньке или плите. Сиденье — невидимая
 * стойка-маркер (без хитбокса, неуязвимая), игрок на ней в позе седока; встал (Shift, вышел, умер) — стойка снимается. В мир не сохраняется: оставшиеся после сбоя стойки с
 * меткой {@link #TAG} в мир не пускаются. Только лобби — на матч-сервере ничего не делает.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SitService {
    static final String TAG = "pwp_seat";

    /** Сиденье и где встать: ванильный «слезть» со стойки ниже пола опускает игрока на блок вниз — в пол. */
    private record Seat(ArmorStand stand, double x, double y, double z) {}

    /** Игрок → его сиденье. */
    private static final Map<UUID, Seat> SEATS = new ConcurrentHashMap<>();

    private SitService() {}

    static boolean enabled() {
        return !ServerRole.isMatchServer();
    }

    /**
     * ПКМ предметом «Сесть» в воздух: сесть на месте (на ступеньке/плите под ногами — на неё). Уже сидит — ничего:
     * встают Shift'ом, а зажатая ПКМ повторяется и иначе тут же подняла бы.
     */
    public static void sitHere(ServerPlayer p) {
        if (!enabled() || p.isPassenger()) return;
        ServerLevel level = p.serverLevel();
        BlockPos below = BlockPos.containing(p.getX(), p.getY() - 0.01, p.getZ());
        BlockState st = level.getBlockState(below);
        double surface = surface(st);
        if (surface >= 0) {
            sit(p, below, below.getX() + 0.5, below.getY() + surface, below.getZ() + 0.5, yaw(st, p), false);
        } else {
            sit(p, below, p.getX(), p.getY(), p.getZ(), p.getYRot(), false);
        }
    }

    /** ПКМ пустой рукой или предметом «Сесть» по ступеньке/нижней плите — сесть на неё. */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() || !enabled() || e.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(e.getEntity() instanceof ServerPlayer p) || p.isShiftKeyDown()) return;
        boolean sitItem = LobbyGadgets.of(p.getMainHandItem()) == LobbyGadget.SIT;
        if ((!sitItem && !p.getMainHandItem().isEmpty()) || !p.getOffhandItem().isEmpty()) return;
        BlockPos pos = e.getPos();
        BlockState st = p.serverLevel().getBlockState(pos);
        double surface = surface(st);
        if (surface < 0 || e.getFace() == Direction.DOWN) return;
        if (!LobbySit.inReach(p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5))) return;
        if (sit(p, pos, pos.getX() + 0.5, pos.getY() + surface, pos.getZ() + 0.5, yaw(st, p), true)) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /** Высота сиденья внутри блока: ступенька и плита нижней половины — 0,5; иначе −1 (сесть нельзя). */
    public static double surface(BlockState st) {
        if (st.getBlock() instanceof StairBlock && st.getValue(StairBlock.HALF) == Half.BOTTOM) return 0.5;
        if (st.getBlock() instanceof SlabBlock && st.getValue(SlabBlock.TYPE) == SlabType.BOTTOM) return 0.5;
        return -1;
    }

    /** На ступеньке — лицом от спинки; иначе — куда смотрел. */
    private static float yaw(BlockState st, ServerPlayer p) {
        if (st.getBlock() instanceof StairBlock)
            return st.getValue(StairBlock.FACING).getOpposite().toYRot();
        return p.getYRot();
    }

    private static boolean sit(
            ServerPlayer p, BlockPos block, double x, double surfaceY, double z, float yaw, boolean onBlock) {
        ServerLevel level = p.serverLevel();
        GameType mode = p.gameMode.getGameModeForPlayer();
        boolean taken = !level.getEntitiesOfClass(
                        ArmorStand.class,
                        new AABB(x - 0.4, surfaceY - 1, z - 0.4, x + 0.4, surfaceY + 0.5, z + 0.4),
                        a -> a.getTags().contains(TAG))
                .isEmpty();
        boolean grounded = p.onGround() && !p.isInWater() && !p.getAbilities().flying;
        LobbySit.Deny deny = LobbySit.check(
                p.isAlive(), mode == GameType.SPECTATOR, p.isPassenger(), p.isSleeping(), grounded, onBlock, taken);
        switch (deny) {
            case BUSY:
                return false;
            case NOT_GROUNDED:
                PlayerFeedback.deny(p, "pwp_core.sit.not_grounded");
                return false;
            case TAKEN:
                PlayerFeedback.deny(p, "pwp_core.sit.taken");
                return false;
            default:
                break;
        }
        ArmorStand seat = EntityType.ARMOR_STAND.create(level);
        if (seat == null) return false;
        CompoundTag nbt = new CompoundTag();
        nbt.putBoolean("Marker", true);
        nbt.putBoolean("Invisible", true);
        seat.readAdditionalSaveData(nbt);
        seat.moveTo(x, LobbySit.seatY(surfaceY), z, yaw, 0F);
        seat.setNoGravity(true);
        seat.setInvulnerable(true);
        seat.setSilent(true);
        seat.addTag(TAG);
        // встать — туда же, где сел: на пол или на поверхность ступеньки/плиты
        SEATS.put(
                p.getUUID(),
                new Seat(seat, x, surfaceY, z)); // до addFreshEntity: onJoinLevel пускает только сиденья из списка
        if (!level.addFreshEntity(seat)) {
            SEATS.remove(p.getUUID());
            return false;
        }
        if (!p.startRiding(seat, true)) {
            SEATS.remove(p.getUUID());
            seat.discard();
            return false;
        }
        p.setYRot(yaw);
        p.setYHeadRot(yaw);
        return true;
    }

    private static void stand(ServerPlayer p) {
        Seat seat = SEATS.remove(p.getUUID());
        if (seat == null) return;
        if (p.getVehicle() == seat.stand) p.stopRiding();
        seat.stand.discard();
        liftOut(p, seat);
    }

    /** Ванильный «слезть» поставил ниже, чем сидел (в пол) — вернуть на место. */
    private static void liftOut(ServerPlayer p, Seat seat) {
        if (p.isRemoved() || p.isPassenger() || p.getY() >= seat.y - 0.01) return;
        p.teleportTo(seat.x, seat.y, seat.z);
        p.resetFallDistance();
    }

    /** Встал (Shift), умер, телепортировали — пустое сиденье снимаем. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || SEATS.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Seat>> it = SEATS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Seat> en = it.next();
            Seat seat = en.getValue();
            if (seat.stand.isRemoved() || seat.stand.getPassengers().isEmpty()) {
                it.remove();
                seat.stand.discard();
                ServerPlayer p = e.getServer().getPlayerList().getPlayer(en.getKey());
                if (p != null) liftOut(p, seat);
            }
        }
    }

    /** Сиденье, оставшееся в мире после сбоя, в мир не пускаем. */
    @SubscribeEvent
    public static void onJoinLevel(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !e.getEntity().getTags().contains(TAG)) return;
        for (Seat seat : SEATS.values()) if (seat.stand == e.getEntity()) return;
        e.setCanceled(true);
    }

    /** Вышел сидя — встаёт до сохранения, иначе сиденье записалось бы в его данные. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) stand(p);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent e) {
        for (Seat seat : SEATS.values()) seat.stand.discard();
        SEATS.clear();
    }
}
