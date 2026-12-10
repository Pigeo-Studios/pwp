package com.pigeostudios.pwp.warfare.vehicles;

import java.util.List;

/**
 * Пополнение БК машины на станции техники — до того, что лежало в слоте при выставлении. Шаг раз в секунду —
 * ~1 % запаса слота (не меньше одной штуки). Запас слота — число предметов, а у коробки патронов SBW
 * ({@code superbwarfare:ammo_box}) — число патронов в её NBT по ключам {@link #AMMO_KEYS}: коробка всегда «1 штука»,
 * и по числу предметов станция считала бы пустую коробку полной.
 */
public final class VehicleRearm {
    private VehicleRearm() {}

    /** Ключи NBT патронов по типу у коробки SBW ({@code Ammo.serializationName}: тип в CamelCase + "Ammo"). */
    public static final List<String> AMMO_KEYS =
            List.of("HandgunAmmo", "RifleAmmo", "ShotgunAmmo", "SniperAmmo", "HeavyAmmo");

    /** Сколько добавить за один шаг к запасу {@code target}. */
    public static int step(int target) {
        return Math.max(1, (int) Math.ceil(target * 0.01));
    }

    /** Запас после одного шага: не больше цели; лишнее (поднятое игроком) не трогаем. */
    public static int next(int target, int current) {
        if (target <= 0 || current >= target) return current;
        return Math.min(target, Math.max(0, current) + step(target));
    }
}
