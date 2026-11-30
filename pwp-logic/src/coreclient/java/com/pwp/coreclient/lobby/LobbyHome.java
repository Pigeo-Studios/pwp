package com.pwp.coreclient.lobby;

/**
 * Главная вкладка лобби: что сейчас происходит и какое одно действие предложить игроку. Раньше первая вкладка
 * («Игра») показывала только список матчей — во время сбора игроков и голосования там было «Нет активных матчей»,
 * а что делать дальше, видно было лишь мелкой строкой в подвале.
 *
 * <p>Путь матча — {@link Step}: игроки → карта → режим → фракции → бой; {@link #step} — текущий шаг для полосы шагов.
 * Номера фаз и состояний подготовки совпадают с {@code LobbyStatePacket.PHASE_*}/{@code PREP_*}.
 */
public final class LobbyHome {
    private LobbyHome() {}

    public static final int PHASE_IDLE = 0;
    public static final int PHASE_MAP_VOTE = 1;
    public static final int PHASE_MODE_VOTE = 2;
    public static final int PHASE_FACTION_VOTE = 3;
    public static final int PHASE_MATCH_STARTING = 4;
    public static final int PHASE_MATCH_PLAYING = 5;

    public static final int PREP_FAILED = 5;

    /** Шаги пути к бою (полоса шагов на главной). */
    public enum Step {
        PLAYERS,
        MAP,
        MODE,
        FACTIONS,
        BATTLE
    }

    /** Что показать крупно. */
    public enum Hero {
        /** Ждём игроков до автостарта голосования. */
        WAITING_PLAYERS,
        /** Игроков хватает — голосование вот-вот начнётся (или стартует админ). */
        READY,
        /** Идёт голосование, игрок ещё не голосовал. */
        VOTE_NOW,
        /** Идёт голосование, голос отдан — ждём остальных. */
        VOTED,
        /** Матч готовится (сервер запускается/переносит игроков). */
        STARTING,
        /** Матч идёт, можно войти. */
        JOIN,
        /** Матч идёт, войти нельзя (полон/закрыт). */
        MATCH_CLOSED,
        /** Подготовка сервера сорвалась. */
        FAILED
    }

    /** Действие главной кнопки. */
    public enum Action {
        NONE,
        /** Перейти на вкладку голосования. */
        VOTE,
        /** Войти в матч. */
        JOIN
    }

    /** Итог: что показать и что предложить. */
    public record View(Hero hero, Step step, Action action) {}

    /**
     * @param phase фаза лобби
     * @param prepState состояние подготовки матч-сервера
     * @param voted игрок уже голосовал в текущей фазе
     * @param online игроков в лобби
     * @param minPlayers нужно для автостарта (0 — неизвестно)
     * @param canJoin в идущий матч можно войти
     */
    public static View of(int phase, int prepState, boolean voted, int online, int minPlayers, boolean canJoin) {
        if (prepState == PREP_FAILED && phase != PHASE_MATCH_PLAYING) {
            return new View(Hero.FAILED, stepOf(phase), Action.NONE);
        }
        return switch (phase) {
            case PHASE_MAP_VOTE, PHASE_MODE_VOTE, PHASE_FACTION_VOTE -> new View(
                    voted ? Hero.VOTED : Hero.VOTE_NOW, stepOf(phase), Action.VOTE);
            case PHASE_MATCH_STARTING -> new View(Hero.STARTING, Step.BATTLE, canJoin ? Action.JOIN : Action.NONE);
            case PHASE_MATCH_PLAYING -> canJoin
                    ? new View(Hero.JOIN, Step.BATTLE, Action.JOIN)
                    : new View(Hero.MATCH_CLOSED, Step.BATTLE, Action.NONE);
            default -> minPlayers > 0 && online < minPlayers
                    ? new View(Hero.WAITING_PLAYERS, Step.PLAYERS, Action.NONE)
                    : new View(Hero.READY, Step.PLAYERS, Action.NONE);
        };
    }

    /** Шаг пути по фазе. */
    public static Step stepOf(int phase) {
        return switch (phase) {
            case PHASE_MAP_VOTE -> Step.MAP;
            case PHASE_MODE_VOTE -> Step.MODE;
            case PHASE_FACTION_VOTE -> Step.FACTIONS;
            case PHASE_MATCH_STARTING, PHASE_MATCH_PLAYING -> Step.BATTLE;
            default -> Step.PLAYERS;
        };
    }

    /** Цель сбора игроков на главной лобби: чего ждём и сколько ещё нужно. */
    public enum GoalKind {
        /** Ничего не ждём (игроков хватает на любой бой). */
        NONE,
        /** До автостарта голосования. */
        START,
        /** Идёт разминка: до настоящего боя «Плацдарм». */
        MICRO,
        /** Только малые режимы (сидинг): до больших режимов с техникой. */
        FULL,
        /** Разминка на карте без «Плацдарма»: до обычного боя. */
        WARMUP
    }

    /** Цель: вид, сколько игроков ещё нужно, сколько всего нужно. */
    public record Goal(GoalKind kind, int need, int target) {}

    /**
     * Что показать «ждём N игроков» (этап 5 беты): до старта голосования, до «Плацдарм» (разминка при 1–5) или до
     * больших режимов (сидинг). Числа — как у сервера ({@code com.pwp.api.match.Seeding}).
     *
     * @param online игроков в лобби
     * @param minPlayers нужно для автостарта голосования (0 — неизвестно)
     * @param seedingBelow порог сидинга {@code community.seedingBelow} (0 — выключен, -1 — неизвестен)
     * @param warmupBelow с этого онлайна — «Плацдарм», ниже — разминка ({@code Seeding.WARMUP_BELOW})
     */
    public static Goal goal(int online, int minPlayers, int seedingBelow, int warmupBelow) {
        // одно правило с сайтом и ботом-призывом (этап 9): com.pwp.api.progress.SeedingGoal
        com.pwp.api.progress.SeedingGoal.Goal g =
                com.pwp.api.progress.SeedingGoal.of(online, minPlayers, seedingBelow, warmupBelow);
        return new Goal(GoalKind.valueOf(g.kind().name()), g.need(), g.target());
    }

    /**
     * То же, но по режимам, которые сидинг действительно выберет ({@code com.pwp.api.match.Seeding.modes}):
     * разминка — только если карта объявила {@code modes.warmup}, «только малые режимы» — только если есть
     * «Плацдарм». Без этого главная обещала «разминку», когда сидинг запускал «Плацдарм» (финальная проверка 30.11).
     *
     * @param warmupDeclared разминку объявила выбранная карта (до выбора — любая карта голосования)
     * @param microDeclared «Плацдарм» объявила выбранная карта (до выбора — любая карта голосования)
     */
    public static Goal goal(
            int online,
            int minPlayers,
            int seedingBelow,
            int warmupBelow,
            boolean warmupDeclared,
            boolean microDeclared) {
        Goal g = goal(online, minPlayers, seedingBelow, warmupBelow);
        int on = Math.max(0, online);
        return switch (g.kind()) {
            case NONE, START, WARMUP -> g;
            case MICRO -> {
                if (warmupDeclared) yield microDeclared ? g : new Goal(GoalKind.WARMUP, g.need(), g.target());
                // разминки нет: сидинг сразу даёт малые режимы (если есть) до порога больших
                yield microDeclared && on < seedingBelow
                        ? new Goal(GoalKind.FULL, seedingBelow - on, seedingBelow)
                        : new Goal(GoalKind.NONE, 0, 0);
            }
            case FULL -> microDeclared ? g : new Goal(GoalKind.NONE, 0, 0);
        };
    }

    /** Доля сбора игроков 0..1 (minPlayers ≤ 0 — 1). */
    public static float playersProgress(int online, int minPlayers) {
        if (minPlayers <= 0) return 1F;
        return Math.max(0F, Math.min(1F, online / (float) minPlayers));
    }

    /** K/D для карточки профиля: без смертей — число убийств. */
    public static double kd(int kills, int deaths) {
        return deaths > 0 ? kills / (double) deaths : kills;
    }

    /** Процент побед 0..100 (без матчей — 0). */
    public static int winrate(int wins, int matches) {
        return matches > 0 ? Math.round(wins * 100F / matches) : 0;
    }
}
