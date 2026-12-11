package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.AmmoBagBlock;
import com.pigeostudios.pwp.warfare.block.AmmoBagBlockEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pwp.api.net.Net;
import com.pwp.api.util.PlayerFeedback;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * Мешок с патронами стрелка — единственная точка правил (как в Squad):
 *
 * <ul>
 *   <li>пополнить кит может любой игрок команды хозяина; цена — по предметам ({@link ResupplyHandler#refillFromBag},
 *       таблица {@code AmmoBagCost}: магазин дешевле гранаты, труба дороже всего), из запаса мешка (100 очков); пустой
 *       мешок исчезает;
 *   <li>забрать — хозяин или стрелок той же команды; запас уходит в предмет ({@link AmmoBagBlock#ITEM_POINTS});
 *   <li>враг не пользуется и не забирает;
 *   <li>один мешок в мире на игрока — новый убирает прежний.
 * </ul>
 */
public final class AmmoBagService {
    private AmmoBagService() {}

    public static final int REARM = 0;
    public static final int PICK_UP = 1;
    private static final double REACH_SQ = 6 * 6;

    /** Хозяин → где лежит его мешок. */
    private static final Map<UUID, GlobalPos> BAGS = new ConcurrentHashMap<>();

    /** Действие с мешком из кругового меню. */
    public record Action(BlockPos pos, int action) implements Net.C2S {
        public static void encode(Action m, FriendlyByteBuf b) {
            b.writeBlockPos(m.pos);
            b.writeVarInt(m.action);
        }

        public static Action decode(FriendlyByteBuf b) {
            return new Action(b.readBlockPos(), b.readVarInt());
        }

        @Override
        public String validate() {
            return action == REARM || action == PICK_UP ? null : "action: неизвестное действие";
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, pos, action);
        }
    }

    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Action.class, Action::encode, Action::decode)
                .nextId();
    }

    /** Мешок поставлен: прежний мешок того же игрока убирается. */
    public static void placed(ServerLevel level, BlockPos pos, ServerPlayer owner) {
        GlobalPos prev = BAGS.put(owner.getUUID(), GlobalPos.of(level.dimension(), pos));
        if (prev == null || prev.pos().equals(pos)) return;
        ServerLevel pl = level.getServer().getLevel(prev.dimension());
        if (pl != null
                && pl.isLoaded(prev.pos())
                && pl.getBlockEntity(prev.pos()) instanceof AmmoBagBlockEntity old
                && owner.getUUID().equals(old.owner())) {
            pl.removeBlock(prev.pos(), false);
        }
    }

    /** Стрелок по названию кита (Rifleman — как в шаблонах ролей). */
    public static boolean isRifleman(String kit) {
        return kit != null && kit.toLowerCase(Locale.ROOT).contains("rifleman");
    }

    /** Можно ли игроку забрать мешок (то же правило показывает клиентское меню). */
    public static boolean canPickUp(UUID player, String playerTeam, String playerKit, UUID owner, String bagTeam) {
        if (owner != null && owner.equals(player)) return true;
        return bagTeam != null && bagTeam.equalsIgnoreCase(playerTeam) && isRifleman(playerKit);
    }

    static void act(ServerPlayer p, BlockPos pos, int action) {
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(pos) || p.getEyePosition().distanceToSqr(pos.getCenter()) > REACH_SQ) return;
        if (!(level.getBlockEntity(pos) instanceof AmmoBagBlockEntity bag)) return;
        String team = p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "";
        if (!p.isCreative() && !bag.team().isEmpty() && !bag.team().equalsIgnoreCase(team)) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.ammo_bag.enemy");
            return;
        }
        if (action == PICK_UP) {
            String kit = WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT);
            if (!p.isCreative() && !canPickUp(p.getUUID(), team, kit, bag.owner(), bag.team())) {
                PlayerFeedback.deny(p, "pwpwarfare.msg.ammo_bag.not_yours");
                return;
            }
            ItemStack item = new ItemStack(ModItems.AMMO_BAG.get());
            item.getOrCreateTag().putInt(AmmoBagBlock.ITEM_POINTS, bag.points());
            if (bag.owner() != null) BAGS.remove(bag.owner(), GlobalPos.of(level.dimension(), pos));
            level.removeBlock(pos, false);
            if (!p.getInventory().add(item)) p.drop(item, false);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 1F, 1F);
            return;
        }
        var r = ResupplyHandler.refillFromBag(p, bag.points());
        ResupplyHandler.tellRefill(p, r);
        if (r.denyKey() != null) return;
        bag.spend(r.spend());
        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1F, 1F);
        if (bag.points() <= 0) {
            if (bag.owner() != null) BAGS.remove(bag.owner(), GlobalPos.of(level.dimension(), pos));
            level.removeBlock(pos, false);
            PlayerFeedback.info(p, "pwpwarfare.msg.ammo_bag.empty");
        }
    }
}
