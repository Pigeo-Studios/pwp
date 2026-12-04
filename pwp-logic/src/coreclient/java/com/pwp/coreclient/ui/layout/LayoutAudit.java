package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Проверка кадра на наложения и срезы без глаз (UI_DESIGN_SYSTEM, часть III, разделы 25–26). Чистая логика: на вход —
 * список «что нарисовано» (прямоугольник в единицах GUI, слой, вид, текст, флаги), на выход — нарушения с кодом и
 * тяжестью. Допуск 0 px: касание краями — не пересечение, общий пиксель — пересечение.
 *
 * <p>Кто кому контейнер — по геометрии: ближайшая (наименьшая) рамка того же слоя ({@link Kind#CONTAINER},
 * {@link Kind#BUTTON}, {@link Kind#ROW}), которая пересекает элемент. Элемент целиком внутри — её содержимое (текст
 * кнопки, значок строки); торчит наружу — срез ({@link Code#CLIP_TEXT} у текста, {@link Code#OUT_OF_BOUNDS} у
 * остального). Записи пишет клиент в режиме {@code -Dpwp.uitest.audit=true} (слой {@code UIAudit}).
 */
public final class LayoutAudit {
    private LayoutAudit() {}

    /** Тяжесть: P1 — экран не принимается, P2 — не принимается, P3 — замечание. */
    public enum Severity {
        P1,
        P2,
        P3
    }

    /** Нарушения раздела 26 свода. */
    public enum Code {
        OVERLAP(Severity.P1),
        CLIP_TEXT(Severity.P1),
        CLIP_WORD(Severity.P1),
        ELLIPSIS_MEANING(Severity.P2),
        OUT_OF_BOUNDS(Severity.P1),
        COVERED_ACTION(Severity.P1),
        TINY_TEXT(Severity.P2),
        JUMP(Severity.P3),
        NO_RESERVE(Severity.P1);

        public final Severity severity;

        Code(Severity severity) {
            this.severity = severity;
        }
    }

    /** Вид нарисованного. */
    public enum Kind {
        /** Строка текста. */
        TEXT,
        /** Значок. */
        ICON,
        /** Кнопка (кликабельна). */
        BUTTON,
        /** Строка списка (кликабельна). */
        ROW,
        /** Рамка-контейнер: колонка, панель, плашка, тост, подсказка. */
        CONTAINER,
        /** Счётчик «…и ещё N» или полоса прокрутки: не должны ложиться на строки. */
        MORE
    }

    /**
     * Запись «что нарисовано».
     *
     * @param rect прямоугольник в единицах GUI экрана
     * @param layer слой (0 — экран, выше — всплывающее: тост, подсказка, меню)
     * @param text текст или null
     * @param scale эффективный масштаб текста относительно ×1 при GUI 2 (1 — норма, меньше — мелко)
     * @param meaning смысловой текст (цена, причина, название роли/карты, число, подпись кнопки) — без «…»
     * @param action кликабельный элемент или причина отказа — всплывающее его не закрывает
     * @param ellipsized текст обрезан многоточием при отрисовке
     * @param brokenWord перенос разорвал слово посреди
     * @param key устойчивое имя для сравнения кадров (таймер, счётчик) или null
     */
    public record Entry(
            Kind kind,
            Rect rect,
            int layer,
            String text,
            float scale,
            boolean meaning,
            boolean action,
            boolean ellipsized,
            boolean brokenWord,
            String key) {
        public static Entry text(Rect r, int layer, String text) {
            return new Entry(Kind.TEXT, r, layer, text, 1F, false, false, false, false, null);
        }

        public static Entry of(Kind kind, Rect r, int layer) {
            return new Entry(
                    kind, r, layer, null, 1F, false, kind == Kind.BUTTON || kind == Kind.ROW, false, false, null);
        }

        public Entry meaning(boolean m) {
            return new Entry(kind, rect, layer, text, scale, m, action, ellipsized, brokenWord, key);
        }

        public Entry action(boolean a) {
            return new Entry(kind, rect, layer, text, scale, meaning, a, ellipsized, brokenWord, key);
        }

        public Entry scale(float s) {
            return new Entry(kind, rect, layer, text, s, meaning, action, ellipsized, brokenWord, key);
        }

        public Entry ellipsized(boolean e) {
            return new Entry(kind, rect, layer, text, scale, meaning, action, e, brokenWord, key);
        }

        public Entry brokenWord(boolean b) {
            return new Entry(kind, rect, layer, text, scale, meaning, action, ellipsized, b, key);
        }

        public Entry key(String k) {
            return new Entry(kind, rect, layer, text, scale, meaning, action, ellipsized, brokenWord, k);
        }

        boolean frame() {
            return kind == Kind.CONTAINER || kind == Kind.BUTTON || kind == Kind.ROW;
        }

        boolean content() {
            return kind == Kind.TEXT || kind == Kind.ICON;
        }
    }

    /** Нарушение: код, первый и (если есть) второй элемент, пояснение. */
    public record Violation(Code code, Entry a, Entry b, String detail) {
        public Severity severity() {
            return code.severity;
        }

        /** Строка отчёта: {@code P1 OVERLAP [x,y,w,h] "текст" ↔ [x,y,w,h] "текст" — пояснение}. */
        public String line() {
            StringBuilder sb = new StringBuilder();
            sb.append(severity()).append(' ').append(code).append(' ').append(describe(a));
            if (b != null) sb.append(" <-> ").append(describe(b));
            if (detail != null && !detail.isEmpty()) sb.append(" — ").append(detail);
            return sb.toString();
        }
    }

    /**
     * Проверить кадр экрана {@code screenW × screenH}. {@code margin} — поле экрана (1,5 %), в которое не заходят
     * кнопки, строки и контейнеры слоя 0; 0 — без проверки поля (HUD).
     */
    public static List<Violation> check(List<Entry> entries, int screenW, int screenH, int margin) {
        List<Violation> out = new ArrayList<>();
        int n = entries.size();
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            Rect r = e.rect();
            if (r.w() <= 0 || r.h() <= 0) continue;
            // экран и поле
            if (r.x() < 0 || r.y() < 0 || r.right() > screenW || r.bottom() > screenH) {
                out.add(new Violation(Code.OUT_OF_BOUNDS, e, null, "за краем окна " + screenW + "×" + screenH));
            } else if (margin > 0
                    && e.layer() == 0
                    && e.frame()
                    && (r.x() < margin
                            || r.y() < margin
                            || r.right() > screenW - margin
                            || r.bottom() > screenH - margin)) {
                out.add(new Violation(Code.OUT_OF_BOUNDS, e, null, "в поле экрана " + margin));
            }
            if (e.kind() == Kind.TEXT && e.scale() < 0.999F && !scaleNumber(e.text())) {
                out.add(new Violation(
                        Code.TINY_TEXT, e, null, "масштаб " + Math.round(e.scale() * 100) + "% от ×1 при GUI 2"));
            }
            if (e.brokenWord()) out.add(new Violation(Code.CLIP_WORD, e, null, "перенос посреди слова"));
            if (e.ellipsized() && e.meaning())
                out.add(new Violation(Code.ELLIPSIS_MEANING, e, null, "«…» на смысловом тексте"));
            // контейнер: ближайшая рамка того же слоя, которая пересекает элемент
            Entry parent = container(entries, i);
            if (parent != null && !contains(parent.rect(), r)) {
                Code c = e.kind() == Kind.TEXT ? Code.CLIP_TEXT : Code.OUT_OF_BOUNDS;
                out.add(new Violation(c, e, parent, "торчит из контейнера"));
            }
        }
        java.util.Set<Entry> covered = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) {
            Entry a = entries.get(i);
            for (int j = i + 1; j < n; j++) {
                Entry b = entries.get(j);
                if (!intersects(a.rect(), b.rect())) continue;
                if (a.layer() != b.layer()) {
                    Entry low = a.layer() < b.layer() ? a : b;
                    Entry high = low == a ? b : a;
                    // всплывающее (тост, подсказка, меню) на кнопке, строке, поле или причине отказа
                    if (low.action() && covered.add(low)) {
                        out.add(new Violation(Code.COVERED_ACTION, low, high, "всплывающее закрывает действие"));
                    }
                    continue;
                }
                if (same(a, b)) continue;
                if (a.kind() == Kind.MORE || b.kind() == Kind.MORE) {
                    Entry more = a.kind() == Kind.MORE ? a : b;
                    Entry other = more == a ? b : a;
                    if (other.kind() == Kind.ROW || other.kind() == Kind.TEXT || other.kind() == Kind.ICON) {
                        if (!(other.frame() && contains(other.rect(), more.rect())))
                            out.add(new Violation(Code.NO_RESERVE, more, other, "нет места под счётчик/прокрутку"));
                    }
                    continue;
                }
                // рамка целиком содержит другой элемент — это её содержимое (или вложенный блок), не наложение
                if (a.frame() && contains(a.rect(), b.rect())) continue;
                if (b.frame() && contains(b.rect(), a.rect())) continue;
                boolean contentPair = a.content() && b.content();
                boolean framePair = a.frame() && b.frame();
                boolean mixed = (a.content() && (b.kind() == Kind.BUTTON || b.kind() == Kind.ROW))
                        || (b.content() && (a.kind() == Kind.BUTTON || a.kind() == Kind.ROW));
                if (contentPair || framePair || mixed) out.add(new Violation(Code.OVERLAP, a, b, null));
            }
        }
        return out;
    }

    /**
     * Скачки между кадрами ({@link Code#JUMP}): элемент с ключом сменил ширину, и соседний элемент с ключом в той же
     * строке сдвинулся — значение толкает соседей (нет резерва ширины под максимум).
     */
    public static List<Violation> jumps(List<Entry> previous, List<Entry> current) {
        Map<String, Entry> prev = new HashMap<>();
        for (Entry e : previous) if (e.key() != null) prev.put(e.key(), e);
        List<Violation> out = new ArrayList<>();
        for (Entry e : current) {
            if (e.key() == null) continue;
            Entry p = prev.get(e.key());
            if (p == null || p.rect().w() == e.rect().w()) continue;
            for (Entry o : current) {
                if (o == e || o.key() == null) continue;
                Entry op = prev.get(o.key());
                if (op == null) continue;
                boolean sameRow = o.rect().y() < e.rect().bottom()
                        && e.rect().y() < o.rect().bottom();
                if (sameRow && op.rect().x() != o.rect().x()) {
                    out.add(new Violation(
                            Code.JUMP,
                            e,
                            o,
                            "ширина " + p.rect().w() + "→" + e.rect().w()));
                    break;
                }
            }
        }
        return out;
    }

    /** Перенос разорвал слово: строки, склеенные пробелом, не равны исходному тексту по словам. */
    public static boolean wordBroken(String original, List<String> lines) {
        if (original == null || lines == null || lines.size() <= 1) return false;
        String[] words = original.trim().split("\\s+");
        List<String> got = new ArrayList<>();
        for (String l : lines) {
            String t = l.endsWith(TextFit.ELLIPSIS) ? l.substring(0, l.length() - 1) : l;
            for (String w : t.trim().split("\\s+")) if (!w.isEmpty()) got.add(w);
        }
        // каждое слово строки должно быть целым словом исходника (последнее может быть обрезано «…» — это не перенос)
        int k = 0;
        for (int i = 0; i < got.size(); i++) {
            if (k >= words.length) return false;
            String w = got.get(i);
            if (w.equals(words[k])) {
                k++;
                continue;
            }
            boolean last = i == got.size() - 1 && lines.get(lines.size() - 1).endsWith(TextFit.ELLIPSIS);
            if (last && words[k].startsWith(w)) return false;
            return true;
        }
        return false;
    }

    /** Поле экрана для HUD (зоны HudZones стоят в 8 GUI-px от края) — у экранов поле 1,5 % (12–24). */
    public static final int HUD_MARGIN = 8;

    /**
     * Деление шкалы (компас: «330», «345», «30») — число до трёх цифр, мельче ×1 по замыслу и не считается текстом для
     * {@link Code#TINY_TEXT} (решение координатора 02.12). Слова и числа с единицами по-прежнему проверяются.
     */
    static boolean scaleNumber(String text) {
        if (text == null || text.isEmpty() || text.length() > 3) return false;
        for (int i = 0; i < text.length(); i++) if (!Character.isDigit(text.charAt(i))) return false;
        return true;
    }

    /** Сводка: число нарушений по тяжести. */
    public static Map<Severity, Integer> count(List<Violation> list) {
        Map<Severity, Integer> m = new HashMap<>();
        for (Severity s : Severity.values()) m.put(s, 0);
        for (Violation v : list) m.merge(v.severity(), 1, Integer::sum);
        return Collections.unmodifiableMap(m);
    }

    /** Есть нарушения, из-за которых экран не принимается (P1 или P2). */
    public static boolean failing(List<Violation> list) {
        for (Violation v : list) if (v.severity() != Severity.P3) return true;
        return false;
    }

    private static Entry container(List<Entry> entries, int self) {
        Entry e = entries.get(self);
        Entry best = null;
        long bestArea = Long.MAX_VALUE;
        for (int i = 0; i < entries.size(); i++) {
            if (i == self) continue;
            Entry c = entries.get(i);
            if (!c.frame() || c.layer() != e.layer()) continue;
            long area = (long) c.rect().w() * c.rect().h();
            long own = (long) e.rect().w() * e.rect().h();
            if (area <= own || !intersects(c.rect(), e.rect())) continue;
            // рамка-сосед (кнопка рядом с кнопкой) — не контейнер: контейнер должен покрывать хотя бы половину элемента
            if (overlapArea(c.rect(), e.rect()) * 2 < own) continue;
            if (area < bestArea) {
                best = c;
                bestArea = area;
            }
        }
        return best;
    }

    static boolean intersects(Rect a, Rect b) {
        return a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }

    static boolean contains(Rect outer, Rect inner) {
        return inner.x() >= outer.x()
                && inner.y() >= outer.y()
                && inner.right() <= outer.right()
                && inner.bottom() <= outer.bottom();
    }

    private static long overlapArea(Rect a, Rect b) {
        long w = Math.min(a.right(), b.right()) - Math.max(a.x(), b.x());
        long h = Math.min(a.bottom(), b.bottom()) - Math.max(a.y(), b.y());
        return w > 0 && h > 0 ? w * h : 0;
    }

    private static boolean same(Entry a, Entry b) {
        return a.kind() == b.kind()
                && a.rect().equals(b.rect())
                && (a.text() == null ? b.text() == null : a.text().equals(b.text()));
    }

    private static String describe(Entry e) {
        Rect r = e.rect();
        String t = e.text() == null
                ? ""
                : " \"" + (e.text().length() > 40 ? e.text().substring(0, 40) + "…" : e.text()) + "\"";
        return e.kind() + "[" + r.x() + "," + r.y() + "," + r.w() + "," + r.h() + "]"
                + (e.layer() != 0 ? "@" + e.layer() : "") + t;
    }
}
