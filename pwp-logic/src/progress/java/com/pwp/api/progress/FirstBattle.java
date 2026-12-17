package com.pwp.api.progress;

import com.pwp.api.progress.WeeklyQuests.MatchLine;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Задание новичка «Первый бой» (вместо недосягаемых для него недельных «30 убийств»): поднять товарища, захватить
 * точку, сыграть матч. Шаги — из счётчиков, которые сервер матча уже шлёт в записи матча ({@code revives} — подъём
 * бинтом или аптечкой, {@code captures}, длительность); передач в рацию игра не считает — третий шаг «сыграть матч»
 * (не короче {@link WeeklyQuests#MIN_MATCH_SECONDS}, как «сыгранный» матч заданий недели).
 *
 * <p>Новичок — сыграно меньше {@link #NEWBIE_MATCHES} матчей по статистике ({@code player_stats.matches_played}:
 * разминка и стрельбище туда не идут, {@link StatModes}). Пока новичок — задание видно и копит шаги (в зачёт —
 * все режимы, кроме стрельбища, как у заданий недели); выполнено — титул {@link #TITLE_ID} (строка
 * {@code CosmeticRules.EARNED}, выдаёт core один раз), без XP и Coins. Прогресс начисляет core при записи матча.
 *
 * <p>Хранение — таблица заданий недели ({@code weekly_quest_progress}) под постоянной «неделей» {@link #STORE_WEEK}:
 * у «Первого боя» нет недели, а заводить таблицу ради трёх флажков незачем.
 */
public final class FirstBattle {
    /** Задание видно и копится, пока сыграно меньше стольких матчей (статистика, без разминки). */
    public static final int NEWBIE_MATCHES = 5;

    /** Награда — титул «Первый бой» ({@code CosmeticRules.EARNED}, дорожка {@code FIRST_BATTLE}). */
    public static final String TITLE_ID = "title_first_battle";

    /** «Неделя» хранения в {@code weekly_quest_progress} (понедельник задолго до PWP — с неделями не пересечётся). */
    public static final LocalDate STORE_WEEK = LocalDate.of(2000, 1, 3);

    private FirstBattle() {}

    /** Шаг задания: id — {@code quest_id} хранения, ключ lang — {@code pwp_core.quest.first.<шаг>}. */
    public enum Step {
        REVIVE,
        CAPTURE,
        MATCH;

        public String id() {
            return "first_" + name().toLowerCase(Locale.ROOT);
        }

        public String langKey() {
            return "pwp_core.quest.first." + name().toLowerCase(Locale.ROOT);
        }

        public static Step byId(String id) {
            for (Step s : values()) if (s.id().equalsIgnoreCase(id == null ? "" : id.trim())) return s;
            return null;
        }
    }

    /** Изменение шага за матч. */
    public record Update(Step step, boolean before, boolean after) {
        public boolean changed() {
            return before != after;
        }
    }

    /** Новичок: задание ещё видно и копится. */
    public static boolean newbie(int matchesPlayed) {
        return matchesPlayed < NEWBIE_MATCHES;
    }

    /** Шаг засчитан этим матчем (стрельбище — нет). */
    public static boolean gain(Step s, MatchLine m) {
        if (m == null || !WeeklyQuests.counts(m.mode())) return false;
        return switch (s) {
            case REVIVE -> m.revives() > 0;
            case CAPTURE -> m.captures() > 0;
            case MATCH -> m.durationSec() >= WeeklyQuests.MIN_MATCH_SECONDS;
        };
    }

    /** Шаг уже выполнен по сохранённому прогрессу ({@link Step#id} → 0/1; нет записи — нет). */
    public static boolean has(Map<String, Integer> progress, Step s) {
        return progress != null && progress.getOrDefault(s.id(), 0) > 0;
    }

    /** Все шаги выполнены. */
    public static boolean done(Map<String, Integer> progress) {
        for (Step s : Step.values()) if (!has(progress, s)) return false;
        return true;
    }

    /** Применить матч: выполненный шаг остаётся выполненным. */
    public static List<Update> apply(Map<String, Integer> progress, MatchLine m) {
        List<Update> out = new ArrayList<>(Step.values().length);
        for (Step s : Step.values()) {
            boolean before = has(progress, s);
            out.add(new Update(s, before, before || gain(s, m)));
        }
        return out;
    }

    /** Задание выполнено именно этим матчем (выдать титул один раз). */
    public static boolean justDone(List<Update> updates) {
        boolean wasDone = true;
        boolean nowDone = true;
        for (Update u : updates) {
            wasDone &= u.before();
            nowDone &= u.after();
        }
        return !wasDone && nowDone && updates.size() == Step.values().length;
    }
}
