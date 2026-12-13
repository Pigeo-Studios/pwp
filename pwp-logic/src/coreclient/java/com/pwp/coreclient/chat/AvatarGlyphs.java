package com.pwp.coreclient.chat;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.social.Avatar;
import java.util.List;

/**
 * Аватарка в строке чата — символ шрифта {@code pwp_core_client:avatar} (bitmap-глифы из PNG нашивок и значков
 * ролей): ванильный чат рисует её сам, с прокруткой, историей и затуханием. Шрифт пишет
 * {@code tools/generate_avatar_font.py} по {@link CosmeticRules#PATCH_ICONS} и {@link #ROLE_ICONS}; сверка —
 * {@code AvatarGlyphsTest}. Новая нашивка или роль — в конец списка, затем генератор.
 */
public final class AvatarGlyphs {
    private AvatarGlyphs() {}

    public static final String FONT = "pwp_core_client:avatar";

    /** Значки ролей {@code pwpwarfare:textures/gui/kits/<id>.png} (= {@code RoleRank.roleKey} кита); порядок — навсегда. */
    public static final List<String> ROLE_ICONS = List.of(
            "rifleman",
            "assault",
            "officer",
            "medic",
            "grenadier",
            "lat",
            "hat",
            "lmg",
            "hmg",
            "marksman",
            "sniper",
            "sapper",
            "scout",
            "anti_air",
            "drone_operator",
            "mechanic",
            "mechanic_officer",
            "pilot",
            "pilot_officer");

    /** Нейтральный значок ({@code kits/none.png}). */
    public static final int NEUTRAL = 0xE000;

    public static final int PATCH_BASE = 0xE100;
    public static final int ROLE_BASE = 0xE200;

    /** Символ аватарки; неизвестная нашивка или роль — нейтральный. */
    public static int glyph(Avatar a) {
        if (a == null) return NEUTRAL;
        int i;
        switch (a.kind()) {
            case PATCH -> i = CosmeticRules.PATCH_ICONS.indexOf(a.id());
            case ROLE -> i = ROLE_ICONS.indexOf(a.id());
            default -> i = -1;
        }
        if (i < 0) return NEUTRAL;
        return (a.kind() == Avatar.Kind.PATCH ? PATCH_BASE : ROLE_BASE) + i;
    }

    /** Нашивка — своими цветами (белый), значок роли и нейтральный — красятся цветом стороны. */
    public static boolean tinted(Avatar a) {
        return a == null || a.kind() != Avatar.Kind.PATCH || glyph(a) == NEUTRAL;
    }
}
