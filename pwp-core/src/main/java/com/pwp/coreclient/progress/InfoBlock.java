package com.pwp.coreclient.progress;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Стеклянная панель «заголовок + строки» для итогов матча и карточки «Задания» (этапы 5–6 беты). Текст НЕ режется
 * троеточием: подпись строки переносится, высота блока считается по ширине ({@link #measure}); экран кладёт блоки в
 * {@code UIScrollArea}, и при любом GUI-масштабе всё читается целиком. Строки — поставщик (данные приходят с
 * сервера позже): экран сверяет {@link #measure} и перекладывает блоки, если высота изменилась.
 */
@OnlyIn(Dist.CLIENT)
public final class InfoBlock extends UIWidget {
    /** Высота полосы прогресса. */
    public static final int BAR_H = 4;

    /**
     * Строка: подпись слева (переносится), значение справа ({@code null} — без значения), полоса под строкой
     * ({@code bar} &lt; 0 — без полосы; {@code ghost} — «было», бледнее, под заливкой).
     */
    public record Row(Component label, Component value, int valueColor, float bar, float ghost, int barColor) {
        public static Row kv(Component label, Component value) {
            return new Row(label, value, PWPTheme.Text.BODY, -1F, -1F, 0);
        }

        public static Row accent(Component label, Component value) {
            return new Row(label, value, PWPTheme.Text.ACCENT, -1F, -1F, 0);
        }

        public static Row text(Component text) {
            return new Row(text, null, PWPTheme.Text.MUTED, -1F, -1F, 0);
        }

        public static Row bar(Component label, Component value, float bar, float ghost, int color) {
            return new Row(label, value, PWPTheme.Text.BODY, bar, ghost, color);
        }
    }

    private final Supplier<Component> title;
    private final Supplier<List<Row>> rows;

    /** Подпись «ещё N» под строками, которые не поместились по высоте; null — блок всегда во весь рост. */
    private java.util.function.IntFunction<Component> more;

    public InfoBlock(Supplier<Component> title, Supplier<List<Row>> rows) {
        super(0, 0, 0, 0);
        this.title = title;
        this.rows = rows;
    }

    /**
     * Сжатый вид: если блоку дали меньше {@link #measure}, рисуются только целые строки сверху, а последняя строка —
     * {@code more.apply(сколько скрыто)} (например, «Ещё 2 — нажмите»). Без этого строки обрезались бы по краю.
     */
    public InfoBlock more(java.util.function.IntFunction<Component> more) {
        this.more = more;
        return this;
    }

    /** Высота блока при ширине {@code w}. */
    public int measure(int w) {
        Font f = font();
        int inner = Math.max(1, w - 2 * Spacing.SM);
        int h = Spacing.SM + titleHeight(f, inner) + Spacing.XS;
        for (Row r : rows.get()) h += rowHeight(f, r, inner) + Spacing.XS;
        return h + Spacing.XS;
    }

    /** Высота сжатого вида: заголовок, первые {@code n} строк и строка «ещё N» ({@link #more}). */
    public int measureHead(int w, int n) {
        Font f = font();
        int inner = Math.max(1, w - 2 * Spacing.SM);
        int h = Spacing.SM + titleHeight(f, inner) + Spacing.XS;
        List<Row> all = rows.get();
        for (int i = 0; i < Math.min(n, all.size()); i++) h += rowHeight(f, all.get(i), inner) + Spacing.XS;
        if (more != null && n < all.size()) h += f.lineHeight + Spacing.XS;
        return h + Spacing.XS;
    }

    private int titleHeight(Font f, int inner) {
        int lines = UIDraw.wrap(f, title.get(), inner - Spacing.ACCENT_BAR - Spacing.XS, 0)
                .size();
        return UIDraw.linesHeight(f, Math.max(1, lines));
    }

    /**
     * Сколько места у значения: половина строки, а при короткой подписи — всё, что она не занимает
     * («Уровень 4 · 1,250 / 4,000 XP» — «XP» больше не уходит на вторую строку).
     */
    private static int valueCap(Font f, Row r, int inner) {
        int labelW = r.label() == null ? 0 : f.width(r.label());
        return Math.max(1, Math.max(inner / 2, inner - labelW - Spacing.SM));
    }

    private static int valueWidth(Font f, Row r, int inner) {
        return r.value() == null ? 0 : Math.min(f.width(r.value()), valueCap(f, r, inner));
    }

    private static List<FormattedCharSequence> labelLines(Font f, Row r, int inner) {
        int vw = valueWidth(f, r, inner);
        int lw = Math.max(1, r.value() == null ? inner : inner - vw - Spacing.SM);
        return UIDraw.wrap(f, r.label() == null ? Component.empty() : r.label(), lw, 0);
    }

    private static List<FormattedCharSequence> valueLines(Font f, Row r, int inner) {
        return r.value() == null ? List.of() : UIDraw.wrap(f, r.value(), valueCap(f, r, inner), 0);
    }

    private static int rowHeight(Font f, Row r, int inner) {
        int lines =
                Math.max(labelLines(f, r, inner).size(), valueLines(f, r, inner).size());
        int h = UIDraw.linesHeight(f, Math.max(1, lines));
        if (r.bar() >= 0F) h += Spacing.XXS + BAR_H;
        return h;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Rect b = bounds();
        if (b.w() <= 0 || b.h() <= 0) return;
        Font f = font();
        float o = opacity;
        UIDraw.glass(g, b, o, false);
        int inner = Math.max(1, b.w() - 2 * Spacing.SM);
        int x = b.x() + Spacing.SM;
        int y = b.y() + Spacing.SM;
        int th = titleHeight(f, inner);
        UIDraw.accentBar(g, x, y, f.lineHeight - 1, Spacing.ACCENT_BAR, UIDraw.fade(Styles.Control.ACCENT_BAR, o));
        int tx = x + Spacing.ACCENT_BAR + Spacing.XS;
        UIDraw.lines(
                g,
                f,
                UIDraw.wrap(f, title.get(), inner - Spacing.ACCENT_BAR - Spacing.XS, 0),
                Rect.of(tx, y, inner - (tx - x), th),
                false,
                UIDraw.fade(PWPTheme.Text.HEADING, o),
                true);
        y += th + Spacing.XS;
        List<Row> all = rows.get();
        int shown = all.size();
        if (more != null) {
            // целые строки, которые помещаются вместе со строкой «ещё N» (если что-то скрыто)
            int bottom = b.bottom() - Spacing.XS;
            int yy = y;
            for (int i = 0; i < all.size(); i++) {
                int next = yy + rowHeight(f, all.get(i), inner) + Spacing.XS;
                int reserve = i + 1 < all.size() ? f.lineHeight + Spacing.XS : 0;
                if (next + reserve > bottom) {
                    shown = i;
                    break;
                }
                yy = next;
            }
        }
        for (int i = 0; i < shown; i++) {
            Row r = all.get(i);
            int rh = rowHeight(f, r, inner);
            List<FormattedCharSequence> label = labelLines(f, r, inner);
            int textH = rh - (r.bar() >= 0F ? Spacing.XXS + BAR_H : 0);
            UIDraw.lines(
                    g,
                    f,
                    label,
                    Rect.of(x, y, inner, textH),
                    false,
                    UIDraw.fade(r.value() == null ? r.valueColor() : PWPTheme.Text.MUTED, o),
                    false);
            List<FormattedCharSequence> value = valueLines(f, r, inner);
            int vy = y;
            for (FormattedCharSequence line : value) {
                UIDraw.text(g, f, line, x + inner - f.width(line), vy, UIDraw.fade(r.valueColor(), o), false);
                vy += f.lineHeight + PWPTheme.Text.LINE_GAP;
            }
            if (r.bar() >= 0F) {
                Rect bar = Rect.of(x, y + textH + Spacing.XXS, inner, BAR_H);
                UIDraw.rect(g, bar, UIDraw.fade(Styles.Loader.TRACK, o));
                int fw = Math.round(inner * Math.min(1F, r.bar()));
                if (r.ghost() >= 0F) {
                    // «было → стало»: прибавка светлее, то, что было, — сплошной заливкой
                    if (fw > 0) {
                        int light = PWPTheme.Colors.withAlpha(r.barColor(), 0x88);
                        UIDraw.rect(g, bar.withWidth(fw), UIDraw.fade(light, o));
                    }
                    int gw = Math.round(inner * Math.min(1F, r.ghost()));
                    if (gw > 0) UIDraw.rect(g, bar.withWidth(Math.min(gw, fw)), UIDraw.fade(r.barColor(), o));
                } else if (fw > 0) {
                    UIDraw.rect(g, bar.withWidth(fw), UIDraw.fade(r.barColor(), o));
                }
            }
            y += rh + Spacing.XS;
        }
        if (shown < all.size() && more != null) {
            UIDraw.text(
                    g,
                    f,
                    UIDraw.ellipsize(f, more.apply(all.size() - shown), inner),
                    x,
                    y,
                    UIDraw.fade(PWPTheme.Text.ACCENT, o),
                    false);
        }
    }
}
