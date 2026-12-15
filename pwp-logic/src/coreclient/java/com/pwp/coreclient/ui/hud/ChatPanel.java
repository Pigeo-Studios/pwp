package com.pwp.coreclient.ui.hud;

/**
 * Вид чата «лента» (решение владельца 13.12, {@code docs/ui-mocks/chat-style.md}, вариант B): вместо чёрных полос
 * ванильного чата под строками — одна тёплая полупрозрачная панель (тон темы), в закрытом чате тише, в открытом
 * плотнее; канал строки — цветная полоса слева (метка строки ванильного чата). Строка ввода — шириной с чат.
 */
public final class ChatPanel {
    private ChatPanel() {}

    /** Тон панели (RGB) — тёмный тёплый, как поверхности PWP. */
    public static final int TONE = 0x15130F;
    /** Наибольшая непрозрачность панели: чат закрыт / открыт (T). */
    public static final int ALPHA_CLOSED = 0x60;

    public static final int ALPHA_OPEN = 0xB0;
    /** Непрозрачность строки ввода. */
    public static final int INPUT_ALPHA = 0xD0;

    /**
     * Цвет подложки строки вместо ванильного: та же доля угасания строки, но тон и потолок — свои. Игрок выключил
     * фон текста в настройках (0) — фона нет и у нас.
     *
     * @param vanillaArgb цвет, который рисовал ванильный чат (альфа = фон текста × угасание строки)
     * @param bgOpacity настройка «Фон текста» (0…1)
     * @param open чат открыт (T)
     */
    public static int lineBackground(int vanillaArgb, double bgOpacity, boolean open) {
        int a = vanillaArgb >>> 24;
        if (a == 0 || bgOpacity <= 0) return 0;
        // как ванильный чат: (int) (255 × фон) у свежей строки
        double max = Math.max(1, (int) (bgOpacity * 255.0));
        int target = open ? ALPHA_OPEN : ALPHA_CLOSED;
        int out = (int) Math.round(Math.min(1.0, a / max) * target);
        return out << 24 | TONE;
    }

    /** Ширина полосы канала слева от строки (в пикселях чата). */
    public static final int STRIPE_W = 3;

    /** Радиус скругления углов панели. */
    public static final int RADIUS = 2;

    /**
     * Отступ ряда пикселей от края панели в углу: ряд 0 (самый верхний/нижний) — {@code RADIUS}, ряд 1 — 1, дальше 0.
     *
     * @param rowFromEdge номер ряда от верхнего или нижнего края панели
     */
    public static int cornerInset(int rowFromEdge) {
        if (rowFromEdge < 0 || rowFromEdge >= RADIUS) return 0;
        return RADIUS - rowFromEdge;
    }

    /**
     * Видимость строки 0…1 по цвету ванильной подложки (та же доля угасания, что у текста) — ей гаснет и подсказка
     * над панелью.
     */
    public static float fade(int vanillaArgb, double bgOpacity) {
        if (bgOpacity <= 0) return 1F;
        double max = Math.max(1, (int) (bgOpacity * 255.0));
        return (float) Math.min(1.0, (vanillaArgb >>> 24) / max);
    }

    /** Подсказка «Tab — канал» в строке ввода: полная, короткая («Tab») или никакой — сколько влезает. */
    public enum TabHint {
        FULL,
        SHORT,
        NONE
    }

    /** Наименьшая ширина поля для текста, при которой подсказка ещё уместна. */
    public static final int MIN_FIELD = 120;

    /**
     * Какую подсказку показать: полную, если после неё полю остаётся {@link #MIN_FIELD}; иначе короткую; иначе никакой.
     *
     * @param space ширина строки ввода после плашки канала
     */
    public static TabHint tabHint(int space, int fullW, int shortW) {
        if (space - fullW >= MIN_FIELD) return TabHint.FULL;
        if (space - shortW >= MIN_FIELD) return TabHint.SHORT;
        return TabHint.NONE;
    }

    /**
     * Правый край строки ввода: ширина чата на экране (+ поля), но не шире экрана без 2 px и не уже {@code minW}.
     *
     * @param chatWidth ширина чата в GUI-px с учётом масштаба чата
     */
    public static int inputRight(int chatWidth, int screenW, int minW) {
        int right = 2 + Math.max(minW, chatWidth + 8);
        return Math.min(screenW - 2, right);
    }
}
