package com.pwp.api.lobby;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Очередь в полный матч (этап 10 ROADMAP). Игроки с приоритетом (модераторы и выше — резервные слоты) идут
 * вперёд остальных, внутри группы — по времени входа. Позиция считается от 1. Время — мс вызывающего.
 *
 * <p>Пати ({@code docs/SOCIAL_PLAN.md} §1.4) — одна запись размера N: её пускают, только когда свободно ≥ N общих
 * мест, а обычные игроки за ней ждут (не обгоняют, иначе пати не дождётся никогда). Приоритетные за ней берут
 * только резерв.
 */
public final class JoinQueue {

    private record Entry(boolean priority, long since, int size) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** Встать в очередь (повторно — позиция сохраняется, приоритет обновляется). Возвращает позицию. */
    public synchronized int join(String id, boolean priority, long nowMs) {
        return join(id, priority, nowMs, 1);
    }

    /** Встать записью из {@code size} мест (пати); повторно — место и время сохраняются, размер обновляется. */
    public synchronized int join(String id, boolean priority, long nowMs, int size) {
        Entry e = entries.get(id);
        entries.put(id, new Entry(priority, e == null ? nowMs : e.since, Math.max(1, size)));
        return position(id);
    }

    /** Размер записи (0 — нет в очереди). */
    public synchronized int sizeOf(String id) {
        Entry e = entries.get(id);
        return e == null ? 0 : e.size;
    }

    /**
     * Разбить запись-группу на одиночные записи {@code ids} с тем же временем входа («По одному»): места в очереди
     * не теряются. Возвращает false, если записи нет.
     */
    public synchronized boolean split(String groupId, List<String> ids) {
        Entry e = entries.remove(groupId);
        if (e == null) return false;
        for (String id : ids) entries.putIfAbsent(id, new Entry(e.priority, e.since, 1));
        return true;
    }

    /** Все записи (копия, по порядку очереди). */
    public synchronized List<String> ids() {
        return ordered();
    }

    /** Мест, которые займут все записи очереди (с учётом групп). */
    public synchronized int seats() {
        int n = 0;
        for (Entry e : entries.values()) n += e.size;
        return n;
    }

    public synchronized boolean leave(String id) {
        return entries.remove(id) != null;
    }

    public synchronized boolean contains(String id) {
        return entries.containsKey(id);
    }

    public synchronized int size() {
        return entries.size();
    }

    /** Позиция (1…), 0 — не в очереди. */
    public synchronized int position(String id) {
        int i = 1;
        for (String k : ordered()) {
            if (k.equals(id)) return i;
            i++;
        }
        return 0;
    }

    /**
     * Свободно {@code publicFree} обычных слотов и {@code reservedFree} резервных: кого пустить. Пущенные
     * из очереди удаляются. Приоритетные сначала занимают резерв, потом общие слоты.
     */
    public synchronized List<String> admit(int publicFree, int reservedFree) {
        List<String> out = new ArrayList<>();
        int pub = Math.max(0, publicFree);
        int res = Math.max(0, reservedFree);
        // запись, которой не хватило общих мест, держит очередь: обычные за ней не обгоняют
        boolean blocked = false;
        for (String k : ordered()) {
            Entry e = entries.get(k);
            if (e.priority && e.size == 1 && res > 0) {
                res--;
                out.add(k);
            } else if (!blocked && pub >= e.size) {
                pub -= e.size;
                out.add(k);
            } else {
                blocked = true;
            }
        }
        out.forEach(entries::remove);
        return out;
    }

    /** Убрать стоящих дольше {@code maxWaitMs}; вернуть их. */
    public synchronized List<String> expire(long nowMs, long maxWaitMs) {
        List<String> out = new ArrayList<>();
        entries.forEach((k, e) -> {
            if (nowMs - e.since > maxWaitMs) out.add(k);
        });
        out.forEach(entries::remove);
        return out;
    }

    private List<String> ordered() {
        List<String> prio = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        // LinkedHashMap хранит порядок первого входа; since не меняется при повторном join
        entries.entrySet().stream()
                .sorted((a, b) -> Long.compare(a.getValue().since, b.getValue().since))
                .forEach(e -> (e.getValue().priority ? prio : rest).add(e.getKey()));
        prio.addAll(rest);
        return prio;
    }
}
