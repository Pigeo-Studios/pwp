package com.pwp.api.progress;

/**
 * «До боя не хватает N» (этап 9 беты) — одно правило для главной лобби ({@code LobbyHome.goal}), сайта
 * ({@code GET /api/v1/public/seeding} core) и бота-призыва. Лежит в {@code src/progress}, потому что эту папку
 * компилируют и pwp-core, и core-service.
 *
 * <p>Пороги — как у сервера лобби ({@code com.pwp.api.match.Seeding}): ниже {@code minPlayers} голосование не
 * стартует; при сидинге ({@code seedingBelow} &gt; 0) ниже {@code warmupBelow} — разминка, с него — «Микро», с
 * {@code seedingBelow} — большие режимы с техникой.
 */
public final class SeedingGoal {
    private SeedingGoal() {}

    /** Чего ждём. */
    public enum Kind {
        /** Ничего не ждём (игроков хватает на любой бой). */
        NONE,
        /** До автостарта голосования. */
        START,
        /** Идёт разминка: до настоящего боя «Микро». */
        MICRO,
        /** Только малые режимы (сидинг): до больших режимов с техникой. */
        FULL
    }

    /** Вид цели, сколько игроков ещё нужно, сколько всего нужно. */
    public record Goal(Kind kind, int need, int target) {}

    /**
     * @param online игроков (лобби или вся сеть — решает вызывающий)
     * @param minPlayers нужно для автостарта голосования (0 — неизвестно)
     * @param seedingBelow порог сидинга {@code community.seedingBelow} (0 — выключен, -1 — неизвестен)
     * @param warmupBelow с этого онлайна — «Микро», ниже — разминка ({@code Seeding.WARMUP_BELOW})
     */
    public static Goal of(int online, int minPlayers, int seedingBelow, int warmupBelow) {
        int on = Math.max(0, online);
        if (minPlayers > 0 && on < minPlayers) return new Goal(Kind.START, minPlayers - on, minPlayers);
        if (seedingBelow > 0) {
            int micro = microTarget(seedingBelow, warmupBelow);
            if (on < micro) return new Goal(Kind.MICRO, micro - on, micro);
            if (on < seedingBelow) return new Goal(Kind.FULL, seedingBelow - on, seedingBelow);
        }
        return new Goal(Kind.NONE, 0, 0);
    }

    /** Порог «Микро» при сидинге: {@code min(warmupBelow, seedingBelow)}, не меньше 1. */
    public static int microTarget(int seedingBelow, int warmupBelow) {
        return Math.min(Math.max(1, warmupBelow), seedingBelow);
    }

    /**
     * Порог настоящего боя для призыва: при сидинге — «Микро» (разминка — не бой), без сидинга — старт
     * голосования; не меньше 2 (бой одного не бывает).
     */
    public static int battleTarget(int minPlayers, int seedingBelow, int warmupBelow) {
        int t = seedingBelow > 0 ? microTarget(seedingBelow, warmupBelow) : minPlayers;
        return Math.max(2, t);
    }

    /** Половина порога боя (вверх), не меньше 2: при ней бот зовёт заходить. */
    public static int half(int battleTarget) {
        return Math.max(2, (Math.max(0, battleTarget) + 1) / 2);
    }

    /**
     * Пора звать: набралась половина, но до порога ещё не дошло (дошло — бой и так начнётся). Порог не больше
     * половины (2 из 2) — звать некого, чего ждать: призыв выключен.
     */
    public static boolean halfway(int online, int battleTarget) {
        int h = half(battleTarget);
        return h < battleTarget && online >= h && online < battleTarget;
    }
}
