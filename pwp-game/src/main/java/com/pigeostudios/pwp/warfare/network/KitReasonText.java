package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.match.KitLimits;
import java.util.Arrays;
import net.minecraft.network.chat.Component;

/**
 * Текст причины недоступности роли из строки {@code key|a|b} ({@link KitLimits.Reason#encoded}) —
 * на языке игрока (lang-ключи {@code pwpwarfare.kit.reason.*}). Старый/свободный текст показывается
 * как есть. Работает на обеих сторонах: сервер шлёт translatable, клиент переводит сам.
 */
public final class KitReasonText {
    /** Кита нет у команды игрока. */
    public static final String NOT_FOUND = KitLimits.Reason.KEY_PREFIX + "not_found";

    private KitReasonText() {}

    public static Component of(String reason) {
        String[] parts = KitLimits.Reason.decode(reason);
        if (parts == null) return Component.literal(reason == null ? "" : reason);
        Object[] args = Arrays.copyOfRange(parts, 1, parts.length);
        return Component.translatable(parts[0], args);
    }

    /** Префикс ключей подсказки «что сделать» к причине: {@code pwpwarfare.kit.hint.<code>}. */
    public static final String HINT_PREFIX = "pwpwarfare.kit.hint.";

    /**
     * Причина и что с ней делать (этап 5 беты: «нужно 2 в отряде — позовите друга или вступите в отряд побольше»).
     * Ключ подсказки есть для каждой причины {@link KitLimits.Reason}; чужой текст — без подсказки.
     */
    public static Component withHint(String reason) {
        String[] parts = KitLimits.Reason.decode(reason);
        Component base = of(reason);
        if (parts == null) return base;
        String code = parts[0].substring(KitLimits.Reason.KEY_PREFIX.length());
        return base.copy().append(" — ").append(Component.translatable(HINT_PREFIX + code));
    }
}
