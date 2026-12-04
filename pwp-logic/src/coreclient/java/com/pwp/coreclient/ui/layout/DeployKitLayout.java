package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Раскладка режима «снаряжение» экрана K по Squad (SQUAD_KIT_MENU.md §2, §4; кадры J_0019_role_loadout_full,
 * A_2149_variant_picker_full):
 *
 * <pre>
 *  ОСНОВНОЕ ОРУЖИЕ                        |              боец
 *  имя ствола + обвесы                    |         (≈ 62 % высоты)
 *  [ силуэт ствола              ×N ]      |
 *  ЗАПАСНОЕ        ОСОБОЕ                 |
 *  [ силуэт ]      [ силуэт ]             |
 *  РЮКЗАК                                 |   ◇ НАЗВАНИЕ РОЛИ
 *  ▪ ▪ ▪ ▪ ▪  значки без рамок            |   ═══ зелёная линия
 *  ───────                                |   описание, до 3 строк
 *  СТВОЛ                                  |
 *  Ёмкость магазина / Калибр / Темп / Режим огня (4 строки)
 * </pre>
 *
 * Окно вариантов ствола — 2 колонки плиток поверх колонки ролей и точек (Squad: ширина ≈ 27 % кадра, плитка ≈ 13,7 ×
 * 10,7 %).
 */
public final class DeployKitLayout {
    private DeployKitLayout() {}

    /** Строк цифр ствола (Squad: Magazine Capacity / Caliber / Rate of Fire / Fire Mode). */
    public static final int STAT_ROWS = 4;
    /** Ячейка значка рюкзака (значок 16 + поля), без рамки. */
    public static final int PACK_CELL = 20;

    public static final int PACK_GAP = 4;
    /** Строк описания роли под бойцом. */
    public static final int DESC_LINES = 3;
    /** Окно вариантов: доля ширины экрана и доля высоты плитки (Squad). */
    public static final double VARIANT_WINDOW_W = 0.27;

    public static final double VARIANT_TILE_H = 0.107;

    /**
     * Панель снаряжения. Пустые прямоугольники — нулевой высоты. {@code statRows} — сколько строк цифр поместилось (все
     * четыре, кроме совсем низкой панели); {@code packCells} — ячейки рюкзака целиком внутри своей области.
     */
    public record Loadout(
            Rect primaryLabel,
            Rect primaryName,
            Rect primaryBox,
            Rect sideLabel,
            Rect sideBox,
            Rect specialLabel,
            Rect specialBox,
            Rect packLabel,
            List<Rect> packCells,
            Rect statsRule,
            Rect statsTitle,
            List<Rect> statRows) {}

    /**
     * @param area панель снаряжения
     * @param lineH высота строки шрифта
     * @param packCount значков в рюкзаке
     */
    public static Loadout loadout(Rect area, int lineH, int packCount) {
        int line = lineH + 2;
        int gap = 4;
        // низ — сведения о стволе: черта, имя, четыре строки (как Squad, прижато к низу панели)
        int statsH = 1 + gap + line + STAT_ROWS * line;
        int boxMin = 22;
        int primaryBox = Math.max(boxMin, (int) Math.round(area.h() * 0.14));
        int sideBox = Math.max(boxMin, (int) Math.round(area.h() * 0.08));
        int perRow = Math.max(1, (area.w() + PACK_GAP) / (PACK_CELL + PACK_GAP));
        int packRows = packCount <= 0 ? 0 : (packCount + perRow - 1) / perRow;
        int top = 3 * line + primaryBox + gap + line + sideBox + gap + line + packRows * (PACK_CELL + PACK_GAP);
        // тесно — сначала мельче силуэты, потом меньше строк рюкзака, потом меньше строк цифр
        if (top + gap + statsH > area.h()) {
            primaryBox = boxMin;
            sideBox = boxMin;
            top = 3 * line + primaryBox + gap + line + sideBox + gap + line + packRows * (PACK_CELL + PACK_GAP);
        }
        int y = area.y();
        Rect primaryLabel = Rect.of(area.x(), y, area.w(), line);
        Rect primaryName = Rect.of(area.x(), primaryLabel.bottom(), area.w(), 2 * line); // «ствол + обвесы» в 2 строки
        Rect pBox = Rect.of(area.x(), primaryName.bottom(), area.w(), primaryBox);
        y = pBox.bottom() + gap;
        int half = (area.w() - gap) / 2;
        Rect sideLabel = Rect.of(area.x(), y, half, line);
        Rect specialLabel = Rect.of(area.x() + half + gap, y, area.w() - half - gap, line);
        Rect sBox = Rect.of(area.x(), sideLabel.bottom(), half, sideBox);
        Rect spBox = Rect.of(specialLabel.x(), sideLabel.bottom(), specialLabel.w(), sideBox);
        y = sBox.bottom() + gap;
        Rect packLabel = Rect.of(area.x(), y, area.w(), line);
        y = packLabel.bottom();
        // строки цифр: сколько влезает под рюкзаком (минимум — одна строка рюкзака)
        int minPack = packRows > 0 ? PACK_CELL : 0;
        int roomForStats = area.bottom() - (y + minPack + gap);
        int stats = 0;
        if (roomForStats >= 1 + gap + line + line) stats = Math.min(STAT_ROWS, (roomForStats - 1 - gap - line) / line);
        int statsTop = stats > 0 ? area.bottom() - (1 + gap + line + stats * line) : area.bottom();
        int packBottom = statsTop - (stats > 0 ? gap : 0);
        List<Rect> cells = new ArrayList<>();
        for (int i = 0; i < packCount; i++) {
            int cx = area.x() + (i % perRow) * (PACK_CELL + PACK_GAP);
            int cy = y + (i / perRow) * (PACK_CELL + PACK_GAP);
            if (cy + PACK_CELL > packBottom) break;
            cells.add(Rect.of(cx, cy, PACK_CELL, PACK_CELL));
        }
        Rect rule = stats > 0 ? Rect.of(area.x(), statsTop, area.w(), 1) : Rect.of(area.x(), area.bottom(), 0, 0);
        Rect statsTitle = stats > 0
                ? Rect.of(area.x(), rule.bottom() + gap, area.w(), line)
                : Rect.of(area.x(), area.bottom(), 0, 0);
        List<Rect> rows = new ArrayList<>();
        for (int i = 0; i < stats; i++) rows.add(Rect.of(area.x(), statsTitle.bottom() + i * line, area.w(), line));
        return new Loadout(
                primaryLabel,
                primaryName,
                pBox,
                sideLabel,
                sBox,
                specialLabel,
                spBox,
                packLabel,
                cells,
                rule,
                statsTitle,
                rows);
    }

    /**
     * Колонка бойца: сверху фигура, под ней подпись роли (значок, имя крупно, зелёная линия, описание до
     * {@link #DESC_LINES} строк).
     */
    public record Portrait(Rect figure, Rect icon, Rect name, Rect rule, Rect desc) {}

    /**
     * @param area колонка бойца
     * @param lineH высота строки шрифта
     * @param titleH высота имени роли (крупный шрифт)
     */
    public static Portrait portrait(Rect area, int lineH, int titleH) {
        int gap = 3;
        // длинное имя роли идёт ×1 в две строки — строка имени не ниже двух строк текста
        titleH = Math.max(titleH, 2 * lineH + 1);
        int descH = DESC_LINES * (lineH + 1);
        int captionH = titleH + gap + 2 + gap + descH;
        int capY = Math.max(area.y(), area.bottom() - captionH);
        Rect figure = Rect.of(area.x(), area.y(), area.w(), Math.max(0, capY - gap - area.y()));
        int icon = Math.min(titleH, area.w() / 4);
        Rect iconR = Rect.of(area.x(), capY, icon, titleH);
        Rect name = Rect.of(iconR.right() + gap, capY, Math.max(0, area.w() - icon - gap), titleH);
        Rect rule = Rect.of(area.x(), name.bottom() + gap, area.w(), 2);
        Rect desc = Rect.of(area.x(), rule.bottom() + gap, area.w(), Math.max(0, area.bottom() - rule.bottom() - gap));
        return new Portrait(figure, iconR, name, rule, desc);
    }

    /** Окно вариантов ствола: рамка и плитки (2 колонки); плиток не больше, чем влезает целиком. */
    public record Variants(Rect window, List<Rect> tiles) {}

    /**
     * @param over где открывается окно (левый верх и предел по высоте — колонка ролей и точек)
     * @param screenW ширина экрана
     * @param screenH высота экрана
     * @param count вариантов
     * @param lineH высота строки шрифта
     */
    public static Variants variants(Rect over, int screenW, int screenH, int count, int lineH) {
        int pad = 4;
        int w = Math.min(Math.max(over.w(), (int) Math.round(screenW * VARIANT_WINDOW_W)), screenW - over.x() - pad);
        int tileW = Math.max(0, (w - 3 * pad) / 2);
        int tileMin = 2 * lineH + 2 + 16 + 6;
        int tileH = Math.max(tileMin, (int) Math.round(screenH * VARIANT_TILE_H));
        int rows = (Math.max(0, count) + 1) / 2;
        int maxH = Math.max(0, over.h());
        if (rows * tileH + (rows + 1) * pad > maxH)
            tileH = Math.max(tileMin, (maxH - (rows + 1) * pad) / Math.max(1, rows));
        int fitRows = Math.max(0, (maxH - pad) / (tileH + pad));
        int shownRows = Math.min(rows, fitRows);
        int h = shownRows * tileH + (shownRows + 1) * pad;
        Rect window = Rect.of(over.x(), over.y(), w, h);
        List<Rect> tiles = new ArrayList<>();
        for (int i = 0; i < Math.min(count, shownRows * 2); i++) {
            int c = i % 2, r = i / 2;
            tiles.add(
                    Rect.of(window.x() + pad + c * (tileW + pad), window.y() + pad + r * (tileH + pad), tileW, tileH));
        }
        return new Variants(window, tiles);
    }
}
