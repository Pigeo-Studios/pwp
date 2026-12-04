package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Подсказка действия и карточка запроса «как Squad» (этап 0.7) — один компонент на все места HUD (лопата у постройки,
 * перевязка, карточка запроса лидеру/командиру).
 *
 * <ul>
 *   <li>{@link #action} — заголовок (что перед игроком), под ним жёлтая черта слева и строки «[клавиша] глагол»,
 *       внизу — полоса удержания (K_0393_shovel_prompt_progress.jpg). Без плашки: текст с тенью поверх мира.
 *   <li>{@link #request} — плотная тёмная карточка: «✓ клавиша» / «✗ клавиша» в строку, заголовок, кто просит
 *       (C_0056_request_popup.jpg).
 * </ul>
 *
 * Клавишу передаёт вызывающий — только {@code KeyNames.of(KeyMapping)} (латиница, ЛКМ/ПКМ). Координаты — текущие
 * (обычно внутри {@link HudDraw#begin} в зоне {@code HudZones}); размер заранее — {@link #actionWidth}/{@link
 * #actionHeight}, {@link #requestHeight}.
 */
@OnlyIn(Dist.CLIENT)
public final class HudPrompt {
    private HudPrompt() {}

    /** Строка подсказки: клавиша, глагол, доступность (недоступная — серая, с причиной вместо глагола). */
    public record Row(Component key, Component verb, boolean enabled) {
        public static Row of(Component key, Component verb) {
            return new Row(key, verb, true);
        }
    }

    // ================================================================ подсказка действия

    /** Ширина подсказки действия. */
    public static int actionWidth(Font font, Component title, List<Row> rows) {
        int w = title == null ? 0 : font.width(title);
        int left = HudTheme.PROMPT_BAR_W + HudTheme.PROMPT_GAP;
        for (Row r : rows) w = Math.max(w, left + keyWidth(font, r.key()) + HudTheme.PROMPT_GAP + font.width(r.verb()));
        return w;
    }

    /** Высота подсказки действия ({@code progress} &lt; 0 — без полосы удержания). */
    public static int actionHeight(Font font, Component title, int rows, float progress) {
        int h = title == null ? 0 : font.lineHeight + HudTheme.PROMPT_ROW_GAP;
        h += rows * HudTheme.PROMPT_KEY + Math.max(0, rows - 1) * HudTheme.PROMPT_ROW_GAP;
        if (progress >= 0F) h += HudTheme.PROMPT_ROW_GAP + HudTheme.PROMPT_PROGRESS_H + 1;
        return h;
    }

    /**
     * Подсказка действия: (x, y) — левый верх. {@code progress} 0..1 — полоса удержания, &lt; 0 — без неё. Возвращает
     * высоту нарисованного.
     */
    public static int action(
            GuiGraphics g, Font font, int x, int y, Component title, List<Row> rows, float progress, float a) {
        if (a <= 0F) return 0;
        int top = y;
        if (title != null) {
            HudDraw.text(g, font, title.getString(), x, y, UIDraw.fade(HudTheme.PROMPT_TITLE, a), true);
            y += font.lineHeight + HudTheme.PROMPT_ROW_GAP;
        }
        int barTop = y;
        int rx = x + HudTheme.PROMPT_BAR_W + HudTheme.PROMPT_GAP;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int kw = key(g, font, rx, y, r.key(), r.enabled(), a);
            int verb = r.enabled() ? HudTheme.PROMPT_VERB : HudTheme.PROMPT_DISABLED;
            int ty = y + (HudTheme.PROMPT_KEY - font.lineHeight) / 2 + 1;
            UIDraw.text(g, font, r.verb(), rx + kw + HudTheme.PROMPT_GAP, ty, UIDraw.fade(verb, a), true);
            y += HudTheme.PROMPT_KEY + (i < rows.size() - 1 ? HudTheme.PROMPT_ROW_GAP : 0);
        }
        if (progress >= 0F) {
            y += HudTheme.PROMPT_ROW_GAP;
            int pw = HudTheme.PROMPT_PROGRESS_W;
            g.fill(rx, y, rx + pw, y + HudTheme.PROMPT_PROGRESS_H, UIDraw.fade(HudTheme.PROMPT_PROGRESS_TRACK, a));
            int fw = Math.round(pw * Math.max(0F, Math.min(1F, progress)));
            if (fw > 0)
                g.fill(rx, y, rx + fw, y + HudTheme.PROMPT_PROGRESS_H, UIDraw.fade(HudTheme.PROMPT_PROGRESS_FILL, a));
            y += HudTheme.PROMPT_PROGRESS_H + 1;
        }
        // жёлтая черта слева — на всю высоту строк (и полосы)
        g.fill(x, barTop, x + HudTheme.PROMPT_BAR_W, y, UIDraw.fade(HudTheme.PROMPT_BAR, a));
        return y - top;
    }

    /** Ширина квадрата клавиши (длинное имя — «Shift», «ПКМ» — шире квадрата). */
    public static int keyWidth(Font font, Component key) {
        return Math.max(HudTheme.PROMPT_KEY, font.width(key) + 5);
    }

    /** Квадрат клавиши: рамка 1 px, тёмная подложка, имя клавиши по центру. Возвращает ширину. */
    public static int key(GuiGraphics g, Font font, int x, int y, Component key, boolean enabled, float a) {
        int w = keyWidth(font, key);
        int s = HudTheme.PROMPT_KEY;
        g.fill(x, y, x + w, y + s, UIDraw.fade(HudTheme.PROMPT_KEY_BG, a));
        int border = UIDraw.fade(enabled ? HudTheme.PROMPT_KEY_BORDER : HudTheme.PROMPT_DISABLED, a);
        HudDraw.frame(g, x, y, w, s, border);
        int tc = UIDraw.fade(enabled ? HudTheme.PROMPT_KEY_TEXT : HudTheme.PROMPT_DISABLED, a);
        UIDraw.text(g, font, key, x + (w - font.width(key) + 1) / 2, y + (s - font.lineHeight) / 2 + 1, tc, false);
        return w;
    }

    // ================================================================ карточка запроса

    /** Высота карточки запроса (подзаголовок может быть null). */
    public static int requestHeight(Font font, Component sub) {
        int p = HudTheme.REQUEST_PAD;
        return p + HudTheme.PROMPT_KEY + p + font.lineHeight + (sub == null ? 0 : 1 + font.lineHeight) + p;
    }

    /**
     * Карточка запроса: строка «✓ [клавиша] Принять   ✗ [клавиша] Отказать», под ней заголовок и кто просит. (x, y) —
     * левый верх, ширина {@code w} ({@link HudTheme#REQUEST_W} по умолчанию). Возвращает высоту.
     */
    public static int request(
            GuiGraphics g,
            Font font,
            int x,
            int y,
            int w,
            Component title,
            Component sub,
            Component acceptKey,
            Component declineKey,
            float a) {
        if (a <= 0F) return 0;
        int h = requestHeight(font, sub);
        float bg = a * Hud.plateOpacity();
        g.fill(x, y, x + w, y + h, UIDraw.fade(HudTheme.REQUEST_BG, Math.max(bg, a * 0.7F)));
        int p = HudTheme.REQUEST_PAD;
        int cy = y + p;
        int cx = x + p;
        cx += mark(g, cx, cy, true, a) + 2;
        cx += key(g, font, cx, cy, acceptKey, true, a) + 2 * HudTheme.PROMPT_GAP;
        cx += mark(g, cx, cy, false, a) + 2;
        key(g, font, cx, cy, declineKey, true, a);
        cy += HudTheme.PROMPT_KEY + p;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, title, w - 2 * p),
                x + p,
                cy,
                UIDraw.fade(HudTheme.REQUEST_TITLE, a),
                true);
        if (sub != null) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, sub, w - 2 * p),
                    x + p,
                    cy + font.lineHeight + 1,
                    UIDraw.fade(HudTheme.REQUEST_SUB, a),
                    false);
        }
        return h;
    }

    /** Галочка (принять, зелёная) или крест (отказать, красный) пикселями 7×7 по центру строки клавиши. */
    private static int mark(GuiGraphics g, int x, int y, boolean accept, float a) {
        int c = UIDraw.fade(accept ? HudTheme.REQUEST_ACCEPT : HudTheme.REQUEST_DECLINE, a);
        if (Colors.alpha(c) == 0) return 7;
        int top = y + (HudTheme.PROMPT_KEY - 7) / 2;
        if (accept) {
            // ✓: короткая ветка вниз-вправо, длинная вверх-вправо
            for (int i = 0; i < 3; i++) g.fill(x + i, top + 3 + i, x + i + 2, top + 5 + i, c);
            for (int i = 0; i < 5; i++) g.fill(x + 2 + i, top + 4 - i, x + 4 + i, top + 6 - i, c);
            return 9;
        }
        for (int i = 0; i < 7; i++) {
            g.fill(x + i, top + i, x + Math.min(7, i + 2), top + i + 1, c);
            g.fill(x + Math.max(0, 5 - i), top + i, x + 7 - i, top + i + 1, c);
        }
        return 7;
    }
}
