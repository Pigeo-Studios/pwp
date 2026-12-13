package com.pwp.api.security;

import java.util.Locale;

/**
 * «Только через лаунчер»: жива ли у игрока сессия лаунчера с агентом античита ({@code anticheat_sessions}) и пора ли
 * кикать. Core по последней сессии игрока отвечает серверу состоянием ({@code ban-check}, раз в 20 с и при входе),
 * сервер кикает только при включённой {@code anticheat.requireLauncher} и после отсрочки входа.
 *
 * <p>Агент шлёт heartbeat раз в {@link #HEARTBEAT_EVERY_MS}; свежим считается не старше {@link #FRESH_MS} (три
 * пропуска подряд — уже «замолчал»). Пока игра грузится, heartbeat ещё нет — сессия моложе {@link #START_GRACE_MS}
 * считается живой. Только что вошедший не вылетает: {@link #JOIN_GRACE_MS} после входа на сервер не кикаем.
 */
public final class LauncherPresence {
    private LauncherPresence() {}

    /** Как часто агент шлёт heartbeat. */
    public static final long HEARTBEAT_EVERY_MS = 30_000L;
    /** Свежий heartbeat — не старше (три пропуска). */
    public static final long FRESH_MS = 3 * HEARTBEAT_EVERY_MS;
    /** Сессия без единого heartbeat считается живой столько (игра грузится, агент ещё не стартовал). */
    public static final long START_GRACE_MS = 5 * 60_000L;
    /** После входа на сервер не кикаем столько: core мог ещё не увидеть свежую сессию. */
    public static final long JOIN_GRACE_MS = 60_000L;
    /** Код причины отзыва сессии: файлы игры не совпали с манифестом. */
    public static final String REVOKE_FILES = "files";

    public enum State {
        /** Сессия есть, агент отвечает (или игра ещё грузится). */
        LIVE,
        /** Сессии лаунчера нет — зашёл не через лаунчер. */
        NONE,
        /** Сессия есть, агент замолчал. */
        SILENT,
        /** Сессия отозвана (модератор, бан). */
        REVOKED,
        /** Сессия отозвана: файлы игры изменены. */
        FILES;

        /** Код в ответе core ({@code live}, {@code none}…). */
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** null — неизвестный код (новый core, старый мод): не кикаем. */
        public static State parse(String code) {
            for (State s : values()) if (s.code().equals(code)) return s;
            return null;
        }
    }

    /**
     * Состояние по последней сессии игрока.
     *
     * @param exists сессия есть
     * @param revoked отозвана
     * @param revokeReason причина отзыва ({@link #REVOKE_FILES} — файлы)
     * @param ageMs сколько сессии
     * @param sinceHeartbeatMs сколько с последнего heartbeat; меньше нуля — heartbeat ещё не было
     */
    public static State of(boolean exists, boolean revoked, String revokeReason, long ageMs, long sinceHeartbeatMs) {
        if (!exists) return State.NONE;
        if (revoked) return REVOKE_FILES.equals(revokeReason) ? State.FILES : State.REVOKED;
        if (sinceHeartbeatMs < 0) return ageMs < START_GRACE_MS ? State.LIVE : State.SILENT;
        return sinceHeartbeatMs <= FRESH_MS ? State.LIVE : State.SILENT;
    }

    /** Кикать ли: требование включено, состояние плохое и игрок на сервере дольше отсрочки входа. */
    public static boolean shouldKick(boolean required, State state, long msSinceJoin) {
        if (!required || state == null || state == State.LIVE) return false;
        return msSinceJoin >= JOIN_GRACE_MS;
    }
}
