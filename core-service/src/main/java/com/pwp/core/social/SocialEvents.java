package com.pwp.core.social;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Лента событий сообщества в памяти core ({@code docs/SOCIAL_PLAN.md} §6.2): «друг в сети», «заявка в друзья», «заявку
 * приняли». Серверы опрашивают её вместе с ЛС ({@code /api/v1/social/feed}) и показывают своим онлайн-игрокам тосты.
 * Хранится последняя тысяча событий; перезапуск core ленту обнуляет (тосты — не история).
 */
public final class SocialEvents {
    private static final int KEEP = 1000;

    /**
     * Событие: {@code kind} — online / request / accepted; {@code actor} — кто (uuid и ник); {@code target} — кому
     * (uuid) или null — всем друзьям актора.
     */
    public record Event(long id, String kind, String actor, String actorName, String target, long at) {}

    private static final Deque<Event> EVENTS = new ArrayDeque<>();
    private static long nextId = 1;

    private SocialEvents() {}

    public static synchronized long online(String actor, String name, long now) {
        return add("online", actor, name, null, now);
    }

    public static synchronized long direct(String kind, String actor, String name, String target, long now) {
        return add(kind, actor, name, target, now);
    }

    private static long add(String kind, String actor, String name, String target, long now) {
        Event e = new Event(nextId++, kind, actor, name == null ? "" : name, target, now);
        EVENTS.addLast(e);
        while (EVENTS.size() > KEEP) EVENTS.removeFirst();
        return e.id();
    }

    public static synchronized long last() {
        return nextId - 1;
    }

    /** События после id (по порядку), не больше {@code limit}. */
    public static synchronized List<Event> after(long id, int limit) {
        List<Event> out = new ArrayList<>();
        for (Event e : EVENTS) {
            if (e.id() <= id) continue;
            out.add(e);
            if (out.size() >= limit) break;
        }
        return out;
    }
}
