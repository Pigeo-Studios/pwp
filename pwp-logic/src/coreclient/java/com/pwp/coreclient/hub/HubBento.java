package com.pwp.coreclient.hub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Раскладка плиток «Меню PWP» разного размера (bento): главная 2×2, широкая 2×1, обычная 1×1 — плотно, по строкам,
 * первое свободное место слева направо и сверху вниз, порядок плиток сохраняется. Если колонок меньше, чем нужно
 * плитке, она сжимается до ширины сетки. Чистая логика, покрыта тестом.
 */
public final class HubBento {
    private HubBento() {}

    /** Размер плитки в ячейках сетки. */
    public enum Size {
        SMALL(1, 1),
        WIDE(2, 1),
        HERO(2, 2);

        public final int w;
        public final int h;

        Size(int w, int h) {
            this.w = w;
            this.h = h;
        }
    }

    /** Место плитки: колонка, строка и размер в ячейках. */
    public record Cell(int col, int row, int w, int h) {}

    /** Разложить плитки по {@code cols} колонкам; результат — в том же порядке, что {@code sizes}. */
    public static List<Cell> pack(List<Size> sizes, int cols) {
        int c = Math.max(1, cols);
        List<boolean[]> used = new ArrayList<>();
        List<Cell> out = new ArrayList<>(sizes.size());
        for (Size s : sizes) {
            int w = Math.min(s.w, c);
            int h = c == 1 ? 1 : s.h;
            Cell placed = null;
            for (int row = 0; placed == null; row++) {
                for (int col = 0; col + w <= c; col++) {
                    if (free(used, row, col, w, h, c)) {
                        placed = new Cell(col, row, w, h);
                        break;
                    }
                }
            }
            mark(used, placed, c);
            out.add(placed);
        }
        return out;
    }

    /** Число строк сетки под разложенные плитки. */
    public static int rows(List<Cell> cells) {
        int r = 0;
        for (Cell x : cells) r = Math.max(r, x.row() + x.h());
        return r;
    }

    private static boolean free(List<boolean[]> used, int row, int col, int w, int h, int cols) {
        for (int r = row; r < row + h; r++) {
            if (r >= used.size()) continue;
            boolean[] line = used.get(r);
            for (int k = col; k < col + w; k++) if (line[k]) return false;
        }
        return true;
    }

    private static void mark(List<boolean[]> used, Cell cell, int cols) {
        for (int r = cell.row(); r < cell.row() + cell.h(); r++) {
            while (used.size() <= r) used.add(new boolean[cols]);
            for (int k = cell.col(); k < cell.col() + cell.w(); k++) used.get(r)[k] = true;
        }
    }

    /**
     * Поиск набором: все слова запроса встречаются в одном из текстов (без регистра, «ё» = «е»). Пустой запрос
     * подходит всему.
     */
    public static boolean matches(String query, String... texts) {
        String q = norm(query).trim();
        if (q.isEmpty()) return true;
        StringBuilder all = new StringBuilder();
        for (String t : texts) if (t != null) all.append(norm(t)).append(' ');
        String hay = all.toString();
        for (String word : q.split("\\s+")) if (!hay.contains(word)) return false;
        return true;
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
