package com.pigeostudios.pwp.warfare.bots;

import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.lobby.FactionVotingManager;
import com.pwp.lobby.LobbyMod;
import com.pwp.lobby.VotingManager;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import java.util.List;
import java.util.Random;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * «Суета»: несколько случайных ботов каждые пару секунд делают то, что делают люди, — теми же путями и с теми же
 * отказами (баланс, кулдауны, лимиты ролей). В лобби: голосуют, жмут «Играть», выходят и заходят. В матче: меняют
 * команду, отряд и роль, садятся в технику и выходят, умирают, перезаходят.
 */
final class BotChaos {
    static final int PERIOD_TICKS = 40;
    private static final Random RANDOM = new Random();

    private BotChaos() {}

    static void step(MinecraftServer server, boolean lobby) {
        List<ServerPlayer> bots = BotService.bots(server);
        if (bots.isEmpty()) return;
        if (lobby) vote(bots);
        // каждый двадцатый (но хотя бы один)
        for (int i = 0; i <= bots.size() / 20; i++) {
            ServerPlayer bot = bots.get(RANDOM.nextInt(bots.size()));
            // уже ушёл на этом шаге
            if (bot.hasDisconnected() || server.getPlayerList().getPlayer(bot.getUUID()) != bot) continue;
            if (lobby) lobbyAction(server, bot);
            else matchAction(server, bot);
        }
    }

    /** Голосуют понемногу: за шаг — треть ботов, так видно, как растут счётчики. */
    private static void vote(List<ServerPlayer> bots) {
        boolean map = VotingManager.isActive();
        boolean mode = LobbyMod.isModeVoteActive();
        boolean factions = FactionVotingManager.isActive();
        if (!map && !mode && !factions) return;
        for (ServerPlayer bot : bots) {
            if (RANDOM.nextInt(3) != 0) continue;
            if (map && !VotingManager.hasVoted(bot.getUUID())) {
                var maps = MapRegistry.getVotable();
                if (!maps.isEmpty()) VotingManager.vote(bot.getUUID(), maps.get(RANDOM.nextInt(maps.size())).name);
            } else if (mode) {
                String[] modes = LobbyMod.modeChoices();
                if (modes.length > 0) LobbyMod.voteMode(bot.getUUID(), modes[RANDOM.nextInt(modes.length)]);
            } else if (factions && !FactionVotingManager.hasVoted(bot.getUUID())) {
                var cols = FactionVotingManager.columns();
                if (!cols.team1().isEmpty() && !cols.team2().isEmpty()) {
                    FactionVotingManager.vote(
                            bot.getUUID(),
                            cols.team1().get(RANDOM.nextInt(cols.team1().size())),
                            cols.team2().get(RANDOM.nextInt(cols.team2().size())));
                }
            }
        }
    }

    private static void lobbyAction(MinecraftServer server, ServerPlayer bot) {
        var match = MatchAllocator.getActiveMatch();
        if (match != null && match.phase == MatchAllocator.MatchPhase.PLAYING && RANDOM.nextBoolean()) {
            MatchAllocator.joinActiveMatch(bot);
        } else {
            rejoin(server, bot);
        }
    }

    private static void matchAction(MinecraftServer server, ServerPlayer bot) {
        String team = Teams.of(bot);
        BotBrain brain = BotService.BRAINS.get(bot.getUUID());
        if (team.isEmpty() || brain == null) return;
        // актёр «Режиссёра» стоит, где поставили: суета не пересаживает, не убивает и не уводит его
        if (brain.directed) return;
        // тест «болванчики в пати»: суета не уводит бота из команды и отряда пати
        if (com.pigeostudios.pwp.warfare.social.PartyMatch.botInParty(bot)) return;
        switch (RANDOM.nextInt(6)) {
                // настоящая смена команды: с балансом и кулдауном
            case 0 -> StagingService.selectTeam(bot, team.equals("BLUE") ? "RED" : "BLUE");
            case 1 -> {
                WarfareWorldData data = WarfareWorldData.get(bot.serverLevel());
                if (KitAccess.squadOf(bot.getScoreboardName(), data) != null) SquadActions.leaveOwn(bot);
                else SquadActions.joinAnyOpenSquad(bot, RANDOM.nextInt(100));
            }
            case 2 -> brain.changeRole(bot);
            case 3 -> {
                if (BotOrders.movable(bot)) bot.kill();
            }
            case 4 -> {
                if (bot.isPassenger()) {
                    bot.stopRiding();
                } else if (BotOrders.movable(bot)) {
                    List<Entity> near = BotOrders.vehiclesNear(bot, 24, team);
                    if (!near.isEmpty()) BotOrders.board(bot, near.get(0));
                }
            }
            default -> rejoin(server, bot);
        }
    }

    /** Вышел и зашёл снова. */
    private static void rejoin(MinecraftServer server, ServerPlayer bot) {
        BotBrain brain = BotService.BRAINS.get(bot.getUUID());
        boolean fromLobby = brain != null && brain.fromLobby;
        BotService.kick(bot);
        BotService.enqueue(server, 1, "AUTO", fromLobby);
    }
}
