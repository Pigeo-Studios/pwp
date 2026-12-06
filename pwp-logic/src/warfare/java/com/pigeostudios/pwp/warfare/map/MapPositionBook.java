package com.pigeostudios.pwp.warfare.map;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Книга «что уже знает зритель» для меток карты: на сервере — одна на ключ видимости (BLUE, RED, наблюдатели), на
 * клиенте — её зеркало.
 *
 * <p>Сервер: {@link #diff} отдаёт только записи, сдвинувшиеся от последней отправленной на {@link MapSync#MOVE_UNITS}
 * или повернувшиеся на {@link MapSync#YAW_STEPS} (новые — абсолютно, прочие — разностью в целых единицах), и
 * запоминает отправленное. Клиент: {@link #apply} складывает те же целые и получает ровно то же состояние, что у
 * сервера. TCP ничего не теряет, поэтому полный снимок ({@link #snapshot}) нужен только новому зрителю и при смене
 * ростера ({@link #offerRoster}). Ушедшую запись разность не убирает: игроков убирает ростер со снимком, технику —
 * список машин в {@code SyncGameData}.
 */
public final class MapPositionBook {
    /** Позиция записи: координаты в единицах {@link MapSync#unit}, угол-байт, флаги ({@link MapSync#FLAG_DOWNED}). */
    public record Pos(int x, int z, int yaw, int flags) {}

    /** Изменение записи: {@code absolute} — x/z абсолютные, иначе разность с прошлой отправленной. */
    public record Change(int id, boolean absolute, int x, int z, int yaw, int flags) {}

    private final Map<Integer, Pos> sent = new LinkedHashMap<>();
    private List<?> roster = List.of();
    private int rosterVersion;

    /**
     * Сервер: изменения к текущему состоянию {@code now} (id → позиция). Записи, которых нет в {@code now}, забываются:
     * вернутся — уйдут абсолютно.
     */
    public List<Change> diff(Map<Integer, Pos> now) {
        sent.keySet().retainAll(now.keySet());
        List<Change> out = new ArrayList<>();
        for (Map.Entry<Integer, Pos> e : now.entrySet()) {
            int id = e.getKey();
            Pos cur = e.getValue();
            Pos prev = sent.get(id);
            if (prev == null) {
                out.add(new Change(id, true, cur.x, cur.z, cur.yaw, cur.flags));
                sent.put(id, cur);
            } else if (moved(prev, cur)) {
                out.add(new Change(id, false, cur.x - prev.x, cur.z - prev.z, cur.yaw, cur.flags));
                sent.put(id, cur);
            }
        }
        return out;
    }

    /** Стоит ли слать запись: сдвиг, поворот или флаги. */
    public static boolean moved(Pos prev, Pos cur) {
        return Math.abs(cur.x - prev.x) >= MapSync.MOVE_UNITS
                || Math.abs(cur.z - prev.z) >= MapSync.MOVE_UNITS
                || MapSync.yawDelta(cur.yaw, prev.yaw) >= MapSync.YAW_STEPS
                || cur.flags != prev.flags;
    }

    /** Всё, что знает книга, абсолютно — для нового зрителя (после {@link #diff} этого тика). */
    public List<Change> snapshot() {
        List<Change> out = new ArrayList<>(sent.size());
        for (Map.Entry<Integer, Pos> e : sent.entrySet()) {
            Pos p = e.getValue();
            out.add(new Change(e.getKey(), true, p.x, p.z, p.yaw, p.flags));
        }
        return out;
    }

    /**
     * Клиент: применить изменение; null — разность к записи, которой нет (так не бывает при порядке TCP; запись
     * пропускается до ближайшего снимка).
     */
    public Pos apply(Change c) {
        Pos p;
        if (c.absolute) {
            p = new Pos(c.x, c.z, c.yaw, c.flags);
        } else {
            Pos prev = sent.get(c.id);
            if (prev == null) return null;
            p = new Pos(prev.x + c.x, prev.z + c.z, c.yaw, c.flags);
        }
        sent.put(c.id, p);
        return p;
    }

    /** Клиент: полный снимок — забыть всё и применить его. Возвращает id снимка. */
    public Set<Integer> applySnapshot(List<Change> snapshot) {
        sent.clear();
        Set<Integer> ids = new HashSet<>();
        for (Change c : snapshot) {
            if (apply(c) != null) ids.add(c.id);
        }
        return ids;
    }

    public Pos get(int id) {
        return sent.get(id);
    }

    public Map<Integer, Pos> view() {
        return java.util.Collections.unmodifiableMap(sent);
    }

    public void clear() {
        sent.clear();
        roster = List.of();
    }

    /**
     * Сервер: новый ростер ключа (записи с equals по значению). Изменился — версия растёт, и каждый зритель ключа получит
     * ростер с полным снимком вместо разности.
     */
    public boolean offerRoster(List<?> entries) {
        if (Objects.equals(entries, roster)) return false;
        roster = List.copyOf(entries);
        rosterVersion++;
        return true;
    }

    public int rosterVersion() {
        return rosterVersion;
    }
}
