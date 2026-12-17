package com.pwp.lobby;

import com.pwp.api.time.GameClock;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import java.util.*;

public class FactionVotingManager {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FactionVotingManager.class);

    private static boolean active;
    private static boolean finished;
    private static long startTime;
    private static final int durationSec = com.pwp.api.lobby.VotePhases.FACTION_SECONDS;
    private static String mapName;
    private static List<String> availableFactions = new ArrayList<>();
    private static final Map<UUID, String[]> votes = new HashMap<>();

    public static boolean hasVoted(java.util.UUID uuid) {
        return votes.containsKey(uuid);
    }
    /** Голос игрока ([blue, red]) или null, если не голосовал. */
    public static String[] getVote(java.util.UUID uuid) {
        return votes.get(uuid);
    }

    /** Фракции идущего голосования: первые три — за синих, следующие три — за красных. */
    public static List<String> choices() {
        return List.copyOf(availableFactions);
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
        votes.clear();
        LobbyMod.broadcastLobbyState();
        LobbyMod.broadcastPwp(net.minecraft.ChatFormatting.WHITE, "pwp_lobby.msg.faction_vote_started", durationSec);
    }

    public static VoteResult vote(UUID uuid, String blueFaction, String redFaction) {
        if (!active || finished) return VoteResult.CLOSED;
        if (availableFactions.size() < 6) return VoteResult.INVALID;
        if (!availableFactions.subList(0, 3).contains(blueFaction)) return VoteResult.INVALID;
        if (!availableFactions.subList(3, 6).contains(redFaction)) return VoteResult.INVALID;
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

        if (availableFactions == null || availableFactions.size() < 2) {
            log.warn("Faction vote finished but not enough factions available");
            LobbyMod.broadcastLobbyState();
            return;
        }

        if (votes.isEmpty()) {
            List<String> shuffled = new ArrayList<>(availableFactions);
            Collections.shuffle(shuffled);
            startMatch(shuffled.get(0), shuffled.get(1));
            return;
        }

        Map<String, Integer> pairCounts = new HashMap<>();
        for (String[] pair : votes.values()) {
            String key = pair[0] + "|" + pair[1];
            pairCounts.merge(key, 1, Integer::sum);
        }
        String winner = pairCounts.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(availableFactions.get(0) + "|" + availableFactions.get(1));
        String[] parts = winner.split("\\|");
        startMatch(parts[0], parts[1]);
    }

    private static void startMatch(String blue, String red) {
        MapConfig map = MapRegistry.get(mapName);
        if (map == null) return;
        LobbyMod.recordResult("F1", blue, (int)
                votes.values().stream().filter(p -> p[0].equals(blue)).count());
        LobbyMod.recordResult("F2", red, (int)
                votes.values().stream().filter(p -> p[1].equals(red)).count());
        LobbyMod.startMatchAfterFactionVote(map, blue, red);
    }

    // ====== Геттеры для state-пакета ======

    public static String[] getTeam1Factions() {
        if (availableFactions.size() < 3) return new String[0];
        return availableFactions.subList(0, 3).toArray(new String[3]);
    }

    public static String[] getTeam2Factions() {
        if (availableFactions.size() < 6) return new String[0];
        return availableFactions.subList(3, 6).toArray(new String[3]);
    }

    public static int[] getTeam1Votes() {
        int[] t1v = new int[3];
        if (availableFactions.size() < 6) return t1v;
        for (String[] pair : votes.values()) {
            for (int i = 0; i < 3; i++) {
                if (pair[0].equals(availableFactions.get(i))) t1v[i]++;
            }
        }
        return t1v;
    }

    public static int[] getTeam2Votes() {
        int[] t2v = new int[3];
        if (availableFactions.size() < 6) return t2v;
        for (String[] pair : votes.values()) {
            for (int i = 0; i < 3; i++) {
                if (pair[1].equals(availableFactions.get(3 + i))) t2v[i]++;
            }
        }
        return t2v;
    }
}
