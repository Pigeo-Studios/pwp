package com.pwp.api.match;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Сидинг (этап 10 ROADMAP): при малом онлайне сервер не должен запускать большой бой на пол-команды. Онлайн
 * лобби меньше {@code seedingBelow} — в голосовании остаются только малые режимы ({@link GameModes.Mode#small}, как «Плацдарм»),
 * если карта их объявила; иначе список не меняется (лучше обычный бой, чем никакого).
 *
 * <p>Ниже {@link #WARMUP_BELOW} игроков (1–5) — «Разминка» ({@link GameModes#WARMUP}), если карта её объявила:
 * в бою 2 на 2 точки и тикеты не играют. Как только в разминке {@link #WARMUP_BELOW} игроков, она кончается
 * ({@link #warmupOver}) и лобби голосует за обычный бой. {@code seedingBelow = 0} выключает и разминку.
 *
 * <p>«Плацдарм» ({@link GameModes#MICRO}) — бой до {@link GameModes#MICRO_MAX_PLAYERS} игроков: в голосовании он есть
 * при онлайне не больше этого лимита, если карта его объявила, независимо от сидинга; при большем онлайне его нет
 * (лимит матча отрезал бы часть лобби), если остаётся хоть один другой режим.
 */
public final class Seeding {
    /** С этого онлайна — настоящий бой («Плацдарм»), ниже — разминка. */
    public static final int WARMUP_BELOW = 6;

    private Seeding() {}

    public static boolean active(int online, int seedingBelow) {
        return seedingBelow > 0 && online < seedingBelow;
    }

    public static List<GameModes.Mode> modes(List<GameModes.Mode> votable, int online, int seedingBelow) {
        List<GameModes.Mode> base = withinPlayerCap(votable, online);
        if (!active(online, seedingBelow)) return base;
        List<GameModes.Mode> small = new ArrayList<>();
        for (GameModes.Mode m : base) if (m.small()) small.add(m);
        return small.isEmpty() ? base : List.copyOf(small);
    }

    /**
     * Режимы, в которые влезает онлайн: «Плацдарм» — только при онлайне не больше {@link
     * GameModes#MICRO_MAX_PLAYERS}. Без «Плацдарма» не остаётся ничего — список как есть (лучше малый бой, чем
     * никакого).
     */
    public static List<GameModes.Mode> withinPlayerCap(List<GameModes.Mode> votable, int online) {
        if (online <= GameModes.MICRO_MAX_PLAYERS || !votable.contains(GameModes.MICRO)) return votable;
        List<GameModes.Mode> out = new ArrayList<>(votable);
        out.remove(GameModes.MICRO);
        return out.isEmpty() ? votable : List.copyOf(out);
    }

    /**
     * Режимы голосования с учётом разминки: онлайн меньше {@link #WARMUP_BELOW} и карта объявила
     * {@code modes.warmup} — только разминка; иначе — {@link #modes(List, int, int)}.
     */
    public static List<GameModes.Mode> modes(
            List<GameModes.Mode> votable, Collection<String> mapModes, int online, int seedingBelow) {
        if (warmupTier(online, seedingBelow) && GameModes.declared(mapModes, GameModes.WARMUP)) {
            return List.of(GameModes.WARMUP);
        }
        return modes(votable, online, seedingBelow);
    }

    /** Онлайн разминки (сидинг включён и игроков меньше {@link #WARMUP_BELOW}). */
    public static boolean warmupTier(int online, int seedingBelow) {
        return seedingBelow > 0 && online < Math.min(WARMUP_BELOW, seedingBelow);
    }

    /** Разминка набрала игроков на бой — пора в лобби за настоящим матчем. */
    public static boolean warmupOver(String modeId, int online) {
        return GameModes.isWarmup(modeId) && online >= WARMUP_BELOW;
    }
}
