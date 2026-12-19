package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.DivisionNames;
import com.pigeostudios.pwp.warfare.vehicles.Division;
import com.pigeostudios.pwp.warfare.vehicles.DivisionIcon;
import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan;
import com.pigeostudios.pwp.warfare.vehicles.DivisionVote;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.match.GameModes;
import com.pwp.api.net.Net;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Команда голосует за свою дивизию перед боем (правила — {@link DivisionVote}). Голосование идёт в ожидании, если
 * дивизию не задали админ или лобби и подходящих режиму и карте хотя бы две; отсчёт 90 с — с первого живого игрока
 * команды, начало обратного отсчёта боя или GO закрывают досрочно. Пока команда не определилась, её технику не
 * выставляем ({@link VehiclePadService}) — иначе в мейне остались бы машины не той дивизии. Всё в памяти.
 */
public final class DivisionVoteService {
    private DivisionVoteService() {}

    public static final String DATA_TYPE = "divisionVote";

    private static final class Ballot {
        long endTick;
        final Map<UUID, String> votes = new HashMap<>();
        /** Кому уже показали приглашение. */
        final Set<UUID> invited = new HashSet<>();
    }

    private static final Map<String, Ballot> BALLOTS = new HashMap<>();
    private static final Set<String> DONE = new HashSet<>();

    /** Новое ожидание матча. */
    public static void reset() {
        BALLOTS.clear();
        DONE.clear();
    }

    /** Команда ещё выбирает дивизию. */
    public static boolean pending(WarfareWorldData data, String team) {
        if (team == null || data.match.isGameStarted) return false;
        if (!data.match.waitingActive && !data.match.countdownActive) return false;
        String t = team.toUpperCase(java.util.Locale.ROOT);
        if (DONE.contains(t) || !hasDivisions(data.match.gameMode)) return false;
        boolean auto = t.equals("BLUE") ? data.match.blueDivisionAuto : data.match.redDivisionAuto;
        return DivisionVote.needed(auto, candidates(data, t).size());
    }

    private static boolean hasDivisions(String mode) {
        return GameModes.orAas(mode).vehicles() && !GameModes.isWarmup(mode) && !GameModes.isTraining(mode);
    }

    private static List<Division> candidates(WarfareWorldData data, String team) {
        boolean blue = team.equals("BLUE");
        var size = data.match.mapSizeBlocks > 0
                ? Division.MapSize.of(data.match.mapSizeBlocks, data.match.mapSizeBlocks)
                : null;
        return DivisionPlan.candidates(
                blue ? data.vehicles.blueDivisions : data.vehicles.redDivisions,
                data.match.gameMode,
                size,
                com.pwp.api.ServerRole.settings().community().lowOnlineBattle());
    }

    /** Раз в секунду до боя: открыть голосование, позвать игроков, подвести итог. */
    public static void tick(ServerLevel level, WarfareWorldData data) {
        long now = GameClock.serverTicks(level.getServer());
        for (String team : new String[] {"BLUE", "RED"}) {
            if (!pending(data, team)) continue;
            List<ServerPlayer> players = humans(level, team);
            Ballot ballot = BALLOTS.get(team);
            if (!data.match.waitingActive || ballot != null && now >= ballot.endTick) {
                resolve(level, data, team);
                continue;
            }
            if (ballot == null) {
                if (players.isEmpty()) continue;
                ballot = new Ballot();
                ballot.endTick = now + DivisionVote.SECONDS * 20L;
                BALLOTS.put(team, ballot);
            }
            for (ServerPlayer p : players) {
                if (ballot.invited.add(p.getUUID())) {
                    PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), new Open());
                }
            }
        }
    }

    /** GO: кто не успел — решается сейчас. */
    public static void resolveAll(ServerLevel level, WarfareWorldData data) {
        for (String team : new String[] {"BLUE", "RED"}) {
            if (BALLOTS.containsKey(team) && !DONE.contains(team)) resolve(level, data, team);
        }
        BALLOTS.clear();
    }

    private static void resolve(ServerLevel level, WarfareWorldData data, String team) {
        boolean blue = team.equals("BLUE");
        List<Division> list = candidates(data, team);
        Ballot ballot = BALLOTS.remove(team);
        DONE.add(team);
        if (list.isEmpty()) return;
        List<String> ids = list.stream().map(Division::id).toList();
        String winner = DivisionVote.winner(
                ids,
                ballot == null ? List.of() : ballot.votes.values(),
                blue ? data.match.blueDivision : data.match.redDivision,
                new Random());
        if (blue) data.match.blueDivision = winner;
        else data.match.redDivision = winner;
        data.chooseDivision(team);
        data.fillVehicleSpawnersFromFactionDefaults(level);
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        Division chosen = blue ? data.vehicles.blueDivision : data.vehicles.redDivision;
        if (chosen != null) {
            PacketHandler.tellTeam(
                    level.getServer(),
                    team,
                    Component.translatable(
                                    "pwpwarfare.divisions.vote.result",
                                    DivisionNames.of(
                                            blue ? data.match.blueFaction : data.match.redFaction,
                                            chosen.id(),
                                            chosen.displayName()))
                            .withStyle(ChatFormatting.GOLD));
        }
    }

    private static List<ServerPlayer> humans(ServerLevel level, String team) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!Bots.isBot(p) && team.equals(teamOf(p))) out.add(p);
        }
        return out;
    }

    private static String teamOf(ServerPlayer p) {
        String t = TeamVisibility.normalize(p.getTeam() != null ? p.getTeam().getName() : null);
        return "BLUE".equals(t) || "RED".equals(t) ? t : null;
    }

    // ------------------------------------------------------------ данные и сеть

    public static void registerData() {
        DataRequests.register(DATA_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return state(p).toString();
            }
        });
    }

    /** Только про свою команду: варианты с техникой и параметрами, голоса, остаток времени. */
    private static JsonObject state(ServerPlayer p) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        String team = teamOf(p);
        JsonObject o = new JsonObject();
        boolean active = team != null && pending(data, team);
        o.addProperty("active", active);
        if (!active) return o;
        Ballot ballot = BALLOTS.get(team);
        long left = ballot == null ? DivisionVote.SECONDS * 20L : ballot.endTick - GameClock.serverTicks(p.server);
        o.addProperty("seconds", Math.max(0, (left + 19) / 20));
        o.addProperty("faction", team.equals("BLUE") ? data.match.blueFaction : data.match.redFaction);
        o.addProperty("mine", ballot == null ? "" : ballot.votes.getOrDefault(p.getUUID(), ""));
        List<Division> list = candidates(data, team);
        Map<String, Integer> count = DivisionVote.count(
                list.stream().map(Division::id).toList(), ballot == null ? List.of() : ballot.votes.values());
        var pool = team.equals("BLUE") ? data.vehicles.blueFactionVehicles : data.vehicles.redFactionVehicles;
        JsonArray options = new JsonArray();
        for (Division d : list) {
            JsonObject x = new JsonObject();
            x.addProperty("id", d.id());
            x.addProperty("name", d.displayName());
            x.addProperty("icon", DivisionIcon.of(d));
            x.addProperty("votes", count.getOrDefault(d.id(), 0));
            x.addProperty("fobLimit", d.params().fobLimit(WarfareConfig.MAX_HUBS_PER_TEAM.get()));
            x.addProperty("supplyBonus", d.params().supplyBonus());
            x.add("vehicles", DivisionMatchup.vehicles(d, pool));
            options.add(x);
        }
        o.add("options", options);
        return o;
    }

    static void vote(ServerPlayer p, String divisionId) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        String team = teamOf(p);
        if (team == null || !pending(data, team)) {
            PlayerFeedback.deny(p, "pwpwarfare.divisions.vote.closed");
            return;
        }
        Ballot ballot = BALLOTS.get(team);
        if (ballot == null) return; // тик ещё не открыл голосование — клиент повторит
        for (Division d : candidates(data, team)) {
            if (d.id().equals(divisionId)) {
                ballot.votes.put(p.getUUID(), divisionId);
                return;
            }
        }
    }

    /** C2S: мой голос — только id дивизии, всё остальное проверяет сервер. */
    public record Vote(String division) implements Net.C2S {
        public static void encode(Vote m, FriendlyByteBuf b) {
            b.writeUtf(m.division, 64);
        }

        public static Vote decode(FriendlyByteBuf b) {
            return new Vote(b.readUtf(64));
        }

        @Override
        public String validate() {
            return division.isBlank() ? "division: empty" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            vote(sender, division);
        }
    }

    /** S2C: голосование открыто — показать экран или напомнить. */
    public record Open() implements Net.S2C {
        public static void encode(Open m, FriendlyByteBuf b) {}

        public static Open decode(FriendlyByteBuf b) {
            return new Open();
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.gui.DivisionVoteScreen.invite();
        }
    }

    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Vote.class, Vote::encode, Vote::decode)
                .s2c(Open.class, Open::encode, Open::decode)
                .nextId();
    }
}
