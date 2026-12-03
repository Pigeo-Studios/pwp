package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.ui.layout.Rect;

/**
 * Где встаёт подсказка действия «как в Squad» (UI-33, этап 1.2; {@code K_0393_shovel_prompt_progress.jpg}, SQUAD_UI §13):
 * у объекта — правее прицела, по центру по вертикали; центр экрана остаётся пустым. Если справа не помещается (узкий экран,
 * крупный масштаб HUD) — в контекстный ярус низ-центра над лентой. Не помещается и там — не рисуется.
 *
 * <p>Не заходит на зону прицела, правую колонку, полосу компаса и ярусы низ-центра. Размеры подсказки — базовые единицы,
 * результат — GUI-пиксели. Чистая логика без Minecraft.
 */
public final class ActionPromptPlace {
    private ActionPromptPlace() {}

    /** Где встала подсказка. */
    public enum Spot {
        /** Правее прицела. */
        BESIDE,
        /** Контекстный ярус низ-центра. */
        CONTEXT,
        /** Над прицелом в верхнем столбце (справа и снизу места нет, верхний столбец свободен у прицела). */
        ABOVE,
        /** Места нет. */
        NONE
    }

    /**
     * @param rect где встала (GUI)
     * @param scale масштаб, в котором рисовать подсказку (крупный HUD на узком экране — до ×1)
     */
    public record Result(Spot spot, Rect rect, float scale) {}

    private static final Result NONE = new Result(Spot.NONE, Rect.of(0, 0, 0, 0), 1F);

    /**
     * @param z зоны HUD
     * @param baseW ширина подсказки (базовые единицы)
     * @param baseH высота подсказки (базовые единицы)
     */
    public static Result place(HudZones z, int baseW, int baseH) {
        return place(z, baseW, baseH, Integer.MAX_VALUE);
    }

    /**
     * @param rightOccupiedBottom низ занятого в правом стеке этого кадра (голосования, арта, раненые);
     *     {@code Integer.MIN_VALUE} — правый стек пуст, {@code Integer.MAX_VALUE} — считать колонку занятой целиком.
     *     Свободную часть правой колонки ниже занятого подсказка может взять (узкий экран: колонка шире промежутка).
     */
    public static Result place(HudZones z, int baseW, int baseH, int rightOccupiedBottom) {
        return place(z, baseW, baseH, rightOccupiedBottom, Integer.MAX_VALUE);
    }

    /**
     * @param topOccupiedBottom низ занятого в стеке верх-центра (таймер фазы, точка, баннер); {@code Integer.MIN_VALUE}
     *     — пуст, {@code Integer.MAX_VALUE} — не занимать верхний столбец
     */
    public static Result place(HudZones z, int baseW, int baseH, int rightOccupiedBottom, int topOccupiedBottom) {
        Result r = placeAt(z, baseW, baseH, rightOccupiedBottom, topOccupiedBottom, z.scale());
        // крупный масштаб HUD не влез — шаг лестницы «меньшая роль текста», но не мельче ×1 (свод, раздел 24)
        if (r.spot() == Spot.NONE && z.scale() > 1F)
            r = placeAt(z, baseW, baseH, rightOccupiedBottom, topOccupiedBottom, 1F);
        return r;
    }

    private static Result placeAt(
            HudZones z, int baseW, int baseH, int rightOccupiedBottom, int topOccupiedBottom, float s) {
        if (baseW <= 0 || baseH <= 0) return NONE;
        int w = Math.round(baseW * s);
        int h = Math.round(baseH * s);
        int gap = z.u(HudZones.GAP);
        Rect cross = z.crosshair();
        Rect right = z.rightColumn();
        // правее прицела: от края зоны прицела до правой колонки; по вертикали — центр по прицелу
        int x = cross.right() + gap;
        int y = cross.centerY() - h / 2;
        int limitRight = right.w() > 0 ? right.x() - gap : z.width() - z.u(HudZones.EDGE);
        int top = z.topColumn().y();
        int bottomLimit = bottomCenterTop(z) - gap;
        if (y < top) y = top;
        if (y + h > bottomLimit) y = bottomLimit - h;
        Rect beside = Rect.of(x, y, w, h);
        if (x + w <= limitRight && y >= top && beside.bottom() <= bottomLimit)
            return new Result(Spot.BESIDE, beside, s);
        // правая колонка свободна на высоте подсказки — до края экрана
        boolean columnFree = rightOccupiedBottom == Integer.MIN_VALUE
                || (rightOccupiedBottom != Integer.MAX_VALUE && y >= rightOccupiedBottom + gap);
        int edgeRight = z.width() - z.u(HudZones.EDGE);
        if (columnFree && x + w <= edgeRight && y >= top && beside.bottom() <= bottomLimit)
            return new Result(Spot.BESIDE, beside, s);
        // контекстный ярус: по центру, низом по низу яруса, не выше низа прицела
        Result c = context(z, w, h, gap, s);
        if (c.spot() != Spot.NONE) return c;
        // над прицелом: в верхнем столбце, низом к зоне прицела, ниже занятого стеком верх-центра
        Rect tc = z.topColumn();
        if (topOccupiedBottom == Integer.MAX_VALUE || w > tc.w()) return NONE;
        int floor = topOccupiedBottom == Integer.MIN_VALUE ? tc.y() : Math.max(tc.y(), topOccupiedBottom + gap);
        int ay = cross.y() - gap - h;
        if (ay < floor) return NONE;
        return new Result(Spot.ABOVE, Rect.of(tc.centerX() - w / 2, ay, w, h), s);
    }

    private static Result context(HudZones z, int w, int h, int gap, float s) {
        Rect cross = z.crosshair();
        Rect right = z.rightColumn();
        Rect ctx = z.context();
        if (ctx.h() <= 0) return NONE;
        // ширина: ярус, а шире — только в промежуток между боковыми колонками (колонки над ярусом не заходят на него)
        Rect left = z.leftColumn();
        int between = (right.w() > 0 ? right.x() : z.width()) - gap - (left.w() > 0 ? left.right() + gap : 0);
        int maxW = Math.max(ctx.w(), between);
        if (w > maxW) return NONE;
        int cy = ctx.bottom() - h;
        if (cy < cross.bottom()) return NONE;
        return new Result(Spot.CONTEXT, Rect.of(ctx.centerX() - w / 2, cy, w, h), s);
    }

    /** Верх занятого низ-центра (контекстный ярус или лента). */
    static int bottomCenterTop(HudZones z) {
        Rect ctx = z.context();
        return ctx.h() > 0 ? ctx.y() : z.feed().y();
    }
}
