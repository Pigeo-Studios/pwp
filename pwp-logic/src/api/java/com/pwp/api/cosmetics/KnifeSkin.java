package com.pwp.api.cosmetics;

import java.util.function.Predicate;

/**
 * Скин ножа LR Tactical — меняет ТОЛЬКО вид, как скин ствола TaCZ: LR Tactical рисует нож по NBT {@code DisplayId}
 * ({@code IMeleeWeapon.getDisplayId}, нет — по id ножа), а бьёт по {@code MeleeWeaponId} (индекс с уроном). Поэтому
 * скин = «показывать display X»; id ножа и характеристики не меняются никогда.
 *
 * <p>Каталог core: {@code slotType = KNIFE}, {@code weaponTag} = базовый нож ({@code cs2_wt:bayonet}),
 * {@code modelPath = melee:<id display>} ({@code melee:cs2_wt:karobsidian} — display ножа из пака ножей CS2).
 * Надетый — экипировка {@code (KNIFE, role=ALL)}: один нож на все роли.
 *
 * <p>Скин ставится только на «свои» ножи ({@code ours} — ножи пака CS2, {@link #CS2_NS}): на чужие предметы LR Tactical
 * (бита, щит) чужой вид не годится.
 */
public record KnifeSkin(String skinId, String baseId, String displayId) {
    public static final String SLOT = "KNIFE";
    public static final String MELEE_PREFIX = "melee:";
    /** NBT LR Tactical: id ножа (характеристики). */
    public static final String MELEE_TAG = "MeleeWeaponId";
    /** NBT LR Tactical: вид ножа. */
    public static final String DISPLAY_TAG = "DisplayId";
    /** Метка «display поставил PWP» (та же, что у стволов) — снимаем только свой. */
    public static final String MARK_TAG = WeaponSkin.MARK_TAG;
    /** Неймспейс пака ножей CS2 (кит-ножи и скины). */
    public static final String CS2_NS = "cs2_wt";

    /** Нож пака CS2 — на него можно надеть скин. */
    public static boolean isCs2Knife(String meleeId) {
        return meleeId != null && meleeId.startsWith(CS2_NS + ":");
    }

    public static KnifeSkin parse(String skinId, String slotType, String weaponTag, String modelPath) {
        if (skinId == null || !SLOT.equals(slotType) || modelPath == null || !modelPath.startsWith(MELEE_PREFIX))
            return null;
        String display = modelPath.substring(MELEE_PREFIX.length()).trim();
        String base = weaponTag == null ? "" : weaponTag.trim();
        if (!WeaponSkin.validId(display) || !WeaponSkin.validId(base)) return null;
        return new KnifeSkin(skinId, base, display);
    }

    public static String modelPath(String displayId) {
        return MELEE_PREFIX + displayId;
    }

    public enum Action {
        NONE,
        /** Поставить {@code DisplayId = want} и метку. */
        SET,
        /** Снять свой {@code DisplayId} и метку. */
        CLEAR
    }

    /**
     * Решение для одного ножа инвентаря. {@code want} — display надетого скина (null — не надет), {@code melee} — id ножа,
     * {@code display}/{@code marked} — текущий {@code DisplayId} и его ставил ли PWP. Чужой (не помеченный) display не
     * трогаем, если скина нет.
     */
    public static Action decide(String want, String melee, String display, boolean marked, Predicate<String> bases) {
        if (melee == null || melee.isEmpty()) return Action.NONE;
        boolean ours = bases != null && bases.test(melee);
        String cur = display == null ? "" : display;
        if (want != null && !want.isEmpty() && ours) return want.equals(cur) && marked ? Action.NONE : Action.SET;
        return marked ? Action.CLEAR : Action.NONE;
    }
}
