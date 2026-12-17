package com.pwp.api.chat;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Одна строка — один показ, когда своё сообщение приходит двумя путями: ответом core на отправку (сервер показывает
 * сразу) и лентой core (опрос раз в несколько секунд). Кто из них пришёл первым — неважно: второй строку не
 * показывает. Без изменения протокола core — по id сообщения, который знают оба пути.
 *
 * <p>Обе стороны вызываются на одном потоке сервера; методы всё равно синхронизированы. Память ограничена:
 * старые id вытесняются ({@link #CAP} на сторону) — гонка длится секунды, этого с запасом.
 */
public final class EchoDedupe {
    static final int CAP = 512;

    /** id, показанные ответом на отправку (лента их пропустит). */
    private final Set<Long> own = new LinkedHashSet<>();
    /** id, уже пришедшие лентой (поздний ответ на отправку их не покажет). */
    private final Set<Long> feed = new LinkedHashSet<>();

    /** Ответ core на свою отправку: true — показать строку (лента её ещё не показывала). */
    public synchronized boolean claimOwn(long id) {
        if (feed.remove(id)) return false;
        add(own, id);
        return true;
    }

    /** Строка ленты: true — показать (её не показал ответ на отправку). */
    public synchronized boolean claimFeed(long id) {
        if (own.remove(id)) return false;
        add(feed, id);
        return true;
    }

    /** Забыть всё (никого онлайн — лента начнётся заново). */
    public synchronized void clear() {
        own.clear();
        feed.clear();
    }

    synchronized int size() {
        return own.size() + feed.size();
    }

    private static void add(Set<Long> set, long id) {
        set.remove(id);
        set.add(id);
        if (set.size() > CAP) {
            var it = set.iterator();
            it.next();
            it.remove();
        }
    }
}
