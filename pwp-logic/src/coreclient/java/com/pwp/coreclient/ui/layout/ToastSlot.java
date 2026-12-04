package com.pwp.coreclient.ui.layout;

import java.util.List;

/**
 * Место тоста в области, которую задал экран (UI_DESIGN_SYSTEM, раздел 24 п. 9: всплывающее не закрывает то, на чём
 * стоит действие). Живая игра 02.12: на экране K тост «Вы вошли в мейн-зону» лёг на колонку «Роли» и закрыл
 * «Разведчик» — справа сверху места нет, сдвиг вниз уводил его на «Снаряжение».
 *
 * <p>Правило: тост по центру области, стопкой сверху вниз; не пересекает ни одну защищённую область (если пересёк —
 * опускается под неё); не выходит за экран с полем и за низ области. Не помещается — {@code null}: тост этого кадра
 * не рисуется в области (он не теряется — запись живёт своё время и покажется, когда место освободится).
 */
public final class ToastSlot {
    private ToastSlot() {}

    /** Зазор между тостом и защищённой областью / соседним тостом. */
    public static final int GAP = 4;

    /**
     * @param w ширина тоста (ужимается до ширины области)
     * @param h высота тоста
     * @param y верх тоста (для первого — верх области; дальше — низ предыдущего + зазор)
     * @param slot область тостов, заданная экраном
     * @param screenW ширина экрана
     * @param screenH высота экрана
     * @param margin поле экрана
     * @param protect защищённые области (списки, кнопки, колонки), которые тост не закрывает
     */
    public static Rect place(int w, int h, int y, Rect slot, int screenW, int screenH, int margin, List<Rect> protect) {
        if (slot == null || slot.w() <= 0 || slot.h() <= 0 || w <= 0 || h <= 0) return null;
        int left = Math.max(margin, slot.x());
        int right = Math.min(screenW - margin, slot.right());
        if (right - left <= 0) return null;
        int tw = Math.min(w, right - left);
        int x = Math.max(left, Math.min(right - tw, slot.centerX() - tw / 2));
        int ty = Math.max(y, Math.max(margin, slot.y()));
        int bottom = Math.min(screenH - margin, slot.bottom());
        for (boolean moved = true; moved; ) {
            moved = false;
            Rect r = Rect.of(x, ty, tw, h);
            if (protect != null) {
                for (Rect p : protect) {
                    if (p != null && r.intersects(p)) {
                        ty = p.bottom() + GAP;
                        moved = true;
                    }
                }
            }
            if (ty + h > bottom) return null;
        }
        return Rect.of(x, ty, tw, h);
    }
}
