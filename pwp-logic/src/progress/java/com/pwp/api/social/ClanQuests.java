package com.pwp.api.social;

import com.pwp.api.progress.WeeklyQuests;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Задания клана недели ({@code docs/SOCIAL_PLAN.md} §6.3): три общие цели из пула, неделя — как у заданий игрока
 * ({@link WeeklyQuests#weekStart}, МСК). Цель растёт с размером клана (на каждые 5 бойцов), награда — опыт клана
 * {@link ClanLevels#QUEST_XP}. Прогресс начисляет core при записи матча; стрельбище и разминка не в зачёт (их нет в
 * статистике — {@code StatModes}).
 */
public final class ClanQuests {
    private ClanQuests() {}

    /** Вид задания; ключ lang {@code pwp_core.clan.quest.<id>} ({@code %s} — цель). */
    public enum Kind {
        /** Победы, где в одной команде было ≥ 2 бойца клана (одна на матч). */
        WINS_TOGETHER(3),
        /** Матчи, где в одном отряде было ≥ 2 бойца клана (один на матч). */
        SQUAD_MATCHES(6),
        KILLS(120),
        REVIVES(40),
        CAPTURES(15),
        VEHICLES(8);

        /** Цель на каждые 5 бойцов клана. */
        public final int perFive;

        Kind(int perFive) {
            this.perFive = perFive;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String langKey() {
            return "pwp_core.clan.quest." + id();
        }

        public static Kind byId(String id) {
            for (Kind k : values()) if (k.id().equalsIgnoreCase(id == null ? "" : id.trim())) return k;
            return null;
        }
    }

    public record Quest(Kind kind, int target) {
        public String id() {
            return kind.id();
        }
    }

    /** Вклад бойца клана за матч (только засчитанные режимы). */
    public record Line(int kills, int revives, int captures, int vehicleKills) {}

    /**
     * Что клан сделал за матч: {@code wonTogether} — победа с ≥ 2 бойцами в одной команде, {@code squadTogether} — ≥ 2
     * в одном отряде, {@code lines} — вклад каждого бойца клана в этом матче.
     */
    public record ClanMatch(boolean wonTogether, boolean squadTogether, List<Line> lines) {}

    public record Update(Quest quest, int before, int after, boolean justDone) {}

    static final LocalDate EPOCH_MONDAY = LocalDate.of(2026, 1, 5);

    /** Множитель цели: 1 на 1–5 бойцов, 2 на 6–10, … (не больше 6). */
    public static int scale(int members) {
        return Math.max(1, Math.min(6, (Math.max(1, members) + 4) / 5));
    }

    /**
     * Три разных задания недели для клана: сдвиг по номеру недели и id клана — у разных кланов разные наборы, у клана
     * они меняются каждую неделю.
     */
    public static List<Quest> forWeek(LocalDate weekStart, long clanId, int members) {
        List<Kind> all = new ArrayList<>(List.of(Kind.values()));
        long w = ChronoUnit.WEEKS.between(EPOCH_MONDAY, weekStart);
        // java.util.Random детерминирован по спецификации: один и тот же набор у core и мода
        java.util.Random rnd = new java.util.Random(w * 1_000_003L + clanId);
        java.util.Collections.shuffle(all, rnd);
        int s = scale(members);
        List<Quest> out = new ArrayList<>(3);
        for (int i = 0; i < 3; i++) out.add(new Quest(all.get(i), all.get(i).perFive * s));
        return out;
    }

    /** Прирост задания за матч клана. */
    public static int gain(Kind k, ClanMatch m) {
        int v = 0;
        switch (k) {
            case WINS_TOGETHER -> v = m.wonTogether() ? 1 : 0;
            case SQUAD_MATCHES -> v = m.squadTogether() ? 1 : 0;
            case KILLS -> {
                for (Line l : m.lines()) v += Math.max(0, l.kills());
            }
            case REVIVES -> {
                for (Line l : m.lines()) v += Math.max(0, l.revives());
            }
            case CAPTURES -> {
                for (Line l : m.lines()) v += Math.max(0, l.captures());
            }
            case VEHICLES -> {
                for (Line l : m.lines()) v += Math.max(0, l.vehicleKills());
            }
        }
        return v;
    }

    /** Применить матч: прогресс не выше цели, выполненное не меняется, {@code justDone} — один раз. */
    public static List<Update> apply(List<Quest> quests, Map<String, Integer> progress, ClanMatch m) {
        List<Update> out = new ArrayList<>(quests.size());
        for (Quest q : quests) {
            int before = Math.max(0, Math.min(q.target(), progress.getOrDefault(q.id(), 0)));
            int after = before >= q.target() ? before : Math.min(q.target(), before + gain(q.kind(), m));
            out.add(new Update(q, before, after, before < q.target() && after >= q.target()));
        }
        return out;
    }
}
