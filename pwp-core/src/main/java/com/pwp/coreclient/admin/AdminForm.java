package com.pwp.coreclient.admin;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Построитель формы вкладки админ-панели: ряды фиксированной высоты в прокрутке (заголовок секции,
 * «ключ — значение», строка текста, подпись + контрол [+ «Применить»], ряд кнопок). Колонки считает
 * {@link Flow}, размеры/цвета — {@link PWPTheme}. Тексты-значения — поставщики, читаются покадрово.
 */
@OnlyIn(Dist.CLIENT)
public final class AdminForm {
    /** Ряд: высота по ширине (у абзаца — по числу строк), раскладка. */
    private record Row(IntUnaryOperator heightFor, BiConsumer<UIScrollArea, Rect> place) {
        Row(int height, BiConsumer<UIScrollArea, Rect> place) {
            this(w -> height, place);
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final int rowH = Spacing.SETTING_ROW_H;

    /** Заголовок секции. */
    public AdminForm section(Component title) {
        rows.add(new Row(
                rowH,
                (area, r) -> area.place(
                        new Line((g, b) -> UIDraw.sectionTitle(g, font(), b, title, PWPTheme.Text.HEADING, 1F)), r)));
        return this;
    }

    /** «Ключ — значение» (значение живое). */
    public AdminForm value(Component key, Supplier<Component> value) {
        rows.add(new Row(
                rowH,
                (area, r) -> area.place(new Line((g, b) -> UIDraw.keyValue(g, font(), b, key, value.get(), 1F)), r)));
        return this;
    }

    /** Строка текста (длинная переносится на строки ряда), цвет — поставщик (ошибка/предупреждение). */
    public AdminForm text(Supplier<Component> text, IntSupplier color) {
        rows.add(new Row(
                w -> labelHeight(text.get(), w),
                (area, r) -> area.place(new Line((g, b) -> label(g, b, text.get(), color.getAsInt())), r)));
        return this;
    }

    /**
     * Абзац с переносом по ширине колонки (подсказки — без «…»). Текст читается при раскладке и покадрово: высота
     * ряда — по тексту на момент {@link #build}.
     */
    public AdminForm paragraph(Supplier<Component> text, IntSupplier color) {
        rows.add(new Row(
                w -> Math.max(rowH, paragraphLines(text.get(), w).size() * (font().lineHeight + 1) + Spacing.XS * 2),
                (area, r) -> area.place(
                        new Line((g, b) -> {
                            Font font = font();
                            int y = b.y() + Spacing.XS;
                            for (var line : paragraphLines(text.get(), b.w())) {
                                // текст вырос после раскладки — не залезать на ряды ниже
                                if (y + font.lineHeight > b.y() + b.h()) break;
                                g.drawString(font, line, b.x() + Spacing.XS, y, color.getAsInt(), false);
                                y += font.lineHeight + 1;
                            }
                        }),
                        r)));
        return this;
    }

    private static List<net.minecraft.util.FormattedCharSequence> paragraphLines(Component text, int width) {
        return font().split(text, Math.max(20, width - Spacing.SM));
    }

    /** Подпись слева, контрол справа. */
    public AdminForm control(Component label, UIWidget control) {
        return control(label, control, null);
    }

    /** Подпись слева, контрол и (необязательно) кнопка «Применить» справа. */
    public AdminForm control(Component label, UIWidget control, UIButton apply) {
        // длинная подпись переносится на строки, ряд растёт по тексту (раньше «Цена, Coins (0 — не продаётс…»)
        rows.add(new Row(w -> labelHeight(label, labelWidth(w, apply != null)), (area, r) -> {
            int ctrlW = ctrlWidth(r.w());
            int applyW = applyWidth(r.w());
            Rect[] p = apply == null
                    ? Flow.row(r, Spacing.SM, Flow.Justify.START, Flow.flex(1), ctrlW)
                    : Flow.row(r, Spacing.SM, Flow.Justify.START, Flow.flex(1), ctrlW, applyW);
            area.place(new Line((g, b) -> label(g, b, label, Styles.Setting.LABEL)), p[0]);
            area.place(control, p[1]);
            if (apply != null) area.place(apply, buttonBox(p[2]));
        }));
        return this;
    }

    private static int ctrlWidth(int w) {
        return Math.max(Spacing.SETTING_CONTROL_MIN_W, Math.min(Spacing.SETTING_CONTROL_MAX_W, w * 2 / 5));
    }

    private static int applyWidth(int w) {
        return Math.min(Spacing.BUTTON_WIDTH, w / 5);
    }

    /** Ширина колонки подписи в ряду «подпись — контрол [— применить]» шириной {@code w} (как {@code Flow.row}). */
    private static int labelWidth(int w, boolean apply) {
        int used = ctrlWidth(w) + Spacing.SM + (apply ? applyWidth(w) + Spacing.SM : 0);
        return Math.max(20, w - used);
    }

    /** Ряд кнопок равной ширины. */
    public AdminForm buttons(UIButton... buttons) {
        rows.add(new Row(rowH, (area, r) -> {
            int[] flex = new int[buttons.length];
            for (int i = 0; i < flex.length; i++) flex[i] = Flow.flex(1);
            Rect[] p = Flow.row(r, Spacing.SM, Flow.Justify.START, flex);
            for (int i = 0; i < buttons.length; i++) area.place(buttons[i], buttonBox(p[i]));
        }));
        return this;
    }

    /** Свой рисунок на всю ширину ряда высотой {@code height} (сводка состояния, плитки). */
    public AdminForm draw(int height, BiConsumer<GuiGraphics, Rect> draw) {
        rows.add(new Row(height, (area, r) -> area.place(new Line(draw), r)));
        return this;
    }

    /** Виджет на всю ширину ряда высотой {@code height} (главная кнопка вкладки). */
    public AdminForm widget(int height, UIWidget widget) {
        rows.add(new Row(height, (area, r) -> area.place(widget, r)));
        return this;
    }

    /** Узкий разделитель. */
    public AdminForm gap() {
        rows.add(new Row(Spacing.SM, (area, r) -> {}));
        return this;
    }

    /** Разложить ряды в прокрутку на области {@code bounds} (добавить результат через {@code host.add}). */
    public UIScrollArea build(Rect bounds) {
        UIScrollArea area = new UIScrollArea();
        area.setBounds(bounds);
        int gap = Spacing.XXS;
        // высота абзацев зависит от ширины, ширина — от того, нужна ли полоса прокрутки: считаем по узкой
        int narrow = area.contentWidth(Integer.MAX_VALUE / 4);
        int total = 0;
        for (Row row : rows) total += row.heightFor().applyAsInt(narrow) + gap;
        int w = area.contentWidth(total);
        int y = 0;
        for (Row row : rows) {
            int h = row.heightFor().applyAsInt(w);
            row.place().accept(area, Rect.of(0, y, w, h));
            y += h + gap;
        }
        return area;
    }

    private static Font font() {
        return Minecraft.getInstance().font;
    }

    /** Строки подписи в колонке шириной {@code w}: перенос по словам, не больше трёх. */
    private static List<String> labelLines(Component text, int w) {
        return com.pwp.coreclient.ui.layout.TextFit.wrap(
                text.getString(), Math.max(20, w - Spacing.SM), 3, font()::width);
    }

    private static int labelHeight(Component text, int w) {
        int lines = Math.max(1, labelLines(text, w).size());
        return Math.max(rowHeight(), lines * (font().lineHeight + 1) + Spacing.XS * 2);
    }

    private static int rowHeight() {
        return Spacing.SETTING_ROW_H;
    }

    /** Подпись в своей колонке: переносится по словам, лишнее сверх строк ряда — «…» (стиль текста не нужен). */
    private static void label(GuiGraphics g, Rect b, Component text, int color) {
        Font font = font();
        int lh = font.lineHeight + 1;
        int maxLines = Math.max(1, (b.h() - Spacing.XS) / lh);
        List<String> lines = com.pwp.coreclient.ui.layout.TextFit.wrap(
                text.getString(), Math.max(20, b.w() - Spacing.SM), maxLines, font::width);
        int y = b.y() + (b.h() - lines.size() * lh + 1) / 2 + 1;
        for (String line : lines) {
            g.drawString(font, line, b.x() + Spacing.XS, y, color, false);
            y += lh;
        }
    }

    /** Кнопка по высоте малой кнопки, по центру ряда. */
    private static Rect buttonBox(Rect r) {
        int h = Math.min(r.h(), Spacing.BUTTON_SMALL_HEIGHT);
        return Rect.of(r.x(), r.y() + (r.h() - h) / 2, r.w(), h);
    }

    /** Текстовый ряд без реакции на мышь: рисует в своих текущих bounds. */
    private static final class Line extends UIWidget {
        private final BiConsumer<GuiGraphics, Rect> draw;

        Line(BiConsumer<GuiGraphics, Rect> draw) {
            super(0, 0, 0, 0);
            this.draw = draw;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            draw.accept(g, bounds());
        }
    }
}
