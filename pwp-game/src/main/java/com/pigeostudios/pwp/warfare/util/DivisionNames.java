package com.pigeostudios.pwp.warfare.util;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Название дивизии игроку: перевод по ключу {@code pwpwarfare.division.<фракция>.<id>}, а у дивизии без перевода
 * (создана в админ-панели) — имя из контента как есть.
 */
public final class DivisionNames {
    private DivisionNames() {}

    public static MutableComponent of(String faction, String id, String fallback) {
        if (faction == null || faction.isEmpty() || id == null || id.isEmpty()) {
            return Component.literal(fallback == null ? "" : fallback);
        }
        return Component.translatableWithFallback(
                "pwpwarfare.division." + faction.toLowerCase(java.util.Locale.ROOT) + "." + id, fallback);
    }
}
