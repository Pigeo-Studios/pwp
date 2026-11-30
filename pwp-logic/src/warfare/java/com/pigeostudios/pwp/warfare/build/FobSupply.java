package com.pigeostudios.pwp.warfare.build;

import java.util.Locale;

/**
 * Снабжение ФОБа как в Squad: два отдельных ресурса — очки стройки («молоточки», тратит лопата/каталог) и
 * боеприпасы (тратит пополнение кита, мины миномёта, ПТУР). Логистика выгружает из своего бака ({@link TruckSupply}). Пополнение кита
 * стоит по роли и бывает частичным, если боеприпасов меньше цены.
 */
public final class FobSupply {
    /** Потолок каждого пула ФОБа. */
    public static final int CAP = 3000;
    /** Стартовые очки нового ФОБа (каждого пула): как в Squad — ноль, запас привозит логистика (TruckSupply). */
    public static final int START = 0;

    private FobSupply() {}

    /** Пул после пополнения (с потолком). */
    public static int add(int current, int amount) {
        return Math.max(0, Math.min(CAP, current + Math.max(0, amount)));
    }

    /**
     * Цена полного пополнения кита в боеприпасах ФОБа (решение без владельца, ROADMAP «Решения»): тяжёлые роли
     * дороже, медик и офицер дешевле.
     */
    public static int roleCost(String kit) {
        String k = kit == null ? "" : kit.toLowerCase(Locale.ROOT);
        if (k.contains("hat")) return 60;
        if (k.contains("lat") || k.contains("anti_air")) return 40;
        if (k.contains("sapper")) return 35;
        if (k.contains("lmg") || k.contains("hmg") || k.contains("grenadier")) return 30;
        if (k.contains("sniper") || k.contains("marksman")) return 25;
        if (k.contains("medic") || k.contains("officer")) return 20;
        return 15;
    }

    /**
     * Итог пополнения: сколько очков списать и какую долю недостающего выдать (0..1). {@code denyKey != null} —
     * отказ с причиной (lang).
     */
    public record Refill(int spend, double fraction, String denyKey) {
        static Refill deny(String key) {
            return new Refill(0, 0, key);
        }
    }

    /**
     * @param missing сколько единиц снаряжения кита не хватает (магазины, гранаты, расходники)
     * @param total сколько единиц пополняемого снаряжения в ките всего
     * @param cost цена полного пополнения роли ({@link #roleCost})
     * @param available боеприпасов в источнике
     */
    public static Refill refill(int missing, int total, int cost, int available, boolean creative) {
        if (missing <= 0 || total <= 0) return Refill.deny("pwpwarfare.msg.ammo.full");
        int need = Math.max(1, (int) Math.ceil(cost * (double) Math.min(missing, total) / total));
        if (creative) return new Refill(0, 1, null);
        if (available <= 0) return Refill.deny("pwpwarfare.msg.resupply.no_ammo_points");
        if (available >= need) return new Refill(need, 1, null);
        return new Refill(available, available / (double) need, null);
    }

    /** Очки боеприпасов в мешке стрелка (Squad: 100 AP; пустой — исчезает). */
    public static final int BAG_POINTS = 100;

    /** Строительство за 1 очко стройки восстанавливает столько здоровья техники (ремонтная станция). */
    public static final int REPAIR_HP_PER_POINT = 10;

    /**
     * Стоимость снаряжения, что сейчас на игроке, в очках боеприпасов: полная цена роли × доля имеющегося. Нужна для
     * смены роли (Squad: платишь разницу с новой ролью).
     */
    public static int kitValue(int roleCost, int missing, int total) {
        if (total <= 0) return 0;
        int have = Math.max(0, Math.min(total, total - missing));
        return (int) Math.round(roleCost * (double) have / total);
    }

    /** Итог смены роли: списать из ФОБа / вернуть в ФОБ; {@code denyKey != null} — отказ (lang). */
    public record RoleChange(int spend, int refund, String denyKey) {}

    /**
     * Смена роли у ящика боеприпасов / ФОБа / техники (как в Squad): новая роль выдаётся полной, платишь
     * {@code newCost - currentValue}; если новая роль дешевле — разница возвращается в источник.
     */
    public static RoleChange roleChange(int newCost, int currentValue, int available, boolean creative) {
        int diff = newCost - Math.max(0, currentValue);
        if (creative) return new RoleChange(0, 0, null);
        if (diff <= 0) return new RoleChange(0, -diff, null);
        if (available < diff) return new RoleChange(0, 0, "pwpwarfare.msg.role.no_ammo_points");
        return new RoleChange(diff, 0, null);
    }

    /** Очки стройки за ремонт {@code hp} здоровья техники (минимум 1, если чинить есть что). */
    public static int repairCost(float hp) {
        if (hp <= 0) return 0;
        return Math.max(1, (int) Math.ceil(hp / REPAIR_HP_PER_POINT));
    }

    /** Сколько здоровья починить на {@code points} очков стройки. */
    public static float repairFor(int points) {
        return Math.max(0, points) * (float) REPAIR_HP_PER_POINT;
    }

    /** Сколько единиц выдать из {@code deficit} при доле {@code fraction} (частичное пополнение, минимум 1). */
    public static int give(int deficit, double fraction) {
        if (deficit <= 0 || fraction <= 0) return 0;
        if (fraction >= 1) return deficit;
        return Math.max(1, (int) Math.floor(deficit * fraction));
    }

    /**
     * Спавн на ФОБе стоит патронов (пул «Патроны»), как в Squad: раньше списывалась «Стройка», а окно деплоя её же и
     * проверяло — при нуле патронов «всё ок», потом «нет материалов». null — можно, иначе ключ lang отказа.
     */
    public static String spawnDeny(boolean costs, int ammo, int cost) {
        if (!costs || cost <= 0) return null;
        return ammo >= cost ? null : "pwpwarfare.msg.spawn.fob_no_ammo";
    }
}
