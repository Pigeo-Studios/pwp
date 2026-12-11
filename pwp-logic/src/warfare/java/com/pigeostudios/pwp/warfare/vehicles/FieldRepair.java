package com.pigeostudios.pwp.warfare.vehicles;

import java.util.Locale;

/**
 * Потолок полевого ремонта (как в Squad): ремонтным ключом в поле машину чинят не до конца — лёгкую до 100 %,
 * бронетехнику — до доли здоровья, дальше только станция техники ({@code VehicleStationBlockEntity}, ремонт за стройку
 * ФОБа). У машины SBW одно здоровье (в Squad — двигатель до 80 %, башня до 25–50 %), поэтому потолок — один на машину,
 * по категории пула ({@link VehicleCategory}).
 *
 * <p>Доли выбраны сами, в Squad для одного общего здоровья не опубликованы: БТР/БМП/ЗСУ — 80 % (как двигатель в
 * Squad), танк — 60 % (между двигателем 80 % и башней 25–50 %), вертолёт — 80 %. Неизвестная категория (машина без
 * записи PWP, танкодром лобби) — без потолка.
 */
public final class FieldRepair {
    private FieldRepair() {}

    /** Доля максимального здоровья, до которой машину можно починить в поле (0…1). */
    public static float cap(String category) {
        String c = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "TANK" -> 0.60F;
            case "APC", "IFV", "AA", "HELI_TRANSPORT", "HELI_ATTACK", "CAS_FIGHTER" -> 0.80F;
            default -> 1F; // лёгкая техника, транспорт, снабжение, мотоцикл, неизвестная
        };
    }

    /**
     * Сколько здоровья полевой ремонт может добавить: не выше потолка категории. 0 — дальше чинить только на станции
     * (или машина и так цела).
     */
    public static float allowed(String category, float health, float max, float amount) {
        if (amount <= 0 || max <= 0) return 0;
        float ceiling = max * cap(category);
        if (health >= ceiling - 1e-3F) return 0;
        return Math.min(amount, ceiling - health);
    }

    /** Упёрся ли ремонт в потолок поля (а не в полное здоровье): тогда игроку — «дальше только на станции». */
    public static boolean capped(String category, float health, float max) {
        return cap(category) < 1F && max > 0 && health >= max * cap(category) - 1e-3F;
    }

    /** Потолок в процентах для сообщения игроку. */
    public static int capPercent(String category) {
        return Math.round(cap(category) * 100);
    }
}
