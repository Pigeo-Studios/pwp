package com.pwp.coreclient.ui.layout;

/**
 * Раскладка экрана смерти ({@code WarfareDeathScreen}) — шаблон Д без рамок, сокращённый (решение владельца №6: в
 * Squad отдельного шага нет — «ВЫ МЕРТВЫ» на 1,2 с, затем деплой с причиной над картой).
 *
 * <pre>
 *                         ВЫ МЕРТВЫ            роль «событие» ×4 (×3 тесно); не влезает — «название» ×2
 *                    ────────────────────      красная линия 2 px, не уже заголовка и {@link #LINE_MIN_W}
 *                Открывается меню развёртывания…    одна строка ×1; не влезает — две (перенос), не «…»
 * </pre>
 *
 * Блок — по центру экрана по вертикали (нечётный остаток — вверх), всё внутри поля 1,5 %.
 */
public final class DeathLayout {
    private DeathLayout() {}

    /** Красная линия — не короче. */
    public static final int LINE_MIN_W = 120;

    public static final int LINE_H = 2;
    /** Зазор заголовок → линия → подпись. */
    public static final int GAP = 8;

    /**
     * @param titleScale масштаб заголовка (4/3 — «событие», 2 — «название»)
     * @param title заголовок
     * @param line красная линия
     * @param subtitle подпись (высота — под {@code subtitleLines} строк)
     * @param subtitleLines 1 или 2 (перенос)
     */
    public record Result(int titleScale, Rect title, Rect line, Rect subtitle, int subtitleLines) {}

    /**
     * @param w ширина экрана (GUI)
     * @param h высота
     * @param lineH высота строки шрифта (9)
     * @param titleW ширина заголовка при масштабе 1
     * @param eventScale масштаб роли «событие» на этом экране (4 или 3 — тесно)
     * @param titleScale масштаб роли «название» (2)
     * @param subtitleW ширина подписи при масштабе 1
     */
    public static Result compute(int w, int h, int lineH, int titleW, int eventScale, int titleScale, int subtitleW) {
        int m = GridGuide.margin(w);
        int inner = Math.max(0, w - 2 * m);
        int scale = titleW * eventScale <= inner ? eventScale : titleScale;
        // «название» тоже не влезает (очень длинный перевод) — ×1, но не «…»: заголовок — смысловой текст
        if (titleW * scale > inner) scale = 1;
        int tw = Math.min(inner, titleW * scale);
        int th = lineH * scale;
        int lines = subtitleW <= inner ? 1 : 2;
        int sh = lines * lineH + (lines - 1) * 2;
        int blockH = th + GAP + LINE_H + GAP + sh;
        int y = Math.max(m, (h - blockH) / 2);
        Rect title = Rect.of((w - tw) / 2, y, tw, th);
        int lw = Math.min(inner, Math.max(tw, LINE_MIN_W));
        Rect line = Rect.of((w - lw) / 2, title.bottom() + GAP, lw, LINE_H);
        int sw = Math.min(inner, subtitleW);
        if (lines > 1) sw = inner;
        Rect sub = Rect.of((w - sw) / 2, line.bottom() + GAP, sw, sh);
        return new Result(scale, title, line, sub, lines);
    }
}
