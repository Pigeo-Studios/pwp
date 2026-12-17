package com.pwp.lobby;

import com.pwp.api.time.GameClock;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Голосование за слой (карта + режим + время/погода, {@link com.pwp.api.match.layer.Layer}) — первая фаза лобби,
 * вместо прежних «карта» и «режим» (режим у слоя один, его фаза пропускается). Варианты — {@link LobbyLayers#candidates}
 * (пул, сидинг, без повторов); голоса — по id слоя. Старое {@code /votemap <карта>} — голос за первый слой карты.
 */
public class VotingManager {

    private static final Logger log = LoggerFactory.getLogger(VotingManager.class);

    private static final Map<UUID, String> votes = new HashMap<>();
    /** Варианты текущего голосования (слои), в порядке показа. */
    private static List<com.pwp.api.match.layer.Layer> offered = List.of();

    private static boolean active = false;
    private static long voteStartTime = 0;
    private static final int voteDurationSec = com.pwp.api.lobby.VotePhases.MAP_SECONDS;
    private static boolean accelerated = false;
    private static boolean finished = false;
    private static String winner = null;

    private static long lastTimerBroadcast = 0;
    private static long lastLeaderBroadcast = 0;
    private static int lastBroadcastedRemaining = -1;

    /**
     * Начать голосование за карту. null — началось, иначе ключ причины отказа (раньше отказ был только в логе,
     * а команды/панель рапортовали успех — «молчащий» старт).
     */
    public static String startVoting() {
        if (MatchAllocator.hasActiveMatch()) return "pwp_core.admin.lobby.error.match_active";
        if (LobbyMod.isAnyVoteActive()) return "pwp_core.admin.lobby.error.vote_active";
        if (MatchAllocator.isCycleBusy()) return "pwp_core.lobby.prep.error.busy";
        if (!com.pwp.api.core.MatchPolicy.canStartNewMatch()) {
            String reason = com.pwp.api.core.MatchPolicy.reason();
            LobbyMod.broadcastPwp(
                    ChatFormatting.RED,
                    "pwp_lobby.msg.matches_paused",
                    reason != null && !reason.isEmpty() ? ": " + reason : "");
            log.info("Voting start blocked by match policy");
            return "pwp_core.admin.lobby.error.policy";
        }
        MapRegistry.loadAll(); // правка map_config (новый слой) — без перезапуска лобби
        List<MapConfig> maps = MapRegistry.getVotable();
        if (maps.size() < 1) {
            log.warn("No maps available for voting");
            return "pwp_core.admin.lobby.error.no_maps";
        }
        if (MatchAllocator.getLobbyPlayerCount() < MatchAllocator.getMinPlayers()) {
            return "pwp_core.lobby.prep.error.not_enough_players";
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        int online = server == null ? 0 : com.pwp.api.bot.Bots.slotCount(server);
        int below = com.pwp.api.ServerRole.settings().community().seedingBelow();
        List<com.pwp.api.match.layer.Layer> layers = LobbyLayers.candidates(online, below);
        if (layers.isEmpty()) {
            log.warn("No layers available for voting");
            return "pwp_core.admin.lobby.error.no_maps";
        }
        announceSeeding(layers, online, below);
        LobbyMod.newCycle();
        active = true;
        finished = false;
        accelerated = false;
        winner = null;
        votes.clear();
        voteStartTime = GameClock.realMillis();
        lastTimerBroadcast = 0;
        lastLeaderBroadcast = 0;
        lastBroadcastedRemaining = -1;
        offered = List.copyOf(layers);

        if (layers.size() == 1) {
            // один слой (сидинг, «следующий» от админа, ротация) — голосовать не за что: сразу следующий шаг
            log.info("Voting skipped: single layer {}", layers.get(0).id());
            finishVoting();
            return null;
        }
        net.minecraft.network.chat.MutableComponent list = Component.empty();
        for (int i = 0; i < layers.size(); i++) {
            if (i > 0) list.append("; ");
            list.append(layerName(layers.get(i)));
        }
        LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.layer_vote_started", list);
        LobbyMod.serverBroadcast(
                Component.translatable("pwp_lobby.msg.map_vote_hint").withStyle(ChatFormatting.GRAY));
        LobbyMod.broadcastLobbyState();
        log.info("Voting started: {} layers, {} seconds", layers.size(), voteDurationSec);
        return null;
    }

    /** Сидинг в чат, как раньше при голосовании за режим: «разминка, пока игроков мало» / «только малые бои». */
    private static void announceSeeding(List<com.pwp.api.match.layer.Layer> layers, int online, int below) {
        if (layers.size() == 1 && layers.get(0).warmup()) {
            LobbyMod.broadcastPwp(
                    ChatFormatting.AQUA,
                    "pwp_lobby.msg.seeding_warmup",
                    online,
                    com.pwp.api.match.Seeding.WARMUP_BELOW,
                    com.pwp.api.match.WarmupCountdown.MINUTES);
        } else if (com.pwp.api.match.Seeding.active(online, below)
                && layers.stream().allMatch(com.pwp.api.match.layer.Layer::small)) {
            LobbyMod.broadcastPwp(ChatFormatting.AQUA, "pwp_lobby.msg.seeding", online, below);
        }
    }

    /** Имя слоя для чата: «Такмачка · RAAS · Рассвет, туман» (клиент переводит части). */
    public static Component layerName(com.pwp.api.match.layer.Layer l) {
        MapConfig cfg = MapRegistry.get(l.map());
        Component name = Component.translatableWithFallback(
                "gui.pwpwarfare.map.name." + l.map().toLowerCase(java.util.Locale.ROOT),
                cfg != null && cfg.displayName != null ? cfg.displayName : l.map());
        var out = Component.empty()
                .append(name)
                .append(" · ")
                .append(Component.translatableWithFallback(
                        "pwp_core.mode." + l.mode(), l.mode().toUpperCase(java.util.Locale.ROOT)));
        if (l.special()) {
            out.append(" · ")
                    .append(Component.translatable(
                            "pwp_core.layer.time." + l.time().id()));
            if (l.weather() != com.pwp.api.match.layer.LayerWeather.CLEAR) {
                out.append(", ")
                        .append(Component.translatable(
                                "pwp_core.layer.weather." + l.weather().id()));
            }
        }
        return out;
    }

    /** Голос за слой; {@code idOrMap} — id слоя или имя карты (старое {@code /votemap}: первый слой карты). */
    public static boolean vote(UUID playerUuid, String idOrMap) {
        VoteResult r = voteResult(playerUuid, idOrMap);
        return r == VoteResult.ACCEPTED || r == VoteResult.CHANGED;
    }

    /** Как {@link #vote}, но с причиной: принят, сменён, повтор, нет такого варианта, голосование закрыто. */
    public static VoteResult voteResult(UUID playerUuid, String idOrMap) {
        if (!active || finished) return VoteResult.CLOSED;
        String mapName = resolve(idOrMap);
        if (mapName == null) return VoteResult.INVALID;
        String current = votes.get(playerUuid);
        if (mapName.equals(current)) return VoteResult.SAME;
        votes.put(playerUuid, mapName);
        com.pwp.coreserver.metrics.FunnelEvents.record(playerUuid, com.pwp.api.progress.Funnel.Step.VOTE);
        LobbyMod.noteVote(playerUuid);
        lastVoteAt = GameClock.realMillis();

        int total = votes.size();
        int online = MatchAllocator.getLobbyPlayerCount();
        if (total % 5 == 0 || total == online) {
            broadcastLeader();
        }
        LobbyMod.broadcastLobbyState();
        return current == null ? VoteResult.ACCEPTED : VoteResult.CHANGED;
    }

    /** id предложенного слоя по id или по имени карты; null — такого варианта нет. */
    private static String resolve(String idOrMap) {
        if (idOrMap == null) return null;
        for (var l : offered) if (l.id().equalsIgnoreCase(idOrMap)) return l.id();
        for (var l : offered) if (l.map().equalsIgnoreCase(idOrMap)) return l.id();
        return null;
    }

    /** Варианты текущего (или только что закончившегося) голосования. */
    public static List<com.pwp.api.match.layer.Layer> getOffered() {
        return offered;
    }

    /** Время последнего голоса (досрочный конец, {@link com.pwp.api.lobby.VoteEarlyEnd}). */
    private static long lastVoteAt;

    public static void tick() {
        if (!active || finished) return;
        long now = GameClock.realMillis();
        if (com.pwp.api.lobby.VoteEarlyEnd.shouldEnd(
                votes.size(), MatchAllocator.getLobbyPlayerCount(), lastVoteAt, now)) {
            log.info("Все игроки лобби проголосовали за карту — голосование завершено досрочно");
            lastVoteAt = 0;
            finishVoting();
            return;
        }
        long elapsed = now - voteStartTime;
        int remaining = voteDurationSec - (int) (elapsed / 1000);

        if (!accelerated
                && com.pwp.api.lobby.VotePhases.accelerate(
                        votes.size(), MatchAllocator.getLobbyPlayerCount(), remaining)) {
            int left = com.pwp.api.lobby.VotePhases.ACCELERATED_SECONDS;
            accelerated = true;
            voteStartTime = now - (voteDurationSec - left) * 1000L;
            remaining = left;
            LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.almost_all_voted", remaining);
            LobbyMod.broadcastLobbyState();
            log.info("90% threshold reached, vote accelerated to {}s remaining", left);
        }

        if (remaining != lastBroadcastedRemaining && now - lastTimerBroadcast > 1000) {
            // в чат — только 60 и 30 с: таймер всегда виден в меню лобби и в HUD (раньше спам «5с, 4с, 3с…»)
            if (com.pwp.api.lobby.VotePhases.announceRemaining(remaining)) {
                if (remaining > 0) {
                    LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.map_vote_ends_in", remaining);
                }
                lastTimerBroadcast = now;
                lastBroadcastedRemaining = remaining;
            }
        }

        if (now - lastLeaderBroadcast > 20000 && votes.size() >= 2) {
            broadcastLeader();
            lastLeaderBroadcast = now;
        }

        if (elapsed >= voteDurationSec * 1000L) {
            finishVoting();
        }
    }

    private static void broadcastLeader() {
        if (!active || votes.isEmpty()) return;
        Map<String, Integer> counts = getVoteCounts();
        String leader = counts.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
        if (leader == null) return;
        int total = votes.size();
        int online = MatchAllocator.getLobbyPlayerCount();
        Component stats = LobbyMod.voteList(
                counts.entrySet().stream()
                        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                        .limit(3)
                        .toList(),
                0,
                VotingManager::offeredName);
        LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.vote_stats", stats, total, online);
    }

    private static void finishVoting() {
        if (finished) return;
        finished = true;
        active = false;

        Map<String, Integer> counts = getVoteCounts();
        int total = votes.size();

        if (!counts.isEmpty()) {
            Component results = LobbyMod.voteList(
                    counts.entrySet().stream()
                            .sorted(Map.Entry.<String, Integer>comparingByValue()
                                    .reversed())
                            .toList(),
                    total,
                    VotingManager::offeredName);
            LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.map_vote_results", results);
        }

        // ничья — раньше предложенный слой, без голосов — первый (LayerPool.winner)
        winner = com.pwp.api.match.layer.LayerPool.winner(
                counts, offered.stream().map(com.pwp.api.match.layer.Layer::id).toList());
        com.pwp.api.match.layer.Layer layer = com.pwp.api.match.layer.LayerPool.find(offered, winner);

        if (layer != null) {
            LobbyMod.broadcastPwp(ChatFormatting.GREEN, "pwp_lobby.msg.layer_winner", layerName(layer));
            log.info("Vote finished. Winner layer: {}", winner);
            LobbyMod.recordResult("MAP", layer.map(), counts.getOrDefault(winner, 0));
            LobbyMod.broadcastLobbyState();
            LobbyMod.onLayerChosen(layer);
        } else {
            LobbyMod.broadcastPwp(ChatFormatting.RED, "pwp_lobby.msg.no_winner");
            log.warn("Vote finished but no winner!");
            LobbyMod.broadcastLobbyState();
        }
    }

    public static Map<String, Integer> getVoteCounts() {
        Map<String, Integer> counts = new HashMap<>();
        for (String vote : votes.values()) {
            counts.merge(vote, 1, Integer::sum);
        }
        return counts;
    }

    /** Подпись варианта по id слоя (в чате — «Такмачка · RAAS · Рассвет», не id). */
    private static Component offeredName(String id) {
        com.pwp.api.match.layer.Layer l = com.pwp.api.match.layer.LayerPool.find(offered, id);
        return l == null ? Component.literal(id) : layerName(l);
    }

    public static void stopVoting() {
        offered = List.of();
        active = false;
        finished = false;
        accelerated = false;
        votes.clear();
        voteStartTime = 0;
        winner = null;
        lastBroadcastedRemaining = -1;
        LobbyMod.broadcastLobbyState();
    }

    /**
     * Снять голос вышедшего игрока, пока голосование идёт: иначе он считается и в итоге, и в досрочном конце
     * «90 %» ({@link com.pwp.api.lobby.VoteEarlyEnd}). true — голос был; состояние рассылает вызывающий.
     */
    public static boolean removeVote(UUID playerUuid) {
        if (!active || finished) return false;
        return votes.remove(playerUuid) != null;
    }

    public static boolean hasVoted(java.util.UUID uuid) {
        return votes.containsKey(uuid);
    }
    /** Голос игрока (имя карты) или null, если не голосовал. */
    public static String getVote(java.util.UUID uuid) {
        return votes.get(uuid);
    }

    public static boolean isActive() {
        return active;
    }

    public static int getRemainingSeconds() {
        if (!active) return 0;
        long elapsed = GameClock.realMillis() - voteStartTime;
        int remaining = voteDurationSec - (int) (elapsed / 1000);
        return Math.max(0, remaining);
    }

    public static int getVoteCount() {
        return votes.size();
    }

    /** Голосов за вариант (id слоя). */
    public static int getVoteCountForMap(String layerId) {
        return (int) votes.values().stream().filter(v -> v.equals(layerId)).count();
    }

    public static String getLeadingMap() {
        if (votes.isEmpty()) return null;
        Map<String, Integer> counts = getVoteCounts();
        return counts.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }
}
