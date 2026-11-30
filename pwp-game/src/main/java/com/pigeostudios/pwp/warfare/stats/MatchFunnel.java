package com.pigeostudios.pwp.warfare.stats;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MainZoneFireGuard;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.ServerRole;
import com.pwp.api.progress.Funnel;
import com.pwp.coreserver.community.FeedbackService;
import com.pwp.coreserver.metrics.FunnelEvents;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Матч-часть воронки новичка (этап 7): раз в секунду по состоянию каждого игрока — выбрал команду, вступил в отряд,
 * взял кит, вышел в бой (жив, с китом, бой идёт, вне мейна: спавн на ралли/ФОБе или вышел из мейна пешком). Один раз
 * за матч на шаг ({@link FunnelEvents}); точки входа экранов и пакетов не трогаем — состояние уже на сервере.
 * Здесь же — контекст матча для «Баг или идея» (карта и режим).
 */
final class MatchFunnel {
    private MatchFunnel() {}

    /** Раз в секунду из {@link MatchStatsEvents}. */
    static void tick(MinecraftServer server) {
        if (!ServerRole.isMatchServer() || server.overworld() == null) return;
        WarfareWorldData data = WarfareWorldData.get(server.overworld());
        boolean started = data.match.isGameStarted;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator() || p.getTeam() == null || com.pwp.api.bot.Bots.isBot(p)) continue;
            String team = p.getTeam().getName().toUpperCase(Locale.ROOT);
            if (!team.equals("BLUE") && !team.equals("RED")) continue;
            FunnelEvents.record(p.getUUID(), Funnel.Step.TEAM);
            WarfareData wd = WarfareData.of(p);
            if (wd.getInt(WarfareKeys.SQUAD_ID) > 0) FunnelEvents.record(p.getUUID(), Funnel.Step.SQUAD);
            String kit = wd.getString(WarfareKeys.CURRENT_KIT);
            boolean hasKit = kit != null && !kit.isBlank() && !kit.equalsIgnoreCase("Unassigned");
            if (!hasKit) continue;
            FunnelEvents.record(p.getUUID(), Funnel.Step.KIT);
            if (started && p.isAlive() && !MainZoneFireGuard.inAnyMainZone(p)) {
                FunnelEvents.record(p.getUUID(), Funnel.Step.DEPLOY);
            }
        }
    }

    /** Карта и режим матча для «Баг или идея» (ставится при старте сервера). */
    static void installFeedbackContext() {
        FeedbackService.matchContext = p -> {
            if (p.server.overworld() == null) return null;
            WarfareWorldData data = WarfareWorldData.get(p.server.overworld());
            return new String[] {data.match.currentMapImage, data.match.gameMode};
        };
    }
}
