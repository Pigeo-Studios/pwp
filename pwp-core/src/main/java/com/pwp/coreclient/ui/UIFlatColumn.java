package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Плоская колонка» как у Squad (этап 0.2; колонки деплоя «SQUADS / ROLE SELECT / SPAWN SELECT»; свод
 * UI_DESIGN_SYSTEM разделы 5–6): заливка стекла меню, шапка 20 — подпись КАПСОМ и при нужде короткое значение справа
 * («2/9»), под ними жёлтая линия 2 px на всю ширину колонки; внутренний отступ 8. Без рамки, без значка, без уголков,
 * без градиента, текст на панели без тени.
 *
 * <p>Использование: {@code Rect body = UIFlatColumn.draw(g, font, area, caption, a);} — рисует фон и шапку, возвращает
 * область содержимого. Или виджетом в {@link UILayer}: {@code new UIFlatColumn(caption)}. Пустая колонка — одна серая
 * строка: {@link #emptyLine}.
 */
@OnlyIn(Dist.CLIENT)
public class UIFlatColumn extends UIWidget {
    protected Component caption;
    /** Правый край шапки: короткое значение (число, «2/9») или null. */
    protected Component aside;

    public UIFlatColumn(Component caption) {
        super(0, 0, 0, 0);
        this.caption = caption;
    }

    public UIFlatColumn caption(Component caption) {
        this.caption = caption;
        return this;
    }

    public UIFlatColumn aside(Component aside) {
        this.aside = aside;
        return this;
    }

    /** Область содержимого (под линией, с полями) — для раскладки детей. */
    public Rect body() {
        return bodyOf(bounds(), font());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        draw(g, font(), bounds(), caption, aside, opacity);
    }

    /** Высота шапки (подпись + поля + линия) — 20 по своду. */
    public static int headerHeight(Font font) {
        return Math.max(
                Styles.Column.HEADER_H,
                Styles.Column.HEADER_PAD_TOP + font.lineHeight + Styles.Column.HEADER_PAD + Styles.Column.LINE_H);
    }

    /** Область содержимого колонки {@code r}. */
    public static Rect bodyOf(Rect r, Font font) {
        int head = headerHeight(font);
        return Rect.of(
                r.x() + Styles.Column.PAD,
                r.y() + head + Styles.Column.PAD,
                Math.max(0, r.w() - 2 * Styles.Column.PAD),
                Math.max(0, r.h() - head - 2 * Styles.Column.PAD));
    }

    /** Нарисовать колонку и вернуть область содержимого. */
    public static Rect draw(GuiGraphics g, Font font, Rect r, Component caption, float a) {
        return draw(g, font, r, caption, null, a);
    }

    /** Колонка с коротким значением справа в шапке. */
    public static Rect draw(GuiGraphics g, Font font, Rect r, Component caption, Component aside, float a) {
        if (r.w() <= 0 || r.h() <= 0 || a <= 0F) return bodyOf(r, font);
        UIDraw.rect(g, r, UIDraw.fade(Styles.Column.BG, a));
        if (UIAudit.ON)
            UIAudit.box(g, com.pwp.coreclient.ui.layout.LayoutAudit.Kind.CONTAINER, r.x(), r.y(), r.w(), r.h());
        int head = headerHeight(font);
        int ty = r.y() + Styles.Column.HEADER_PAD_TOP;
        int tx = r.x() + Styles.Column.PAD;
        int asideW = aside == null ? 0 : font.width(aside);
        if (caption != null) {
            int room = r.w() - 2 * Styles.Column.PAD - (asideW > 0 ? asideW + Styles.Column.PAD : 0);
            // подпись колонки — смысловая: «…» на ней — нарушение проверки (свод, раздел 24)
            if (UIAudit.ON) UIAudit.meaning(true);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, UIType.caps(caption), room),
                    tx,
                    ty,
                    UIDraw.fade(Styles.Column.CAPTION, a),
                    false);
            if (UIAudit.ON) UIAudit.meaning(false);
        }
        if (asideW > 0) {
            UIDraw.text(
                    g,
                    font,
                    aside,
                    r.right() - Styles.Column.PAD - asideW,
                    ty,
                    UIDraw.fade(Styles.Row.SUBTEXT, a),
                    false);
        }
        UIDraw.accentBarH(
                g,
                r.x(),
                r.y() + head - Styles.Column.LINE_H,
                r.w(),
                Styles.Column.LINE_H,
                UIDraw.fade(Styles.Column.LINE, a));
        return bodyOf(r, font);
    }

    /** Пустая колонка: одна серая строка по левому краю содержимого (свод, раздел 6 и 21). */
    public static void emptyLine(GuiGraphics g, Font font, Rect body, Component text, float a) {
        if (body.w() <= 0 || body.h() < font.lineHeight) return;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, text, body.w()),
                body.x(),
                body.y(),
                UIDraw.fade(Styles.Row.SUBTEXT, a),
                false);
    }
}
