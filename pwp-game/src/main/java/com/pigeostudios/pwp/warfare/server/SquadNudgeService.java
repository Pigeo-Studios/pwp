package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.match.SquadNudge;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.ServerRole;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Подсказка бойцу без отряда (как в Squad): в бою без отряда дольше 150 с — плашка «вступите в отряд» с клавишей
 * меню K (там «В отряд» — быстрый вход, {@code SquadActions.quickJoin}), повтор раз в 2 мин, без кика. Правило и
 * сроки — {@link SquadNudge}; часы — тики матча без пауз ({@link MatchPauseGuard#matchTicks}). Только матч-серверы,
 * не в предстарте и не на «Стрельбище»; болванчики, наблюдатели и креатив — мимо.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class SquadNudgeService {
    private static final SquadNudge NUDGE = new SquadNudge();

    private SquadNudgeService() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        if (GameClock.serverTicks(server) % 20 != 0 || !ServerRole.isMatchServer() || server.overworld() == null) {
            return;
        }
        WarfareWorldData data = WarfareWorldData.get(server.overworld());
        boolean battle = data.match.isGameStarted
                && !MatchPauseGuard.isPaused(server.overworld())
                && !com.pwp.api.match.GameModes.isTraining(data.match.gameMode);
        long now = MatchPauseGuard.matchTicks(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (NUDGE.update(p.getStringUUID(), battle && squadless(p, data), now)) {
                PlayerFeedback.info(p, "pwpwarfare.squad.nudge", Component.keybind("key.pwpwarfare.open_squad_menu"));
            }
        }
    }

    /** В команде, в бою и без отряда (болванчики, наблюдатели, креатив не в счёт). */
    private static boolean squadless(ServerPlayer p, WarfareWorldData data) {
        if (com.pwp.api.bot.Bots.isBot(p)) return false;
        GameType mode = p.gameMode.getGameModeForPlayer();
        if (mode == GameType.SPECTATOR || mode == GameType.CREATIVE) return false;
        String team = com.pigeostudios.pwp.warfare.util.Teams.of(p).toUpperCase(java.util.Locale.ROOT);
        if (!team.equals("BLUE") && !team.equals("RED")) return false;
        return SquadActions.getPlayerSquad(p.getScoreboardName(), data) == null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        NUDGE.forget(e.getEntity().getStringUUID());
    }
}
