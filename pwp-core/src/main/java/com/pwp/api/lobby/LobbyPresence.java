package com.pwp.api.lobby;

import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;

/**
 * Где игрок в мире лобби — для правила {@link LobbyQuiet}: стрельбище (пехота, танкодром) или хаб. Мир лобби строит
 * pwp-game ({@code LobbyRangeService}) и ставит сюда проверку при старте; без неё (pwp-game нет, не лобби) все — в
 * хабе. Лобби (pwp-core) спрашивает только здесь.
 */
public final class LobbyPresence {
    private static volatile Predicate<ServerPlayer> atRange = p -> false;

    private LobbyPresence() {}

    /** Проверка «игрок на стрельбище» (pwp-game). */
    public static void install(Predicate<ServerPlayer> check) {
        atRange = check == null ? p -> false : check;
    }

    /** Игрок на стрельбище лобби (пехота, танкодром, в машине танкодрома). */
    public static boolean atRange(ServerPlayer p) {
        try {
            return p != null && atRange.test(p);
        } catch (RuntimeException e) {
            com.pwp.api.util.LogOnce.warn(Holder.LOG, "LobbyPresence", "Проверка «на стрельбище» упала", e);
            return false;
        }
    }

    private static final class Holder {
        private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(LobbyPresence.class);
    }
}
