package com.pwp.coreclient.gui.devtest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Очередь автосъёмки галереи (UI_DESIGN_SYSTEM, раздел 25 п. 3): сочетания «окно × данные × язык × масштаб × экран».
 * Порядок — чтобы дорогие переключения были реже: окно (смена размера) → набор данных → язык (перезагрузка ресурсов) →
 * масштаб → экран. Чистая логика: клиент (UiGalleryShooter) только исполняет план.
 */
public final class ShotPlan {
    private ShotPlan() {}

    /** Наборы данных фикстур. */
    public enum Data {
        NORMAL,
        LONG,
        EMPTY,
        MAX;

        /** Из имени свойства: normal / long / empty / max (регистр не важен); неизвестное — null. */
        public static Data parse(String s) {
            return switch (s == null ? "" : s.trim().toLowerCase(Locale.ROOT)) {
                case "normal" -> NORMAL;
                case "long", "longstrings" -> LONG;
                case "empty", "emptydata" -> EMPTY;
                case "max", "maxrows" -> MAX;
                default -> null;
            };
        }
    }

    /** Окно в физических пикселях; {@code null} в {@link Shot} — не менять размер окна. */
    public record Window(int w, int h) {
        /** «854x480» → окно; битое — null. */
        public static Window parse(String s) {
            if (s == null) return null;
            String[] p = s.trim().toLowerCase(Locale.ROOT).split("x");
            if (p.length != 2) return null;
            int w = com.pwp.api.util.Parse.intOr(p[0].trim(), -1), h = com.pwp.api.util.Parse.intOr(p[1].trim(), -1);
            return w >= 320 && h >= 240 ? new Window(w, h) : null;
        }

        public String tag() {
            return w + "x" + h;
        }
    }

    /**
     * Снимок.
     *
     * @param window окно или null (текущее)
     * @param data набор данных или null (как стоят переключатели галереи)
     */
    public record Shot(String lang, int scale, String id, Window window, Data data, String vision) {
        public Shot(String lang, int scale, String id, Window window, Data data) {
            this(lang, scale, id, window, data, null);
        }

        /**
         * Путь снимка без расширения внутри {@code screenshots}: {@code dir/lang[/окно][/данные][/режим цвета]/id_gN} —
         * сегменты окна, данных и режима цвета (docs/COLORBLIND.md) только при переборе (обычная съёмка — прежние пути).
         */
        public String path(String dir) {
            StringBuilder sb = new StringBuilder(dir).append('/').append(lang);
            if (window != null) sb.append('/').append(window.tag());
            if (data != null) sb.append('/').append(data.name().toLowerCase(Locale.ROOT));
            if (vision != null) sb.append('/').append(vision);
            return sb.append('/').append(id).append("_g").append(scale).toString();
        }
    }

    /**
     * План: для каждой пары «язык:масштаб» из {@code combos} и каждого id — снимки во всех окнах и наборах данных.
     * Пустые {@code windows}/{@code data} — без перебора (один проход, сегменты пути не добавляются).
     */
    public static List<Shot> build(List<String> combos, List<String> ids, List<Window> windows, List<Data> data) {
        return build(combos, ids, windows, data, null);
    }

    /**
     * То же с перебором режимов цветового зрения ({@code visions} — id режимов {@code ColorVision} в нижнем регистре;
     * пусто — без перебора). Режим — внешний цикл после окна и данных: переключение палитры перекрашивает значки.
     */
    public static List<Shot> build(
            List<String> combos, List<String> ids, List<Window> windows, List<Data> data, List<String> visions) {
        List<Window> ws = windows == null || windows.isEmpty() ? java.util.Collections.singletonList(null) : windows;
        List<Data> ds = data == null || data.isEmpty() ? java.util.Collections.singletonList(null) : data;
        List<String> vs = visions == null || visions.isEmpty() ? java.util.Collections.singletonList(null) : visions;
        List<Shot> out = new ArrayList<>();
        for (Window w : ws) {
            for (Data d : ds) {
                for (String v : vs) {
                    addCombos(out, combos, ids, w, d, v);
                }
            }
        }
        return out;
    }

    private static void addCombos(List<Shot> out, List<String> combos, List<String> ids, Window w, Data d, String v) {
        for (String combo : combos) {
            int at = combo.indexOf(':');
            if (at <= 0) continue;
            String lang = combo.substring(0, at);
            int scale = com.pwp.api.util.Parse.intOr(combo.substring(at + 1).trim(), -1);
            if (scale < 0) continue;
            for (String id : ids) out.add(new Shot(lang, scale, id, w, d, v));
        }
    }

    /** Пары «язык:масштаб» — все сочетания языков и масштабов. */
    public static List<String> combos(List<String> langs, List<Integer> scales) {
        List<String> out = new ArrayList<>();
        for (String l : langs) for (int s : scales) out.add(l + ":" + s);
        return out;
    }
}
