package com.pwp.cosmetics.client;

import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Рендер титула и нашивки игрока (этап 8 беты) — один для табло Tab, лобби (профиль, «Лидеры»), Арсенала и экрана
 * итогов. Данные — поля {@code title} (skinId), {@code titleName} (запасной текст из каталога), {@code patch}
 * (id значка) из ответа сервера, уже прошедшего видимость по командам. Нашивка — PNG
 * {@code pwp_cosmetics:textures/patch/<id>.png} высотой со строку, титул — после неё приглушённым цветом.
 *
 * <p>Встраивание в строку игрока: {@code x += CosmeticBadges.draw(g, font, x, y, playerJson, maxW, color);}
 */
@OnlyIn(Dist.CLIENT)
public final class CosmeticBadges {
    private static final int GAP = 3;

    private CosmeticBadges() {}

    /** Текст титула: перевод {@code pwp_cosmetics.title_text.<id>}, иначе имя из каталога, иначе id. */
    public static Component title(String titleId, String fallback) {
        if (titleId == null || titleId.isEmpty()) return Component.empty();
        String fb = fallback == null || fallback.isEmpty() ? titleId : fallback;
        return Component.translatableWithFallback(CosmeticRules.titleKey(titleId), fb);
    }

    public static ResourceLocation patchTexture(String icon) {
        return new ResourceLocation("pwp_cosmetics", "textures/patch/" + icon + ".png");
    }

    /** Нашивка квадратом {@code size}; неизвестный значок (не из {@link CosmeticRules#PATCH_ICONS}) — ничего. */
    public static void patch(GuiGraphics g, String icon, int x, int y, int size) {
        if (icon == null || !CosmeticRules.PATCH_ICONS.contains(icon) || size <= 0) return;
        UIDraw.image(g, patchTexture(icon), Rect.of(x, y, size, size), 0xFFFFFFFF);
    }

    /**
     * Нашивка + титул в строку с левого края {@code x} (верх строки {@code y}), не шире {@code maxW}; ширина
     * нарисованного (0 — нечего рисовать). Титул обрезается «…», если места мало.
     */
    public static int draw(
            GuiGraphics g,
            Font font,
            int x,
            int y,
            String titleId,
            String titleName,
            String patch,
            int maxW,
            int color) {
        int used = 0;
        int size = font.lineHeight;
        boolean hasPatch = patch != null && CosmeticRules.PATCH_ICONS.contains(patch);
        if (hasPatch && maxW >= size) {
            patch(g, patch, x, y - 1, size);
            used = size;
        }
        if (titleId != null && !titleId.isEmpty()) {
            int start = used == 0 ? 0 : used + GAP;
            int room = maxW - start;
            if (room > font.width("…") + 2) {
                Component t = UIDraw.ellipsize(font, title(titleId, titleName), room);
                UIDraw.text(g, font, t, x + start, y, color, false);
                used = start + font.width(t);
            }
        }
        return used;
    }

    /** То же по JSON строки игрока ({@code title}, {@code titleName}, {@code patch}). */
    public static int draw(GuiGraphics g, Font font, int x, int y, JsonObject player, int maxW, int color) {
        if (player == null) return 0;
        return draw(g, font, x, y, str(player, "title"), str(player, "titleName"), str(player, "patch"), maxW, color);
    }

    /** Ширина, которую займут нашивка и титул (для раскладки колонок). */
    public static int width(Font font, String titleId, String titleName, String patch) {
        int w = patch != null && CosmeticRules.PATCH_ICONS.contains(patch) ? font.lineHeight : 0;
        if (titleId != null && !titleId.isEmpty()) w += (w == 0 ? 0 : GAP) + font.width(title(titleId, titleName));
        return w;
    }

    /** Цвет титула по умолчанию — приглушённый, чтобы ник оставался главным. */
    public static int defaultColor() {
        return PWPTheme.Text.MUTED;
    }

    public static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
