package com.pwp.coreclient.gui.devtest.mock;

import com.pwp.api.social.ClanEmblem;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Отрисовка для макетов «Сообщества»: тег по {@link TagStyle}, условный герб, точка статуса, строка игрока. Будущие
 * {@code CosmeticBadges.drawTag/drawEmblem} и {@code UIPlayerRow} — по итогам выбора варианта.
 */
final class CommunityMockDraw {
    private CommunityMockDraw() {}

    /** Ширина тега в рамке. */
    static int tagWidth(Font font, CommunityMockData.Clan c) {
        return c == null ? 0 : font.width(c.style().framed(c.tag()));
    }

    /**
     * Тег буква за буквой цветом {@link TagStyle#rgbAt}. {@code still} — застывший кадр (списки, ванильный чат).
     *
     * @return ширина нарисованного
     */
    static int tag(GuiGraphics g, Font font, CommunityMockData.Clan c, int x, int y, int scale, boolean still) {
        if (c == null) return 0;
        String s = c.style().framed(c.tag());
        long now = System.currentTimeMillis();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        int cx = 0;
        int len = s.codePointCount(0, s.length());
        int i = 0;
        for (int off = 0; off < s.length(); ) {
            int cp = s.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            int rgb = c.style().rgbAt(i, len, now, still) | 0xFF000000;
            g.drawString(font, ch, cx, 0, rgb, true);
            cx += font.width(ch);
            off += Character.charCount(cp);
            i++;
        }
        g.pose().popPose();
        return cx * scale;
    }

    /** Условный герб: фон, рамка цветом символа, значок кита вместо символа (настоящие силуэты — генератор). */
    static void emblem(GuiGraphics g, ClanEmblem e, int x, int y, int size) {
        int radius = "round".equals(e.shape()) ? size / 2 : "diamond".equals(e.shape()) ? size / 3 : 2;
        int fg = e.fgRgb() | 0xFF000000;
        UIDraw.box(g, x, y, size, size, radius, e.bgRgb() | 0xFF000000, fg);
        int is = Math.max(8, size - 4 - (size >= 16 ? 4 : 0));
        UIDraw.icon(g, symbolIcon(e.symbol()), x + (size - is) / 2, y + (size - is) / 2, is, fg);
    }

    private static UIIcon symbolIcon(String symbol) {
        return switch (symbol) {
            case "lightning" -> UIIcon.STORM;
            case "oak" -> UIIcon.SUPPORT;
            case "star" -> UIIcon.STAR;
            case "skull" -> UIIcon.DIRECT_COMBAT;
            case "tank" -> UIIcon.VEHICLE;
            default -> UIIcon.SHIELD;
        };
    }

    /** Точка статуса: в лобби — залитый кружок «успех», в бою — акцент с точкой, не в сети — пустой серый. */
    static void dot(GuiGraphics g, Presence p, int x, int y) {
        com.pwp.coreclient.ui.UIStatus.dot(
                g,
                switch (p) {
                    case LOBBY -> com.pwp.coreclient.ui.UIStatus.Kind.ONLINE;
                    case MATCH -> com.pwp.coreclient.ui.UIStatus.Kind.BUSY;
                    default -> com.pwp.coreclient.ui.UIStatus.Kind.OFFLINE;
                },
                x,
                y);
    }

    static String roleName(Role r) {
        if (r == null) return "";
        return switch (r) {
            case LEADER -> "глава";
            case DEPUTY -> "зам.";
            case OFFICER -> "офицер";
            default -> "";
        };
    }

    /**
     * Строка игрока: {@code ● [герб] ТЕГ Ник  роль        где}. Ник не режется ради тега: не влезает — сначала уходит
     * «где», потом тег с гербом.
     */
    static void row(GuiGraphics g, Font font, Rect r, CommunityMockData.Person p, boolean selected, boolean hover) {
        if (selected) UIDraw.box(g, r.x(), r.y(), r.w(), r.h(), 2, Colors.SURFACE_LIGHT, Colors.ACCENT_DIM);
        else if (hover) UIDraw.box(g, r.x(), r.y(), r.w(), r.h(), 2, Colors.SURFACE_DIM, 0);
        int cy = r.y() + (r.h() - font.lineHeight) / 2 + 1;
        int x = r.x() + 4;
        dot(g, p.presence(), x, r.y() + (r.h() - 6) / 2);
        x += 10;
        int nickW = font.width(p.nick());
        String role = roleName(p.role());
        int roleW = role.isEmpty() ? 0 : font.width(role) + 6;
        int whereW = font.width(p.where());
        int tagW = p.clan() == null ? 0 : 11 + tagWidth(font, p.clan()) + 4;
        int room = r.right() - 4 - x;
        boolean showTag = tagW > 0 && tagW + nickW <= room;
        boolean showRole = roleW > 0 && (showTag ? tagW : 0) + nickW + roleW <= room;
        int used = (showTag ? tagW : 0) + nickW + (showRole ? roleW : 0);
        boolean showWhere = used + whereW + 8 <= room;
        if (showTag) {
            emblem(g, p.clan().emblem(), x, r.y() + (r.h() - 9) / 2, 9);
            x += 11;
            x += tag(g, font, p.clan(), x, cy, 1, true) + 4;
        }
        int nickColor = p.presence() == Presence.OFFLINE ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
        g.drawString(font, p.nick(), x, cy, nickColor, false);
        x += nickW;
        if (showRole) g.drawString(font, role, x + 6, cy, PWPTheme.Text.ACCENT, false);
        if (showWhere) {
            int col = p.presence() == Presence.MATCH ? Colors.ACCENT_SOFT : PWPTheme.Text.CAPTION;
            g.drawString(font, p.where(), r.right() - 4 - whereW, cy, col, false);
        }
    }

    /** Заголовок группы: подпись + число + тонкая черта. */
    static void group(GuiGraphics g, Font font, int x, int y, int w, String title, int count) {
        String s = count >= 0 ? title + "  " + count : title;
        g.drawString(font, s, x, y, PWPTheme.Text.MUTED, false);
        int lx = x + font.width(s) + 6;
        if (lx < x + w) UIDraw.hline(g, lx, x + w, y + font.lineHeight / 2, Colors.BORDER);
    }

    /** Подпись мелким серым с переносом; возвращает высоту. */
    static int caption(GuiGraphics g, Font font, String text, int x, int y, int w, int color, int maxLines) {
        var lines = UIDraw.wrap(font, Component.literal(text), w, maxLines);
        int yy = y;
        for (var l : lines) {
            g.drawString(font, l, x, yy, color, false);
            yy += font.lineHeight + 2;
        }
        return yy - y;
    }

    /** Полоса прогресса. */
    static void bar(GuiGraphics g, Rect r, float t, int color) {
        UIDraw.box(g, r.x(), r.y(), r.w(), r.h(), 1, 0x66000000, Colors.BORDER);
        int fw = Math.round((r.w() - 2) * Math.max(0, Math.min(1, t)));
        if (fw > 0) UIDraw.box(g, r.x() + 1, r.y() + 1, fw, r.h() - 2, 1, color, 0);
    }
}
