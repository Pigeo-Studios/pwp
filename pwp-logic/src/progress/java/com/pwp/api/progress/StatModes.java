package com.pwp.api.progress;

import java.util.List;
import java.util.Locale;

/**
 * Какие матчи идут в статистику (K/D, победы и поражения, история боёв, сайт): «Разминка» и «Стрельбище» — нет, там
 * нет счёта и победителя, а убийства набиваются легко. XP, Coins, задания недели, мастерство и «Основатель» за разминку
 * начисляются как раньше ({@link WeeklyQuests#counts}). Общее для сервера матча и core.
 */
public final class StatModes {
    /** Режимы без статистики (id в нижнем регистре) — то же, что {@code GameModes.isUnscored}, тест это сверяет. */
    public static final List<String> NO_STATS = List.of("training", "warmup");

    private StatModes() {}

    public static boolean counts(String mode) {
        return mode == null || !NO_STATS.contains(mode.trim().toLowerCase(Locale.ROOT));
    }
}
