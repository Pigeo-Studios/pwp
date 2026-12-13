package com.pwp.coreclient.ui;

import com.pwp.api.social.Avatar;
import com.pwp.coreclient.chat.AvatarIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Одна строка игрока во всех списках «Сообщества» ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §3.2):
 * {@code ● [ТЕГ] Ник  роль                где}. Статус — формой точки ({@link UIStatus}), не только цветом.
 *
 * <p>Ник не режется ради украшений: не влезает — сначала уходит «где», потом роль, потом тег; сам ник режется только
 * если он один шире строки.
 */
@OnlyIn(Dist.CLIENT)
public final class UIPlayerRow {
    private UIPlayerRow() {}

    /** Высота строки по умолчанию (одна строка шрифта + воздух). */
    public static final int HEIGHT = 14;

    /**
     * Что рисовать.
     *
     * @param status точка статуса
     * @param tag тег клана без рамки (null — нет)
     * @param tagRgb цвет тега (RGB)
     * @param nick ник
     * @param role роль рядом с ником акцентом (null — нет)
     * @param where где он, справа (null — нет)
     * @param whereHot «где» акцентом (в бою)
     * @param avatar аватарка перед тегом ({@code Avatar}, одно правило с чатом и табло; null — нет)
     */
    public record Data(
            UIStatus.Kind status,
            String tag,
            int tagRgb,
            String nick,
            Component role,
            Component where,
            boolean whereHot,
            Avatar avatar) {
        /** Без аватарки (как до волны 3). */
        public Data(
                UIStatus.Kind status,
                String tag,
                int tagRgb,
                String nick,
                Component role,
                Component where,
                boolean whereHot) {
            this(status, tag, tagRgb, nick, role, where, whereHot, null);
        }
    }

    /** Строка в {@code r}: выбранная — светлая подложка с акцентной рамкой, наведение — лёгкая подсветка. */
    public static void draw(GuiGraphics g, Font font, Rect r, Data d, boolean selected, boolean hover) {
        if (selected) UIDraw.box(g, r.x(), r.y(), r.w(), r.h(), 2, Colors.SURFACE_LIGHT, Colors.ACCENT_DIM);
        else if (hover) UIDraw.box(g, r.x(), r.y(), r.w(), r.h(), 2, Colors.SURFACE_DIM, 0);
        int cy = r.y() + (r.h() - font.lineHeight) / 2 + 1;
        int x = r.x() + 4;
        UIStatus.dot(g, d.status(), x, r.y() + (r.h() - UIStatus.DOT) / 2);
        x += UIStatus.DOT + 4;
        if (d.avatar() != null) x += AvatarIcon.draw(g, font, d.avatar(), x, cy, PWPTheme.Text.MUTED);
        int room = r.right() - 4 - x;

        String tag = d.tag() == null || d.tag().isEmpty() ? null : "[" + d.tag() + "]";
        int nickW = font.width(d.nick());
        int tagW = tag == null ? 0 : font.width(tag) + 4;
        int roleW = d.role() == null ? 0 : font.width(d.role()) + 6;
        int whereW = d.where() == null ? 0 : font.width(d.where());

        boolean showTag = tagW > 0 && tagW + nickW <= room;
        boolean showRole = roleW > 0 && (showTag ? tagW : 0) + nickW + roleW <= room;
        int used = (showTag ? tagW : 0) + nickW + (showRole ? roleW : 0);
        boolean showWhere = whereW > 0 && used + whereW + 8 <= room;

        if (showTag) {
            g.drawString(font, tag, x, cy, d.tagRgb() | 0xFF000000, true);
            x += tagW;
        }
        int nickColor = d.status() == UIStatus.Kind.OFFLINE ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
        Component nick = Component.literal(d.nick());
        if (nickW > room) nick = UIDraw.ellipsize(font, nick, Math.max(1, room));
        g.drawString(font, nick, x, cy, nickColor, false);
        x += Math.min(nickW, room);
        if (showRole) g.drawString(font, d.role(), x + 6, cy, PWPTheme.Text.ACCENT, false);
        if (showWhere) {
            int col = d.whereHot() ? Colors.ACCENT_SOFT : PWPTheme.Text.CAPTION;
            g.drawString(font, d.where(), r.right() - 4 - whereW, cy, col, false);
        }
    }

    /** Заголовок группы списка: подпись, число и тонкая черта до края. */
    public static void group(GuiGraphics g, Font font, int x, int y, int w, Component title, int count) {
        Component s = count >= 0 ? title.copy().append("  " + count) : title;
        g.drawString(font, s, x, y, PWPTheme.Text.MUTED, false);
        int lx = x + font.width(s) + 6;
        if (lx < x + w) UIDraw.hline(g, lx, x + w, y + font.lineHeight / 2, Colors.BORDER);
    }
}
