package com.pwp.lobby.gadget;

import com.pwp.api.ServerRole;
import com.pwp.api.bot.Bots;
import com.pwp.api.cosmetics.Paintball;
import com.pwp.api.lobby.LobbyGadget;
import com.pwp.api.lobby.LobbySit;
import com.pwp.api.security.Supporters;
import com.pwp.api.time.GameClock;
import com.pwp.cosmetics.support.PaintballService;
import com.pwp.lobby.sit.SitService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Предметы-игрушки лобби ({@link LobbyGadget}): «Сесть» (седло), маркер пейнтбола (звёздочка фейерверка цвета краски
 * игрока), хлопушка (ракета). ПКМ с предметом — действие; ваниль у этих предметов выключена (ракета не взлетает,
 * седло не надевается). Сервер раз в секунду кладёт недостающие (правая часть хотбара), снимает лишние, повторы и
 * чужие ступени; выбросить нельзя, при смерти не выпадают. На матч-сервере только снимает. Обработчики ПКМ работают и
 * на клиенте — чтобы он не предсказывал ванильное действие предмета.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LobbyGadgets {
    private static final int SYNC_TICKS = 20;

    /** Когда игрушки не трогать (дуэль: инвентарь лобби отложен, его вернут как был) — ставит pwp-game. */
    private static volatile Predicate<ServerPlayer> paused = p -> false;

    private LobbyGadgets() {}

    public static void pauseWhen(Predicate<ServerPlayer> rule) {
        paused = rule == null ? p -> false : rule;
    }

    /** Игрушка в стопке или {@code null}. */
    public static LobbyGadget of(ItemStack st) {
        if (st == null || st.isEmpty() || !st.hasTag()) return null;
        CompoundTag tag = st.getTag();
        return tag.contains(LobbyGadget.NBT) ? LobbyGadget.byId(tag.getString(LobbyGadget.NBT)) : null;
    }

    static ItemStack stack(LobbyGadget g, ServerPlayer p) {
        ItemStack st =
                switch (g) {
                    case SIT -> new ItemStack(Items.SADDLE);
                    case PAINT -> new ItemStack(Items.FIREWORK_STAR);
                    case POPPER -> new ItemStack(Items.FIREWORK_ROCKET);
                };
        st.getOrCreateTag().putString(LobbyGadget.NBT, g.id());
        if (g == LobbyGadget.PAINT) { // звёздочка красится цветом краски игрока
            CompoundTag ex = new CompoundTag();
            ex.putIntArray("Colors", new int[] {Paintball.color(p.getUUID())});
            st.getOrCreateTag().put("Explosion", ex);
        }
        String key = "item.pwp_core.gadget." + g.id();
        st.setHoverName(
                Component.translatable(key).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GOLD)));
        ListTag lore = new ListTag();
        for (String line : new String[] {key + ".lore", key + ".lore2"})
            lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.translatable(line)
                    .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        st.getOrCreateTagElement("display").put("Lore", lore);
        st.hideTooltipPart(ItemStack.TooltipPart.ADDITIONAL); // «длительность полёта», «форма: шар»
        return st;
    }

    // ── выдача ──

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || GameClock.serverTicks(e.getServer()) % SYNC_TICKS != 0) return;
        boolean lobby = !ServerRole.isMatchServer();
        for (ServerPlayer p : new ArrayList<>(e.getServer().getPlayerList().getPlayers())) {
            if (Bots.isBot(p) || (lobby && (p.isSpectator() || paused.test(p)))) continue;
            sync(p, lobby);
        }
    }

    /** Лишнее и повторы — снять; недостающее положенное — положить. Вне лобби положено ничего. */
    private static void sync(ServerPlayer p, boolean lobby) {
        int tier = lobby ? Supporters.perkTier(p) : 0;
        Set<LobbyGadget> have = EnumSet.noneOf(LobbyGadget.class);
        LobbyGadget carried = of(p.containerMenu.getCarried()); // держит курсором в инвентаре — тоже «есть»
        if (carried != null && !keep(carried, lobby, tier, have)) p.containerMenu.setCarried(ItemStack.EMPTY);
        Inventory inv = p.getInventory();
        boolean[] empty = new boolean[LobbyGadget.MAIN_SLOTS];
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            LobbyGadget g = of(st);
            if (g != null && !keep(g, lobby, tier, have)) {
                inv.setItem(i, ItemStack.EMPTY);
                st = ItemStack.EMPTY;
            }
            if (i < empty.length) empty[i] = st.isEmpty();
        }
        if (!lobby) return;
        for (LobbyGadget g : LobbyGadget.values()) {
            if (have.contains(g) || !g.allowed(tier)) continue;
            int slot = g.place(empty);
            if (slot < 0) continue;
            inv.setItem(slot, stack(g, p));
            empty[slot] = false;
        }
    }

    private static boolean keep(LobbyGadget g, boolean lobby, int tier, Set<LobbyGadget> have) {
        return lobby && g.allowed(tier) && have.add(g);
    }

    // ── ПКМ ──

    /** ПКМ в воздух (или блок/игрок не перехватили) — действие игрушки. Зажатая ПКМ повторяется раз в 4 тика. */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        LobbyGadget g = of(e.getItemStack());
        if (g == null) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.CONSUME);
        if (e.getLevel().isClientSide() || ServerRole.isMatchServer() || !(e.getEntity() instanceof ServerPlayer p))
            return;
        switch (g) {
            case SIT -> SitService.sitHere(p);
            case PAINT -> PaintballService.fire(p, Paintball.PAINT);
            case POPPER -> PaintballService.fire(p, Paintball.CONFETTI);
        }
    }

    /**
     * ПКМ игрушкой по блоку: «Сесть» по ступеньке/плите — сесть на неё (сажает {@link SitService}, он раньше); иначе
     * блок работает как обычно (дверь, кнопка), а ванильное действие предмета (ракета с земли) выключено — нажатие
     * уходит в {@link #onRightClickItem}.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        LobbyGadget g = of(e.getItemStack());
        if (g == null) return;
        if (g == LobbyGadget.SIT && seatable(e)) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.CONSUME);
            return;
        }
        e.setUseItem(Event.Result.DENY);
    }

    /** То же правило, что у {@link SitService}: клиент по нему не шлёт «ПКМ в воздух» после посадки на ступеньку. */
    private static boolean seatable(PlayerInteractEvent.RightClickBlock e) {
        BlockPos pos = e.getPos();
        return e.getFace() != Direction.DOWN
                && !e.getEntity().isShiftKeyDown()
                && SitService.surface(e.getLevel().getBlockState(pos)) >= 0
                && LobbySit.inReach(e.getEntity().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
    }

    /** ПКМ игрушкой по игроку — мимо ванили (седло на сущность), сразу выстрел/посадка. */
    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract e) {
        if (of(e.getItemStack()) == null) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.PASS);
    }

    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific e) {
        if (of(e.getItemStack()) == null) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.PASS);
    }

    // ── не выбросить, не потерять ──

    /** Q — вернуть в руку (слот выбран и пуст); бросил из инвентаря — разложит выдача. */
    @SubscribeEvent
    public static void onToss(ItemTossEvent e) {
        ItemStack st = e.getEntity().getItem();
        if (of(st) == null) return;
        e.setCanceled(true);
        Inventory inv = e.getPlayer().getInventory();
        if (!e.getPlayer().level().isClientSide() && inv.getItem(inv.selected).isEmpty())
            inv.setItem(inv.selected, st.copy());
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent e) {
        e.getDrops().removeIf(it -> of(it.getItem()) != null);
    }
}
