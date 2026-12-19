package com.pwp.cosmetics.gui.mock;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.NameBadgeFit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.client.CosmeticBadges;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import com.pwp.cosmetics.gui.SkinInventoryScreen.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Общая отрисовка макетов «Мой вид»: строка титула (или плашка — вариант C), плитка нашивки, заголовок темы, пункт
 * колонки тем (B), строка табло «как видят другие» и панель выбранного. Цвета — только {@link PWPTheme}.
 */
@OnlyIn(Dist.CLIENT)
final class LooksMockUi {
    private LooksMockUi() {}

    /** Текст макета: ключ {@code pwp_cosmetics.mock.looks.*} с запасным текстом (ключи в lang — после выбора). */
    static MutableComponent t(String key, String fallback, Object... args) {
        return Component.translatableWithFallback("pwp_cosmetics.mock.looks." + key, fallback, args);
    }

    static Font font() {
        return PWPTheme.Fonts.display();
    }

    static int hoverBg() {
        return Colors.withAlpha(Colors.SURFACE_LIGHT, 0x80);
    }

    static int selectBg() {
        return Colors.withAlpha(Colors.ACCENT, 0x26);
    }

    static String fmt(long n) {
        return SkinInventoryScreen.fmt(n);
    }

    /** «412/600». */
    static Component count(LooksMockData d, Item it) {
        return Component.literal(fmt(Math.min(d.cur(it), it.howN())) + "/" + fmt(it.howN()));
    }

    /** Подсказка предмета: имя, «как получить», прогресс, «Надето». */
    static UITooltip.Content tip(LooksMockData d, Item it) {
        List<Component> lines = new ArrayList<>();
        lines.add(SkinInventoryScreen.how(it));
        if (d.track(it)) {
            lines.add(Component.translatable(
                    "pwp_cosmetics.how.progress", fmt(Math.min(d.cur(it), it.howN())), fmt(it.howN())));
        }
        if (d.equipped(it)) lines.add(Component.translatable("pwp_cosmetics.equipped"));
        return new UITooltip.Content(SkinInventoryScreen.name(it), lines);
    }

    /** Коротко у закрытого без полосы: «Ур. 10», «Подвиг», «Секрет», «Купить · 500». */
    static Component tag(Item it) {
        if (it.secret()) return Component.translatable("pwp_cosmetics.card.hidden");
        if (it.price() > 0) return Component.translatable("pwp_cosmetics.arsenal.buy_short", fmt(it.price()));
        return switch (it.how()) {
            case "level" -> Component.translatable("pwp_cosmetics.card.level", fmt(it.howN()));
            case "feat" -> Component.translatable("pwp_cosmetics.card.feat");
            case "quest" -> Component.translatable("pwp_cosmetics.card.quest");
            case "founder" -> Component.translatable("pwp_cosmetics.card.founder");
            default -> Component.translatable("pwp_cosmetics.card.special");
        };
    }

    /** Полоса прогресса: дорожка + заливка акцентом. */
    static void bar(GuiGraphics g, Rect r, double share) {
        UIDraw.rect(g, r, Styles.Loader.TRACK);
        int fill = (int) Math.round(r.w() * Math.max(0D, Math.min(1D, share)));
        if (fill > 0) UIDraw.rect(g, r.withWidth(fill), Colors.ACCENT);
    }

    /** Чип «Надето» с правым краем {@code right}; ширина. */
    static int equippedChip(GuiGraphics g, Font font, int right, int cy) {
        Component t = Component.translatable("pwp_cosmetics.equipped");
        int w = font.width(t) + 2 * Spacing.XS;
        int h = font.lineHeight + 1;
        Rect chip = Rect.of(right - w, cy - h / 2 - 1, w, h);
        UIDraw.rect(g, chip, Colors.withAlpha(Colors.SUCCESS, 0xCC));
        UIDraw.text(g, font, t, chip.x() + Spacing.XS, chip.y() + 1, PWPTheme.Text.HEADING, false);
        return w;
    }

    /** Кликабельная основа строк и плиток: наведение со звуком, клик — {@code onClick}. */
    abstract static class Clickable extends UIWidget {
        private final Runnable onClick;
        private boolean hoverSound;

        Clickable(Runnable onClick) {
            super(0, 0, 0, 0);
            this.onClick = onClick;
        }

        boolean hovered(int mx, int my) {
            boolean h = isMouseOver(mx, my);
            hoverSound = UISound.hoverEdge(hoverSound, h);
            return h;
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!enabled || button != 0 || !isMouseOver(mx, my)) return false;
            UISound.click();
            onClick.run();
            return true;
        }
    }

    /**
     * Титул строкой списка: замок/галочка, название цветом редкости (закрытое — приглушено), справа «Надето» или полоса
     * + «412/600», или коротко «как получить». {@code plate} — плашка сетки варианта C (полоса — низом плашки).
     */
    static final class TitleRow extends Clickable {
        private final LooksMockData d;
        private final Item it;
        private final boolean plate;

        TitleRow(LooksMockData d, Item it, boolean plate, Runnable onClick) {
            super(onClick);
            this.d = d;
            this.it = it;
            this.plate = plate;
            tooltip(tip(d, it));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Font font = font();
            Rect r = bounds();
            boolean hov = hovered(mx, my);
            boolean sel = it.id().equals(d.selected);
            boolean locked = !it.owned();
            boolean eq = d.equipped(it);
            int lh = font.lineHeight;
            if (plate) {
                UIDraw.rect(g, r, sel ? selectBg() : hov ? hoverBg() : Styles.Control.BG);
                UIDraw.outline(g, r, sel ? Colors.ACCENT : hov ? Styles.Control.BORDER_HOVER : Styles.Control.BORDER);
            } else {
                if (sel) UIDraw.rect(g, r, selectBg());
                else if (hov) UIDraw.rect(g, r, hoverBg());
                if (sel) UIDraw.accentBar(g, r.x(), r.y(), r.h(), Spacing.ACCENT_BAR, Colors.ACCENT);
            }
            int ty = r.y() + (r.h() - lh) / 2 + 1;
            if (plate) ty = r.y() + 4;
            int x = r.x() + Spacing.SM - (plate ? Spacing.XXS : 0);
            if (locked) SkinInventoryScreen.lock(g, x, ty, PWPTheme.Text.CAPTION);
            else if (eq) UIDraw.text(g, font, Component.literal("✔"), x, ty, Colors.SUCCESS, false);
            x += 7 + Spacing.XS;

            int right = r.right() - Spacing.SM + (plate ? Spacing.XXS : 0);
            if (eq) {
                right -= equippedChip(g, font, right, ty + lh / 2) + Spacing.SM;
            } else if (d.track(it)) {
                Component c = count(d, it);
                int cw = font.width(c);
                UIDraw.text(g, font, c, right - cw, ty, PWPTheme.Text.CAPTION, false);
                right -= cw + Spacing.XS;
                if (plate) {
                    bar(g, Rect.of(r.x() + Spacing.XS, r.bottom() - 4, r.w() - 2 * Spacing.XS, 2), d.share(it));
                } else if (r.w() >= 190) {
                    int bw = r.w() >= 260 ? 56 : 36;
                    bar(g, Rect.of(right - bw, ty + lh / 2 - 2, bw, 3), d.share(it));
                    right -= bw + Spacing.SM;
                }
            } else if (locked) {
                Component c = UIDraw.ellipsize(font, tag(it), Math.max(0, (right - x) / 2));
                int cw = font.width(c);
                UIDraw.text(g, font, c, right - cw, ty, PWPTheme.Text.CAPTION, false);
                right -= cw + Spacing.SM;
            }
            int room = Math.max(0, right - x);
            if (it.secret()) {
                // секретное: «???» и подсказка вместо имени
                Component q = Component.translatable("pwp_cosmetics.hidden.name");
                UIDraw.text(g, font, q, x, ty, PWPTheme.Text.MUTED, false);
                int qx = x + font.width(q) + Spacing.XS;
                Component hint = UIDraw.ellipsize(
                        font, Component.translatable("pwp_cosmetics.hint." + it.id()), Math.max(0, right - qx));
                UIDraw.text(g, font, hint, qx, ty, PWPTheme.Text.CAPTION, false);
                return;
            }
            int color = locked ? PWPTheme.Text.MUTED : SkinInventoryScreen.rarityText(it.rarity());
            UIDraw.text(g, font, UIDraw.ellipsize(font, SkinInventoryScreen.name(it), room), x, ty, color, !locked);
        }
    }

    /** Нашивка квадратной плиткой: значок по центру, закрытое приглушено с замком, полоса снизу, галочка надетого. */
    static final class PatchTile extends Clickable {
        private final LooksMockData d;
        private final Item it;

        PatchTile(LooksMockData d, Item it, Runnable onClick) {
            super(onClick);
            this.d = d;
            this.it = it;
            tooltip(tip(d, it));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Font font = font();
            Rect r = bounds();
            boolean hov = hovered(mx, my);
            boolean sel = it.id().equals(d.selected);
            boolean locked = !it.owned();
            int rc = SkinInventoryScreen.rarityColor(it.rarity());
            UIDraw.rect(g, r, Colors.withAlpha(rc, locked ? 0x14 : 0x30));
            if (hov && !sel) UIDraw.rect(g, r, hoverBg());
            UIDraw.outline(
                    g,
                    r,
                    sel
                            ? Colors.ACCENT
                            : hov ? Styles.Control.BORDER_HOVER : Colors.withAlpha(rc, locked ? 0x55 : 0xAA));
            if (sel) UIDraw.outline(g, r.inset(1), Colors.ACCENT);
            int side = Math.min(r.w(), r.h());
            boolean track = d.track(it);
            int cy = r.centerY() - (track ? 1 : 0);
            if (it.secret()) {
                Component q = Component.literal("?");
                UIDraw.textScaled(
                        g,
                        font,
                        q,
                        r.centerX() - font.width(q),
                        cy - font.lineHeight + 1,
                        2,
                        PWPTheme.Text.CAPTION,
                        true);
            } else if (com.pwp.api.cosmetics.CosmeticRules.PATCH_ICONS.contains(it.patch())) {
                int s = side >= 36 ? 32 : 16;
                if (locked) g.setColor(0.45F, 0.45F, 0.45F, 1F);
                try {
                    CosmeticBadges.patch(g, it.patch(), r.centerX() - s / 2, cy - s / 2, s);
                } finally {
                    if (locked) g.setColor(1F, 1F, 1F, 1F);
                }
            } else {
                int s = 16;
                UIDraw.icon(
                        g,
                        UIIcon.SHIELD,
                        r.centerX() - s / 2,
                        cy - s / 2,
                        s,
                        locked ? PWPTheme.Text.CAPTION : SkinInventoryScreen.rarityText(it.rarity()));
            }
            if (track) bar(g, Rect.of(r.x() + 2, r.bottom() - 4, r.w() - 4, 2), d.share(it));
            if (locked) SkinInventoryScreen.lock(g, r.x() + 2, r.y() + 2, PWPTheme.Text.CAPTION);
            if (d.equipped(it)) {
                Rect b = Rect.of(r.right() - 10, r.y() + 1, 9, 9);
                UIDraw.rect(g, b, Colors.SUCCESS);
                UIDraw.text(g, font, Component.literal("✔"), b.x() + 1, b.y() + 1, PWPTheme.Text.HEADING, false);
            }
        }
    }

    /** Заголовок темы в списке: «Медицина ……… 3 / 9» и тонкая линия. */
    static final class GroupHeader extends UIWidget {
        private final LooksMockData.Group group;

        GroupHeader(LooksMockData.Group group) {
            super(0, 0, 0, 0);
            this.group = group;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Font font = font();
            Rect r = bounds();
            int ty = r.y() + (r.h() - 2 - font.lineHeight) / 2 + 1;
            boolean full = group.owned() == group.total();
            Component c = Component.literal(group.owned() + " / " + group.total());
            int cw = font.width(c);
            UIDraw.text(g, font, c, r.right() - cw, ty, full ? PWPTheme.Text.ACCENT : PWPTheme.Text.CAPTION, false);
            int nx = r.x();
            String icon = LooksMockData.themeIcon(group.theme());
            if (!icon.isEmpty()) {
                CosmeticBadges.patch(g, icon, nx, r.y() + (r.h() - 2 - 16) / 2, 16);
                nx += 16 + Spacing.XS;
            }
            ty = r.y() + (r.h() - 2 - font.lineHeight) / 2 + 1;
            Component name =
                    UIDraw.ellipsize(font, LooksMockData.themeName(group.theme()), r.right() - cw - Spacing.SM - nx);
            UIDraw.text(g, font, name, nx, ty, PWPTheme.Text.HEADING, true);
            UIDraw.hline(g, r.x(), r.right(), r.bottom() - 2, Colors.BORDER);
        }
    }

    /** Пункт колонки тем (вариант B): название, «3/9», тонкая полоса полноты; выбранный — акцентная полоска слева. */
    static final class ThemeItem extends Clickable {
        private final Component label;
        private final String icon;
        private final int owned;
        private final int total;
        private final boolean secret;
        private final BooleanSupplier selected;

        ThemeItem(
                Component label,
                String icon,
                int owned,
                int total,
                boolean secret,
                BooleanSupplier selected,
                Runnable onClick) {
            super(onClick);
            this.label = label;
            this.icon = icon;
            this.owned = owned;
            this.total = total;
            this.secret = secret;
            this.selected = selected;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Font font = font();
            Rect r = bounds();
            boolean hov = hovered(mx, my);
            boolean sel = selected.getAsBoolean();
            if (sel) UIDraw.rect(g, r, selectBg());
            else if (hov) UIDraw.rect(g, r, hoverBg());
            if (sel) UIDraw.accentBar(g, r.x(), r.y(), r.h(), Spacing.ACCENT_BAR, Colors.ACCENT);
            int ty = r.y() + (r.h() - font.lineHeight) / 2;
            boolean full = total > 0 && owned == total;
            Component c = Component.literal(owned + "/" + total + (secret ? " ?" : ""));
            int cw = font.width(c);
            int right = r.right() - Spacing.XS;
            UIDraw.text(g, font, c, right - cw, ty, full ? PWPTheme.Text.ACCENT : PWPTheme.Text.CAPTION, false);
            int x = r.x() + Spacing.SM;
            int iconS = 16;
            if (!icon.isEmpty()) {
                if (!sel && !hov && owned == 0) g.setColor(0.6F, 0.6F, 0.6F, 1F);
                try {
                    CosmeticBadges.patch(g, icon, x, r.y() + (r.h() - 2 - iconS) / 2, iconS);
                } finally {
                    g.setColor(1F, 1F, 1F, 1F);
                }
            }
            int lx = x + iconS + Spacing.XS;
            Component l = UIDraw.ellipsize(font, label, Math.max(0, right - cw - Spacing.XS - lx));
            ty = r.y() + (r.h() - 2 - font.lineHeight) / 2 + 1;
            UIDraw.text(g, font, l, lx, ty, sel ? PWPTheme.Text.HEADING : PWPTheme.Text.BODY, sel);
            if (total > 0) {
                bar(g, Rect.of(lx, r.bottom() - 2, r.right() - Spacing.XS - lx, 1), owned / (double) total);
            }
        }
    }

    /** Подпись над строкой табло: «Сейчас на вас» или примерка. */
    static Component seenCaption(LooksMockData d, boolean shortText) {
        return switch (d.look().mode()) {
            case 1 -> shortText ? t("try_short", "Станет:") : t("try_on", "Так станет после «Надеть»");
            case 2 -> shortText ? t("try_short", "Станет:") : t("try_locked", "Так будет, когда получите");
            default -> shortText ? t("now_short", "На вас:") : t("now", "Сейчас на вас");
        };
    }

    static int seenCaptionColor(LooksMockData d) {
        return d.look().mode() == 0 ? PWPTheme.Text.CAPTION : PWPTheme.Text.ACCENT;
    }

    /**
     * Строка табло: ник, нашивка, титул — так, как увидят другие; выбранный не надетый предмет — «примеркой».
     * {@code box} — с подложкой поля (иначе — прямо на полосе, вариант C).
     */
    static void seen(GuiGraphics g, Font font, Rect row, LooksMockData d, boolean box) {
        if (row.w() <= 0) return;
        LooksMockData.Look l = d.look();
        if (box) {
            UIDraw.rect(g, row, Styles.Input.BG);
            UIDraw.outline(g, row, l.mode() == 0 ? Styles.Input.BORDER : Colors.withAlpha(Colors.ACCENT, 0xAA));
        }
        int pad = box ? Spacing.XS : 0;
        int x = row.x() + pad;
        int room = row.w() - 2 * pad;
        int ty = row.y() + (row.h() - font.lineHeight) / 2 + 1;
        Component nick = Component.literal(d.nick);
        int nickW = font.width(nick);
        int badgeW = CosmeticBadges.width(font, l.titleId(), l.titleName(), l.patch());
        // одна строка: ник целиком, значкам — остаток; не влезает — ник уступает до половины
        NameBadgeFit.Fit fit = NameBadgeFit.fit(room, nickW, badgeW, Math.min(badgeW, 4 * font.lineHeight), Spacing.XS);
        int nameMax = fit.secondLine() ? Math.min(nickW, room / 2) : fit.nameMax();
        Component shown = UIDraw.ellipsize(font, nick, nameMax);
        UIDraw.text(g, font, shown, x, ty, PWPTheme.Colors.TEXT_ACCENT, false);
        int bx = x + font.width(shown) + Spacing.XS;
        int badgeMax = row.x() + row.w() - pad - bx;
        if (badgeW > 0 && badgeMax > 0) {
            CosmeticBadges.draw(
                    g,
                    font,
                    bx,
                    ty,
                    l.titleId(),
                    l.titleName(),
                    l.patch(),
                    badgeMax,
                    l.mode() == 0 ? CosmeticBadges.defaultColor() : PWPTheme.Text.BODY);
        }
    }

    /**
     * Панель выбранного (без кнопок — их ставит экран): превью, название крупно, редкость словом и цветом + тема, «как
     * получить», прогресс «412 / 600» с полосой и «осталось N». Рисует в {@code in} до {@code bottom}.
     */
    static void panel(GuiGraphics g, Font font, Rect in, LooksMockData d, int bottom) {
        Item it = d.selection();
        Rect area = Rect.of(in.x(), in.y(), in.w(), Math.max(0, bottom - in.y()));
        if (it == null) {
            if (!d.items(d.slot).isEmpty()) {
                UIDraw.emptyState(
                        g, font, area, UIIcon.INFO, t("pick", "Выберите титул или нашивку в списке"), null, 1F);
            }
            return;
        }
        int lh = font.lineHeight;
        List<FormattedCharSequence> nameLines = UIDraw.wrap(font, SkinInventoryScreen.name(it), in.w(), 2);
        int rarityRgb = SkinInventoryScreen.rarityText(it.rarity()) & 0xFFFFFF;
        Component meta = LooksMockData.rarityWord(it)
                .copy()
                .withStyle(s -> s.withColor(rarityRgb))
                .append(Component.literal(" · ").withStyle(s -> s.withColor(PWPTheme.Text.CAPTION & 0xFFFFFF)))
                .append(LooksMockData.themeName(LooksMockData.themeOf(it))
                        .copy()
                        .withStyle(s -> s.withColor(PWPTheme.Text.MUTED & 0xFFFFFF)));
        List<FormattedCharSequence> howLines = UIDraw.wrap(font, SkinInventoryScreen.how(it), in.w(), 4);
        boolean track = d.track(it);
        int progH = track ? Spacing.SM + lh + Spacing.XXS + 3 + Spacing.XXS + lh : 0;
        int textH = UIDraw.linesHeight(font, nameLines.size())
                + Spacing.XXS
                + lh
                + Spacing.SM
                + UIDraw.linesHeight(font, howLines.size())
                + progH;
        int prev = Math.min(64, area.h() - textH - Spacing.SM);
        if (prev < 28) prev = 0;

        g.enableScissor(in.x(), in.y(), in.right(), bottom + 1);
        int y = in.y();
        if (prev > 0) {
            Rect box = Rect.of(in.x(), y, in.w(), prev);
            int rc = SkinInventoryScreen.rarityColor(it.rarity());
            UIDraw.gradientV(g, box, Colors.withAlpha(rc, 0x40), Colors.withAlpha(rc, 0x0C));
            UIDraw.outline(g, box, Colors.withAlpha(rc, 0x99));
            SkinInventoryScreen.drawPreview(g, font, it, box.inset(Spacing.XS), true, !it.owned(), 1F);
            if (!it.owned())
                SkinInventoryScreen.lock(g, box.x() + Spacing.XS, box.y() + Spacing.XS, PWPTheme.Text.CAPTION);
            y += prev + Spacing.SM;
        }
        UIDraw.lines(
                g,
                font,
                nameLines,
                Rect.of(in.x(), y, in.w(), UIDraw.linesHeight(font, nameLines.size())),
                false,
                PWPTheme.Text.HEADING,
                true);
        y += UIDraw.linesHeight(font, nameLines.size()) + Spacing.XXS;
        UIDraw.text(g, font, UIDraw.ellipsize(font, meta, in.w()), in.x(), y, PWPTheme.Text.BODY, false);
        y += lh + Spacing.SM;
        UIDraw.lines(
                g,
                font,
                howLines,
                Rect.of(in.x(), y, in.w(), UIDraw.linesHeight(font, howLines.size())),
                false,
                PWPTheme.Text.BODY,
                false);
        y += UIDraw.linesHeight(font, howLines.size());
        if (track) {
            y += Spacing.SM;
            Component c = Component.literal(fmt(Math.min(d.cur(it), it.howN())) + " / " + fmt(it.howN()));
            UIDraw.text(g, font, c, in.x(), y, PWPTheme.Text.ACCENT, true);
            y += lh + Spacing.XXS;
            bar(g, Rect.of(in.x(), y, in.w(), 3), d.share(it));
            y += 3 + Spacing.XXS;
            Component left = Component.translatable(
                    "pwp_cosmetics.how.left",
                    fmt(com.pwp.coreclient.cosmetics.CatalogQuery.left(d.cur(it), it.howN())));
            UIDraw.text(g, font, UIDraw.ellipsize(font, left, in.w()), in.x(), y, PWPTheme.Text.CAPTION, false);
        }
        g.disableScissor();
    }
}
