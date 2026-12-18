package com.pwp.lobby;

import com.pwp.api.time.GameClock;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import java.util.*;

/**
 * Голосование лобби за стороны: две колонки фракций, голос — по одной в каждой. Колонки и итог — {@link
 * com.pwp.api.lobby.SideVote} (колонки считаются отдельно, ничья — жребий; вариантов меньше шести — пополам).
 */
public class FactionVotingManager {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FactionVotingManager.class);

    private static boolean active;
    private static boolean finished;
    private static long startTime;
    private static final int durationSec = com.pwp.api.lobby.VotePhases.FACTION_SECONDS;
    private static String mapName;
    private static List<String> availableFactions = new ArrayList<>();
    private static com.pwp.api.lobby.SideVote.Columns columns = com.pwp.api.lobby.SideVote.columns(List.of());
    private static final Map<UUID, String[]> votes = new HashMap<>();

    /** Снять голос вышедшего игрока, пока голосование идёт. true — голос был; состояние рассылает вызывающий. */
    public static boolean removeVote(UUID uuid) {
        if (!active || finished) return false;
        return votes.remove(uuid) != null;
    }

    public static boolean hasVoted(java.util.UUID uuid) {
        return votes.containsKey(uuid);
    }
    /** Голос игрока ([blue, red]) или null, если не голосовал. */
    public static String[] getVote(java.util.UUID uuid) {
        return votes.get(uuid);
    }

    /** Колонки идущего голосования (сервис болванчиков голосует из них). */
    public static com.pwp.api.lobby.SideVote.Columns columns() {
        return columns;
    }

    public static boolean isActive() {
        return active;
    }

    public static int getVoteCount() {
        return votes.size();
    }

    public static void startFactionVoting(String map, List<String> available) {
        if (MatchAllocator.hasActiveMatch() || LobbyMod.isAnyVoteActive()) {
            log.warn("Cannot start faction voting: match or another vote active");
            return;
        }
        active = true;
        finished = false;
        startTime = GameClock.realMillis();
        mapName = map;
        // без фракций последних 5 раундов, если вариантов хватает (Squad 10.3, FactionRotation)
        availableFactions = new ArrayList<>(com.pwp.api.match.layer.FactionRotation.forVote(
                available, LobbyLayers.reload().factionHistory()));
        Collections.shuffle(availableFactions);
        columns = com.pwp.api.lobby.SideVote.columns(availableFactions);
        votes.clear();
        if (!columns.needsVote()) {
            // по одному варианту в колонке — голосовать не за что, как с одной картой или режимом
            log.info("Faction vote skipped: {} vs {}", columns.team1(), columns.team2());
            finishFactionVote();
            return;
        }
        LobbyMod.broadcastLobbyState();
        LobbyMod.broadcastPwp(
                net.minecraft.ChatFormatting.WHITE,
                "pwp_lobby.msg.faction_vote_started",
                durationSec,
                LobbyMod.lobbyKey());
    }

    /** Голос за стороны: принят, сменён, повтор, нет такого варианта, голосование закрыто. */
    public static VoteResult vote(UUID uuid, String blueFaction, String redFaction) {
        if (!active || finished) return VoteResult.CLOSED;
        if (!columns.valid(blueFaction, redFaction)) return VoteResult.INVALID;
        String[] prev = votes.get(uuid);
        if (prev != null && prev[0].equals(blueFaction) && prev[1].equals(redFaction)) return VoteResult.SAME;
        votes.put(uuid, new String[] {blueFaction, redFaction});
        com.pwp.coreserver.metrics.FunnelEvents.record(uuid, com.pwp.api.progress.Funnel.Step.VOTE);
        LobbyMod.noteVote(uuid);
        lastVoteAt = GameClock.realMillis();
        LobbyMod.broadcastLobbyState();
        return prev == null ? VoteResult.ACCEPTED : VoteResult.CHANGED;
    }

    private static long lastVoteAt;

    public static void tick() {
        if (!active || finished) return;
        if (com.pwp.api.lobby.VoteEarlyEnd.shouldEnd(
                votes.size(), MatchAllocator.getLobbyPlayerCount(), lastVoteAt, GameClock.realMillis())) {
            lastVoteAt = 0;
            finishFactionVote();
            return;
        }
        long elapsed = GameClock.realMillis() - startTime;
        if (elapsed >= durationSec * 1000L) finishFactionVote();
    }

    public static int getRemainingSeconds() {
        if (!active) return 0;
        return Math.max(0, durationSec - (int) ((GameClock.realMillis() - startTime) / 1000));
    }

    public static void stop() {
        active = false;
        finished = false;
        votes.clear();
        LobbyMod.broadcastLobbyState();
    }

    private static void finishFactionVote() {
        if (finished) return;
        finished = true;
        active = false;

        String[] result = columns.result(votes.values(), new Random());
        if (result[0] == null || result[1] == null) {
            log.warn("Faction vote finished but not enough factions available");
            // раньше — просто return: предпрогретый сервер ждал настроек вечно, новое голосование не начиналось
            LobbyMod.abandonCycle();
            return;
        }
        startMatch(result[0], result[1]);
    }

    private static void startMatch(String blue, String red) {
        MapConfig map = MapRegistry.get(mapName);
        if (map == null) {
            log.warn("Faction vote finished, but map {} is gone", mapName);
            LobbyMod.abandonCycle();
            return;
        }
        LobbyMod.recordResult("F1", blue, (int)
                votes.values().stream().filter(p -> p[0].equals(blue)).count());
        LobbyMod.recordResult("F2", red, (int)
                votes.values().stream().filter(p -> p[1].equals(red)).count());
        LobbyMod.startMatchAfterFactionVote(map, blue, red);
    }

    // ====== Геттеры для state-пакета ======

    public static String[] getTeam1Factions() {
        return columns.team1().toArray(new String[0]);
    }

    public static String[] getTeam2Factions() {
        return columns.team2().toArray(new String[0]);
    }

    public static int[] getTeam1Votes() {
        return countColumn(columns.team1(), 0);
    }

    public static int[] getTeam2Votes() {
        return countColumn(columns.team2(), 1);
    }

    private static int[] countColumn(List<String> column, int side) {
        int[] out = new int[column.size()];
        for (String[] pair : votes.values()) {
            int i = column.indexOf(pair[side]);
            if (i >= 0) out[i]++;
        }
        return out;
    }
}
