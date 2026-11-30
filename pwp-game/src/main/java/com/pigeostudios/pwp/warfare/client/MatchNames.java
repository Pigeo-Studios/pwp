package com.pigeostudios.pwp.warfare.client;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Имена карты и режима для игрока на его языке (этап 5 беты): раньше подвал карты M и верх меню K показывали id
 * («takmachka · AAS», «TAKMACHKA»). Карта — ключ {@code gui.pwpwarfare.map.name.<id>} (нет ключа — id с заглавной),
 * режим — {@code pwp_core.mode.<id>} (те же подписи, что в голосовании лобби).
 */
@OnlyIn(Dist.CLIENT)
public final class MatchNames {
    private MatchNames() {}

    public static Component map(String id) {
        if (id == null || id.isBlank()) return Component.empty();
        String key = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        String fallback = Character.toUpperCase(id.charAt(0)) + id.substring(1);
        return Component.translatableWithFallback("gui.pwpwarfare.map.name." + key, fallback);
    }

    public static Component mode(String id) {
        if (id == null || id.isBlank()) return Component.empty();
        return Component.translatableWithFallback(
                "pwp_core.mode." + id.toLowerCase(Locale.ROOT), id.toUpperCase(Locale.ROOT));
    }

    /** «Карта · Режим». */
    public static Component mapAndMode(String map, String mode) {
        Component m = map(map);
        if (mode == null || mode.isBlank()) return m;
        return m.copy().append("  ·  ").append(mode(mode));
    }
}
