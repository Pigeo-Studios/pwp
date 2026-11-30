package com.pigeostudios.pwp.warfare.build;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Учёт работы лопатой для очков стройки (этап 4 ROADMAP). Работа копится по постройке ({@link #work}) и засчитывается
 * только когда постройку достроили ({@link #complete}); разобрали свою — засчитанное снимается ({@link #revoke}), так
 * что «построил-разобрал» очков не приносит. Разбор врагом не снимает: постройка честно стояла.
 *
 * @param <K> ключ постройки (позиция блока или сущность установки)
 */
public final class BuildLedger<K> {
    private final Map<K, Map<String, Integer>> pending = new HashMap<>();
    private final Map<K, Map<String, Integer>> credited = new HashMap<>();

    /** Игрок {@code player} проработал {@code ticks} тиков на недостроенной постройке {@code key}. */
    public void work(K key, String player, int ticks) {
        if (key == null || player == null || ticks <= 0) return;
        pending.computeIfAbsent(key, k -> new HashMap<>()).merge(player, ticks, Integer::sum);
    }

    /** Постройку достроили: вся накопленная работа засчитана (вернётся игрокам). Повторный вызов — пусто. */
    public Map<String, Integer> complete(K key) {
        Map<String, Integer> done = pending.remove(key);
        if (done == null || done.isEmpty()) return Collections.emptyMap();
        Map<String, Integer> c = credited.computeIfAbsent(key, k -> new HashMap<>());
        done.forEach((p, t) -> c.merge(p, t, Integer::sum));
        return done;
    }

    /** Достроенная постройка стала другой сущностью (блок → установка SBW): засчитанное переезжает на новый ключ. */
    public void rekey(K from, K to) {
        Map<String, Integer> c = credited.remove(from);
        if (c != null) credited.computeIfAbsent(to, k -> new HashMap<>()).putAll(c);
    }

    /** Свою постройку разобрали: засчитанное за неё снимается (вернётся игрокам со знаком минус). */
    public Map<String, Integer> revoke(K key) {
        pending.remove(key);
        Map<String, Integer> c = credited.remove(key);
        return c == null ? Collections.emptyMap() : c;
    }

    /** Каркас пропал недостроенным (подкоп врага, конец матча): работа не засчитывается. */
    public void drop(K key) {
        pending.remove(key);
    }

    public int pendingCount() {
        return pending.size();
    }

    public void clear() {
        pending.clear();
        credited.clear();
    }
}
