package ru.lavafrai.uncomplicatedfpv.entity.relay;

/**
 * Правило ретранслятора связи дронов (PWP), без Minecraft — для тестов.
 *
 * <p>Ретранслятор — мачта с антеннами у ФОБа. Оператор своей команды, стоящий у самой мачты (в
 * {@code operatorRadius} — «подключился к ней проводом»), держит связь по лучшему из двух путей: от себя, как обычно,
 * или от верхушки мачты — с дальностью {@code rangeFraction} от обычной (больше 1: мачта мощнее и выше, дома и холмы
 * глушат меньше). Вблизи мачты ({@code shieldRadius}) помехи вражеского РЭБ на пути через ретранслятор гасятся (доля
 * {@code suppression}), к краю дальности ретранслятора защита плавно сходит на нет. Отошёл от мачты — летаешь как
 * обычно; чужой команде ретранслятор не помогает.</p>
 */
public final class RelayRules {
    private RelayRules() {}

    /** Дальность связи через ретранслятор (блоки): обычная дальность дрона на долю ретранслятора. */
    public static double linkRange(double droneLinkRange, double rangeFraction) {
        return Math.max(0.0, droneLinkRange) * clamp(rangeFraction, 0.0, 4.0);
    }

    /** Оператор «подключён» к мачте: стоит не дальше {@code operatorRadius} от её основания. */
    public static boolean operatorConnected(double operatorDistance, double operatorRadius) {
        return operatorRadius > 0.0 && operatorDistance <= operatorRadius;
    }

    /** Дрон в зоне ретранслятора (сфера радиусом дальности связи через него)? */
    public static boolean inRange(double distance, double relayLinkRange) {
        return relayLinkRange > 0.0 && distance <= relayLinkRange;
    }

    /**
     * Доля защиты от РЭБ на расстоянии {@code distance} от мачты: 1 внутри {@code shieldRadius}, дальше плавный спад
     * до 0 на {@code relayLinkRange}.
     */
    public static double shield(double distance, double shieldRadius, double relayLinkRange) {
        if (shieldRadius <= 0.0) return 0.0;
        if (distance <= shieldRadius) return 1.0;
        if (relayLinkRange <= shieldRadius || distance >= relayLinkRange) return 0.0;
        double t = (distance - shieldRadius) / (relayLinkRange - shieldRadius);
        return 1.0 - t * t * (3.0 - 2.0 * t);
    }

    /** Потери от РЭБ (дБ) на пути через ретранслятор: обычные потери, погашенные на долю защиты. */
    public static double rebLossDb(double rebLossDb, double shield, double suppression) {
        return Math.max(0.0, rebLossDb) * (1.0 - clamp(shield, 0.0, 1.0) * clamp(suppression, 0.0, 1.0));
    }

    /** Связь через ретранслятор лучше прямой — заметно, а не на волосок (без мигания значка «RLY»). */
    public static boolean relayWins(double directQuality, double relayQuality) {
        return relayQuality > directQuality + 1.0e-3;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
