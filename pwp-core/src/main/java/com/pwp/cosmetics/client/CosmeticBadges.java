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

    /** Атлас гербов: ряд 0 — заливка формы, ряд 1 — обводка, ряды 2–5 — символы ({@code tools/generate_clan_emblems.py}). */
    private static final ResourceLocation EMBLEMS =
            new ResourceLocation("pwp_core_client", "textures/gui/ui/clan_emblems.png");

    private static final int EMBLEM_CELL = 32;
    private static final int EMBLEM_ATLAS = 256;

    /**
     * Тег клана в рамке вида буква за буквой ({@link com.pwp.api.social.TagStyle#rgbAt}). Одна отрисовка тега на
     * экранах PWP: {@code still} — застывший кадр (длинные списки), иначе эффект идёт во времени. Ванильный чат и Tab —
     * застывший компонент сервера ({@code ClanService.tagComponent}).
     *
     * @param scale целый масштаб (1 — строка, 2 — баннер)
     * @return ширина нарисованного в экранных пикселях
     */
    public static int drawTag(
            GuiGraphics g,
            net.minecraft.client.gui.Font font,
            com.pwp.api.social.TagStyle style,
            String tag,
            int x,
            int y,
            int scale,
            boolean still) {
        if (tag == null || tag.isEmpty()) return 0;
        String s = style.framed(tag);
        long now = net.minecraft.Util.getMillis();
        int len = s.codePointCount(0, s.length());
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        if (scale != 1) g.pose().scale(scale, scale, 1F);
        int cx = 0;
        int i = 0;
        for (int off = 0; off < s.length(); i++) {
            int cp = s.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            g.drawString(font, ch, cx, 0, style.rgbAt(i, len, now, still) | 0xFF000000, true);
            cx += font.width(ch);
            off += Character.charCount(cp);
        }
        g.pose().popPose();
        return cx * scale;
    }

    /** Ширина тега в рамке вида при масштабе 1. */
    public static int tagWidth(net.minecraft.client.gui.Font font, com.pwp.api.social.TagStyle style, String tag) {
        return tag == null || tag.isEmpty() ? 0 : font.width(style.framed(tag));
    }

    /**
     * Герб клана квадратом {@code size}: форма фоном, обводка и символ цветом герба. Символ — ~60 % формы (у креста
     * меньше: перекладины узкие).
     */
    public static void drawEmblem(GuiGraphics g, com.pwp.api.social.ClanEmblem e, int x, int y, int size, float alpha) {
        if (e == null || size <= 0) return;
        int shape = Math.max(0, com.pwp.api.social.ClanEmblem.SHAPES.indexOf(e.shape()));
        int symbol = Math.max(0, com.pwp.api.social.ClanEmblem.SYMBOLS.indexOf(e.symbol()));
        int a = Math.round(Math.max(0F, Math.min(1F, alpha)) * 255F) << 24;
        emblemCell(g, shape, 0, x, y, size, a | e.bgRgb());
        emblemCell(g, shape, 1, x, y, size, a | e.fgRgb());
        float k = "cross".equals(e.shape()) ? 0.46F : "pennant".equals(e.shape()) ? 0.52F : 0.6F;
        int ss = Math.max(4, Math.round(size * k));
        // у щита, флажка и шеврона низ уже — символ чуть выше центра
        int lift =
                switch (e.shape()) {
                    case "shield", "pennant", "chevron" -> Math.round(size * 0.06F);
                    default -> 0;
                };
        emblemCell(g, symbol % 8, 2 + symbol / 8, x + (size - ss) / 2, y + (size - ss) / 2 - lift, ss, a | e.fgRgb());
    }

    private static void emblemCell(GuiGraphics g, int col, int row, int x, int y, int size, int argb) {
        com.pwp.coreclient.ui.UIDraw.blitTinted(
                g,
                argb,
                () -> g.blit(
                        EMBLEMS,
                        x,
                        y,
                        size,
                        size,
                        (float) (col * EMBLEM_CELL),
                        (float) (row * EMBLEM_CELL),
                        EMBLEM_CELL,
                        EMBLEM_CELL,
                        EMBLEM_ATLAS,
                        EMBLEM_ATLAS));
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
     * То же по JSON строки игрока ({@code support}, {@code rank}, {@code title}, {@code titleName}, {@code patch}):
     * значок «Поддержка PWP» — первым, затем ранг роли (фича 9 AAS), нашивка и титул.
     */
    public static int draw(GuiGraphics g, Font font, int x, int y, JsonObject player, int maxW, int color) {
        if (player == null) return 0;
        int used = 0;
        int size = font.lineHeight;
        int support = supportOf(player);
        if (support > 0 && maxW >= size && support(g, support, x, y - 1, size)) used = size;
        int rank = rankOf(player);
        if (rank > 0 && maxW >= used + (used == 0 ? 0 : GAP) + size) {
            int rx = x + (used == 0 ? 0 : used + GAP);
            rank(g, rank, rx, y - 1, size);
            used = rx - x + size;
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

    /** Ширина значков строки игрока: поддержка, ранг роли, нашивка, титул. */
    public static int width(Font font, JsonObject player) {
        if (player == null) return 0;
        int w = width(font, str(player, "title"), str(player, "titleName"), str(player, "patch"));
        if (rankOf(player) > 0) w = font.lineHeight + (w == 0 ? 0 : GAP + w);
        int s = supportOf(player);
        if (s > 0 && supportTextureReady(s)) w = font.lineHeight + (w == 0 ? 0 : GAP + w);
        return w;
    }

    /** Ступень «Поддержки PWP» из строки игрока (0 — значка нет). */
    public static int supportOf(JsonObject player) {
        if (player == null || !player.has("support") || !player.get("support").isJsonPrimitive()) return 0;
        int t = player.get("support").getAsInt();
        return com.pwp.api.support.SupportRules.validTier(t) ? t : 0;
    }

    /** Значок ступени: {@code textures/support/badge_<N>.png} (генерация по листу, {@code docs/SUPPORT.md}). */
    public static ResourceLocation supportTexture(int tier) {
        return new ResourceLocation("pwp_cosmetics", "textures/support/badge_" + tier + ".png");
    }

    private static final java.util.Map<Integer, Boolean> SUPPORT_READY = new java.util.concurrent.ConcurrentHashMap<>();

    /** Картинка значка лежит в ассетах (пока владелец её не сгенерировал — значка нет, а не «шахматка»). */
    static boolean supportTextureReady(int tier) {
        return SUPPORT_READY.computeIfAbsent(tier, t -> net.minecraft.client.Minecraft.getInstance()
                .getResourceManager()
                .getResource(supportTexture(t))
                .isPresent());
    }

    /** Значок ступени квадратом {@code size}; нет картинки — false и ничего не рисуется. */
    public static boolean support(GuiGraphics g, int tier, int x, int y, int size) {
        if (!com.pwp.api.support.SupportRules.validTier(tier) || size <= 0 || !supportTextureReady(tier)) return false;
        ResourceLocation tex = supportTexture(tier);
        net.minecraft.client.Minecraft.getInstance()
                .getTextureManager()
                .getTexture(tex)
                .setFilter(true, false);
        UIDraw.image(g, tex, Rect.of(x, y, size, size), 0xFFFFFFFF);
        return true;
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
