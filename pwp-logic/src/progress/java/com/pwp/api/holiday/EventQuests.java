package com.pwp.api.holiday;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Задания праздничного события ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.4): список из config события, идут рядом с
 * заданиями недели. Задание дня ({@code day} задан) засчитывает только матчи этого дня МСК. Награда — валюта и/или
 * вещь (её выдаёт {@code CosmeticAwards.grantQuestReward}). Прогресс core хранит в {@code weekly_quest_progress} с
 * {@code week_start} = началом события и id с префиксом {@link #ID_PREFIX}.
 */
public final class EventQuests {
    public static final String ID_PREFIX = "ev_";
    public static final int MAX_ID = 24;

    private EventQuests() {}

    /** Счётчик задания; ключ lang {@code pwp_core.quest.<id>} ({@code %s} — цель). */
    public enum Kind {
        MATCHES,
        KILLS,
        CAPTURES,
        REVIVES,
        LOGISTICS,
        FOBS,
        DEFENDS,
        TRANSPORTS,
        SUPPLIES;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Kind byId(String id) {
            if (id == null) return null;
            for (Kind k : values()) if (k.id().equalsIgnoreCase(id.trim())) return k;
            return null;
        }
    }

    /** Задание: id (с префиксом), вид, цель, награда, день (null — всё событие). */
    public record Quest(String id, Kind kind, int target, int rewardTokens, String rewardSkinId, LocalDate day) {}

    /** Счётчики матча, нужные заданиям (кроме тех, что уже есть в {@link EventTokens.Line}). */
    public record Match(EventTokens.Line line, int kills, int captures, int logisticsPoints, LocalDate day) {}

    /** Изменение задания за матч. */
    public record Update(Quest quest, int before, int after, boolean justDone) {}

    /** id задания для хранения: префикс + свой id, обрезка до {@link #MAX_ID}, только {@code [a-z0-9_]}. */
    public static String storageId(String raw) {
        String s = raw == null
                ? ""
                : raw.toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", "_").replaceAll("[^a-z0-9_]", "");
        if (!s.startsWith(ID_PREFIX)) s = ID_PREFIX + s;
        return s.length() > MAX_ID ? s.substring(0, MAX_ID) : s;
    }

    /** Прирост задания вида {@code k} за матч (0 — матч не в зачёт или задание другого дня). */
    public static int gain(Quest q, Match m) {
        EventTokens.Line l = m.line();
        String mode = l.mode() == null ? "" : l.mode().trim().toLowerCase(Locale.ROOT);
        if (mode.equals("training")) return 0;
        if (q.day() != null && !q.day().equals(m.day())) return 0;
        int v =
                switch (q.kind()) {
                    case MATCHES -> l.durationSec() >= EventTokens.MIN_MATCH_SECONDS ? 1 : 0;
                    case KILLS -> m.kills();
                    case CAPTURES -> m.captures();
                    case REVIVES -> l.revives();
                    case LOGISTICS -> m.logisticsPoints();
                    case FOBS -> l.fobsBuilt();
                    case DEFENDS -> l.defends();
                    case TRANSPORTS -> l.transports();
                    case SUPPLIES -> l.supplyUnits();
                };
        return Math.max(0, v);
    }

    /** Применить матч: прогресс не выше цели, выполненное не меняется, награда — один раз ({@code justDone}). */
    public static List<Update> apply(List<Quest> quests, Map<String, Integer> progress, Match m) {
        List<Update> out = new ArrayList<>(quests.size());
        for (Quest q : quests) {
            int before = Math.max(0, Math.min(q.target(), progress.getOrDefault(q.id(), 0)));
            int after = before >= q.target() ? before : Math.min(q.target(), before + gain(q, m));
            out.add(new Update(q, before, after, before < q.target() && after >= q.target()));
        }
        return out;
    }
}
