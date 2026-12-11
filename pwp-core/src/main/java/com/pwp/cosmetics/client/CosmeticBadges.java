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
 * Рендер титула и нашивки игрока (этап 8 беты) — один для табло, лобби (профиль, «Лидеры»), Арсенала и экрана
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

    /**
     * Текст титула: перевод {@code pwp_cosmetics.title_text.<id>}, иначе имя из каталога (строка или имена на языках
     * JSON-ом — предмет, созданный без кода), иначе id.
     */
    public static Component title(String titleId, String fallback) {
        if (titleId == null || titleId.isEmpty()) return Component.empty();
        String fb = catalogName(fallback, "");
        if (fb.isEmpty()) fb = titleId;
        return Component.translatableWithFallback(CosmeticRules.titleKey(titleId), fb);
    }

    /**
     * Имя предмета каталога на языке клиента: {@code names} — JSON имён ({@code CatalogNames}), иначе {@code name}
     * (тоже может оказаться JSON-ом — так его несёт вид игрока {@code titleName}).
     */
    public static String catalogName(String names, String name) {
        String lang = net.minecraft.client.Minecraft.getInstance().options.languageCode;
        for (String s : new String[] {names, name}) {
            if (s == null || s.isBlank()) continue;
            if (!s.trim().startsWith("{")) return s;
            String picked = com.pwp.api.cosmetics.CatalogNames.pick(
                    com.pwp.api.cosmetics.CatalogNames.parse(s), com.pwp.api.cosmetics.CatalogNames.NAME, lang);
            if (!picked.isEmpty()) return picked;
        }
        return "";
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

    /**
     * То же по JSON строки игрока ({@code rank}, {@code title}, {@code titleName}, {@code patch}): ранг роли (фича 9
     * AAS) — первым, затем нашивка и титул.
     */
    public static int draw(GuiGraphics g, Font font, int x, int y, JsonObject player, int maxW, int color) {
        if (player == null) return 0;
        int used = 0;
        int rank = rankOf(player);
        int size = font.lineHeight;
        if (rank > 0 && maxW >= size) {
            rank(g, rank, x, y - 1, size);
            used = size;
        }
        int start = used == 0 ? 0 : used + GAP;
        int rest = draw(
                g,
                font,
                x + start,
                y,
                str(player, "title"),
                str(player, "titleName"),
                str(player, "patch"),
                maxW - start,
                color);
        return rest == 0 ? used : start + rest;
    }

    /** Ширина значков строки игрока: ранг роли, нашивка, титул. */
    public static int width(Font font, JsonObject player) {
        if (player == null) return 0;
        int rest = width(font, str(player, "title"), str(player, "titleName"), str(player, "patch"));
        int rank = rankOf(player) > 0 ? font.lineHeight : 0;
        return rank == 0 ? rest : rank + (rest == 0 ? 0 : GAP + rest);
    }

    /** Уровень ранга роли из строки игрока (0 — значка нет). */
    public static int rankOf(JsonObject player) {
        if (player == null || !player.has("rank") || !player.get("rank").isJsonPrimitive()) return 0;
        int r = player.get("rank").getAsInt();
        return r >= com.pwp.api.progress.RoleRank.BADGE_FROM && r <= com.pwp.api.progress.RoleRank.MAX_LEVEL ? r : 0;
    }

    public static ResourceLocation rankTexture(int level) {
        return new ResourceLocation("pwp_cosmetics", "textures/rank/rank_" + level + ".png");
    }

    /** Значок ранга роли квадратом {@code size} (текстура 48 px — со сглаживанием, без «лесенки»). */
    public static void rank(GuiGraphics g, int level, int x, int y, int size) {
        if (level < 1 || level > com.pwp.api.progress.RoleRank.MAX_LEVEL || size <= 0) return;
        ResourceLocation tex = rankTexture(level);
        net.minecraft.client.Minecraft.getInstance()
                .getTextureManager()
                .getTexture(tex)
                .setFilter(true, false);
        UIDraw.image(g, tex, Rect.of(x, y, size, size), 0xFFFFFFFF);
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
