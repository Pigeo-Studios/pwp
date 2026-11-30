package com.pwp.api.progress;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Задания недели (этап 6 беты «Возвращаемость»). Три задания, одинаковые всем: так проще объяснить («у всех одни
 * задания») и нечего хранить, кроме прогресса. Неделя — с понедельника 00:00 по Москве ({@link #ZONE}).
 *
 * <ul>
 *   <li>всегда — «Сыграть {@value #MATCHES_TARGET} матчей» (матч не короче {@link #MIN_MATCH_SECONDS});
 *   <li>бой — по очереди недель: убийства или захваты;
 *   <li>командная работа — по очереди недель: подъёмы или логистика (очки подвоза и стройки {@code ScoreRules}:
 *       в «Разминке» нет грузовиков, но лопата есть — задание выполнимо в любом режиме).
 * </ul>
 *
 * Прогресс начисляет core при записи итогов матча (не клиент и не сервер матча): сервер матча шлёт счётчики, core
 * применяет {@link #apply}. Стрельбище ({@code training}) не в зачёт: там всё бесплатно и без лимитов. Разминка в
 * зачёт: на бете 4–5 игроков играют именно её (XP за неё тоже идёт).
 *
 * <p>Награда за задание — {@link #REWARD_XP} XP и {@link #REWARD_COINS} Coins, один раз (когда прогресс дошёл до
 * цели).
 */
public final class WeeklyQuests {
    public static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    public static final int MATCHES_TARGET = 5;
    public static final int KILLS_TARGET = 30;
    public static final int CAPTURES_TARGET = 6;
    public static final int REVIVES_TARGET = 10;
    /** Очки логистики (подвоз + стройка): 2 полных грузовика или ~3,5 мин работы лопатой. */
    public static final int LOGISTICS_TARGET = 40;

    /** Матч короче — не «сыгранный» (разминка, прерванная через минуту, не считается). */
    public static final int MIN_MATCH_SECONDS = 5 * 60;

    public static final int REWARD_XP = 500;
    public static final int REWARD_COINS = 100;

    /** Отсчёт недель для чередования заданий: понедельник 05.01.2026. */
    static final LocalDate EPOCH_MONDAY = LocalDate.of(2026, 1, 5);

    private WeeklyQuests() {}

    /** Вид задания: счётчик матча и ключ lang {@code pwp_core.quest.<id>} ({@code %s} — цель). */
    public enum Kind {
        MATCHES,
        KILLS,
        CAPTURES,
        REVIVES,
        LOGISTICS;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String langKey() {
            return "pwp_core.quest." + id();
        }

        public static Kind byId(String id) {
            for (Kind k : values()) if (k.id().equalsIgnoreCase(id == null ? "" : id.trim())) return k;
            return null;
        }
    }

    /** Задание недели; {@code id} уникален в неделе (= {@link Kind#id}). */
    public record Quest(String id, Kind kind, int target, int rewardXp, int rewardCoins) {}

    /**
     * Счётчики игрока за матч, которые идут в зачёт. {@code kills} — убийства врагов (и техникой),
     * {@code logisticsPoints} — очки подвоза и стройки по {@code ScoreRules} (считает сервер матча).
     */
    public record MatchLine(int kills, int captures, int revives, int logisticsPoints, int durationSec, String mode) {}

    /** Изменение задания за матч: {@code justDone} — дошло до цели этим матчем (выдать награду один раз). */
    public record Update(Quest quest, int before, int after, boolean justDone) {
        public boolean done() {
            return after >= quest.target();
        }
    }

    /** Понедельник недели (по Москве), в которую попадает момент {@code epochMs}. */
    public static LocalDate weekStart(long epochMs) {
        LocalDate day = Instant.ofEpochMilli(epochMs).atZone(ZONE).toLocalDate();
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Конец недели — следующий понедельник 00:00 МСК, epoch ms. */
    public static long weekEndsAt(LocalDate weekStart) {
        return weekStart.plusWeeks(1).atStartOfDay(ZONE).toInstant().toEpochMilli();
    }

    /** Номер недели от {@link #EPOCH_MONDAY} (для чередования; до него — отрицательный, по модулю тоже чередуется). */
    static long weekIndex(LocalDate weekStart) {
        return ChronoUnit.WEEKS.between(EPOCH_MONDAY, weekStart);
    }

    /** Три задания недели (одинаковые всем). */
    public static List<Quest> forWeek(LocalDate weekStart) {
        long w = weekIndex(weekStart);
        boolean even = Math.floorMod(w, 2) == 0;
        boolean evenPair = Math.floorMod(Math.floorDiv(w, 2), 2) == 0;
        List<Quest> out = new ArrayList<>(3);
        out.add(quest(Kind.MATCHES, MATCHES_TARGET));
        out.add(even ? quest(Kind.KILLS, KILLS_TARGET) : quest(Kind.CAPTURES, CAPTURES_TARGET));
        out.add(evenPair ? quest(Kind.REVIVES, REVIVES_TARGET) : quest(Kind.LOGISTICS, LOGISTICS_TARGET));
        return out;
    }

    private static Quest quest(Kind k, int target) {
        return new Quest(k.id(), k, target, REWARD_XP, REWARD_COINS);
    }

    /** Матч этого режима идёт в зачёт заданий (стрельбище — нет). */
    public static boolean counts(String mode) {
        return mode == null || !mode.trim().equalsIgnoreCase("training");
    }

    /** Прирост задания вида {@code k} за матч {@code m} (не меньше 0). */
    public static int gain(Kind k, MatchLine m) {
        if (!counts(m.mode())) return 0;
        int v =
                switch (k) {
                    case MATCHES -> m.durationSec() >= MIN_MATCH_SECONDS ? 1 : 0;
                    case KILLS -> m.kills();
                    case CAPTURES -> m.captures();
                    case REVIVES -> m.revives();
                    case LOGISTICS -> m.logisticsPoints();
                };
        return Math.max(0, v);
    }

    /**
     * Применить матч к прогрессу недели. {@code progress} — текущий прогресс по id задания (нет записи — 0).
     * Прогресс не растёт выше цели; выполненное задание не меняется и награду повторно не даёт.
     */
    public static List<Update> apply(List<Quest> quests, Map<String, Integer> progress, MatchLine m) {
        List<Update> out = new ArrayList<>(quests.size());
        for (Quest q : quests) {
            int before = Math.max(0, Math.min(q.target(), progress.getOrDefault(q.id(), 0)));
            int after = before >= q.target() ? before : Math.min(q.target(), before + gain(q.kind(), m));
            out.add(new Update(q, before, after, before < q.target() && after >= q.target()));
        }
        return out;
    }
}
