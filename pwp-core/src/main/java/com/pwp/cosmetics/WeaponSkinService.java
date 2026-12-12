package com.pwp.cosmetics;

import com.pwp.api.cosmetics.KnifeSkin;
import com.pwp.api.cosmetics.WeaponSkin;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * Вид оружия на сервере: скины стволов TaCZ (этап 11) и ножей LR Tactical (кейсы).
 *
 * <p>Стволы: GunId → display надетых скинов; раз в 2 с (и сразу после экипировки) стволы в инвентаре получают
 * {@code GunDisplayId} своего скина с меткой {@link WeaponSkin#MARK_TAG}; снятый скин — метка и display убираются.
 * {@code GunId} не меняется никогда.
 *
 * <p>Ножи LR Tactical: так же, как стволы, — {@code DisplayId} (вид) с той же меткой; {@code MeleeWeaponId} (урон)
 * не меняется. Ставится только на ножи пака CS2 ({@link #KNIFE_BASES}); скины — display того же пака.
 *
 * <p>Работает для любого источника предмета (кит, пополнение, подобранный с земли); другие игроки видят новый вид
 * обычным NBT предмета.
 */
public final class WeaponSkinService {
    private static final Map<UUID, Map<String, String>> EQUIPPED = new ConcurrentHashMap<>();
    /** Надетый нож: игрок → display скина ({@code cs2_wt:karobsidian}). */
    private static final Map<UUID, String> KNIVES = new ConcurrentHashMap<>();
    /** Отделка на стволах игрока, износ её экземпляра (тысячные 0..999) и узор экземпляра (0..999, сдвиг узора). */
    public record FinishPick(com.pwp.api.cosmetics.GunFinish finish, int wear, int seed) {
        public FinishPick(com.pwp.api.cosmetics.GunFinish finish, int wear) {
            this(finish, wear, 0);
        }
    }

    /** Надетая отделка стволов: игрок → отделка (одна на все стволы). */
    private static final Map<UUID, FinishPick> FINISHES = new ConcurrentHashMap<>();
    /** Проба админа ({@code /pwpskin finish}) — поверх надетой, до перезахода. */
    private static final Map<UUID, FinishPick> TRIAL = new ConcurrentHashMap<>();
    /** Выключатель {@code gunFinishes} (pwp-game ставит из {@code pwpwarfare-common.toml}); выкл — отделки снимаются. */
    public static volatile java.util.function.BooleanSupplier finishesEnabled = () -> true;
    /** Паки (неймспейсы GunId), чьи стволы можно красить — {@code gunFinishPacks}; {@code *} — все. */
    public static volatile java.util.function.Supplier<java.util.Collection<String>> finishPacks =
            () -> java.util.List.of("*");
    /** Базовые ножи китов PWP — на них ставится скин (те же характеристики, что у скинов). */
    public static final java.util.function.Predicate<String> KNIFE_BASES = com.pwp.api.cosmetics.KnifeSkin::isCs2Knife;

    private static final int PERIOD_TICKS = 40;

    private WeaponSkinService() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(WeaponSkinService::onTick);
        MinecraftForge.EVENT_BUS.addListener(WeaponSkinService::onLogout);
        MinecraftForge.EVENT_BUS.addListener(WeaponSkinService::onPickup);
    }

    /** Подобрал предмет — вид ставим сразу, а не через период опроса. */
    private static void onPickup(net.minecraftforge.event.entity.player.PlayerEvent.ItemPickupEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) apply(p);
    }

    public static void put(UUID player, WeaponSkin skin) {
        EQUIPPED.computeIfAbsent(player, k -> new ConcurrentHashMap<>()).put(skin.gunId(), skin.displayId());
    }

    public static void remove(UUID player, String gunId) {
        Map<String, String> m = EQUIPPED.get(player);
        if (m != null) m.remove(gunId);
    }

    public static void putKnife(UUID player, KnifeSkin skin) {
        KNIVES.put(player, skin.displayId());
    }

    public static void removeKnife(UUID player) {
        KNIVES.remove(player);
    }

    public static void putFinish(UUID player, com.pwp.api.cosmetics.GunFinish f, int wear) {
        putFinish(player, f, wear, 0);
    }

    public static void putFinish(UUID player, com.pwp.api.cosmetics.GunFinish f, int wear, int seed) {
        FINISHES.put(player, new FinishPick(f, Math.max(0, Math.min(999, wear)), Math.max(0, Math.min(999, seed))));
    }

    public static void removeFinish(UUID player) {
        FINISHES.remove(player);
    }

    /** Проба отделки админом (null — убрать пробу, вернуть надетую). */
    public static void trialFinish(UUID player, FinishPick pick) {
        if (pick == null) TRIAL.remove(player);
        else TRIAL.put(player, pick);
    }

    public static void clear(UUID player) {
        EQUIPPED.remove(player);
        KNIVES.remove(player);
        FINISHES.remove(player);
        TRIAL.remove(player);
    }

    /** Надетые скины стволов (GunId → display) — для экрана арсенала и отладки. */
    public static Map<String, String> of(UUID player) {
        return EQUIPPED.getOrDefault(player, Map.of());
    }

    /** Применить к инвентарю сейчас (после экипировки — чтобы ствол или нож в руках сменил вид сразу). */
    public static void apply(ServerPlayer p) {
        Map<String, String> eq = EQUIPPED.getOrDefault(p.getUUID(), Map.of());
        String knife = KNIVES.get(p.getUUID());
        FinishPick finish =
                finishesEnabled.getAsBoolean() ? TRIAL.getOrDefault(p.getUUID(), FINISHES.get(p.getUUID())) : null;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            applyTo(st, eq);
            applyFinish(st, finish);
            applyKnife(st, knife);
        }
    }

    /** Один предмет: не ствол TaCZ (нет GunId) — не трогаем. */
    public static boolean applyTo(ItemStack stack, Map<String, String> eq) {
        if (stack.isEmpty() || !stack.hasTag()) return false;
        CompoundTag tag = stack.getTag();
        if (!tag.contains("GunId", 8)) return false;
        String gun = tag.getString("GunId");
        String cur = tag.getString(WeaponSkin.DISPLAY_TAG);
        boolean marked = tag.getBoolean(WeaponSkin.MARK_TAG);
        switch (WeaponSkin.decide(eq, gun, cur, marked)) {
            case SET -> {
                tag.putString(WeaponSkin.DISPLAY_TAG, eq.get(gun));
                tag.putBoolean(WeaponSkin.MARK_TAG, true);
                return true;
            }
            case CLEAR -> {
                tag.remove(WeaponSkin.DISPLAY_TAG);
                tag.remove(WeaponSkin.MARK_TAG);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Отделка ствола TaCZ: NBT {@link com.pwp.api.cosmetics.GunFinish#TAG} = id (клиент перекрашивает родную текстуру).
     * На стволе со своим display-скином PWP отделки нет — у скина своя текстура. true — NBT изменён.
     */
    public static boolean applyFinish(ItemStack stack, FinishPick finish) {
        if (stack.isEmpty() || !stack.hasTag()) return false;
        CompoundTag tag = stack.getTag();
        if (!tag.contains("GunId", 8)) return false;
        boolean allowed = finish != null
                && finish.finish() != null
                && !tag.getBoolean(WeaponSkin.MARK_TAG)
                && com.pwp.api.cosmetics.GunFinish.packAllowed(tag.getString("GunId"), finishPacks.get());
        String want = allowed ? finish.finish().id() : "";
        int wantWear = allowed ? finish.wear() : 0;
        String cur = tag.getString(com.pwp.api.cosmetics.GunFinish.TAG);
        int curWear = tag.getInt(com.pwp.api.cosmetics.GunFinish.WEAR_TAG);
        int wantSeed = allowed ? finish.seed() : 0;
        int curSeed = tag.getInt(com.pwp.api.cosmetics.GunFinish.SEED_TAG);
        if (want.equals(cur) && wantWear == curWear && wantSeed == curSeed) return false;
        if (want.isEmpty()) {
            tag.remove(com.pwp.api.cosmetics.GunFinish.TAG);
            tag.remove(com.pwp.api.cosmetics.GunFinish.WEAR_TAG);
            tag.remove(com.pwp.api.cosmetics.GunFinish.SEED_TAG);
        } else {
            tag.putString(com.pwp.api.cosmetics.GunFinish.TAG, want);
            tag.putInt(com.pwp.api.cosmetics.GunFinish.WEAR_TAG, wantWear);
            if (wantSeed > 0) tag.putInt(com.pwp.api.cosmetics.GunFinish.SEED_TAG, wantSeed);
            else tag.remove(com.pwp.api.cosmetics.GunFinish.SEED_TAG);
        }
        return true;
    }

    /**
     * Один нож LR Tactical (есть {@code MeleeWeaponId}): ставит/снимает {@code DisplayId} — только вид; id ножа и урон не
     * меняются. Остальное не трогаем. true — NBT изменён.
     */
    public static boolean applyKnife(ItemStack stack, String want) {
        if (stack.isEmpty() || !stack.hasTag()) return false;
        CompoundTag tag = stack.getTag();
        if (!tag.contains(KnifeSkin.MELEE_TAG, 8)) return false;
        String melee = tag.getString(KnifeSkin.MELEE_TAG);
        String display = tag.getString(KnifeSkin.DISPLAY_TAG);
        boolean marked = tag.getBoolean(KnifeSkin.MARK_TAG);
        switch (KnifeSkin.decide(want, melee, display, marked, KNIFE_BASES)) {
            case SET -> {
                tag.putString(KnifeSkin.DISPLAY_TAG, want);
                tag.putBoolean(KnifeSkin.MARK_TAG, true);
                return true;
            }
            case CLEAR -> {
                tag.remove(KnifeSkin.DISPLAY_TAG);
                tag.remove(KnifeSkin.MARK_TAG);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p)) return;
        if ((com.pwp.api.time.GameClock.serverTicks(p.server) + p.getId()) % PERIOD_TICKS != 0) return;
        apply(p);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        clear(e.getEntity().getUUID());
    }
}
