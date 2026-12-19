package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.network.PacketVehicleDriveAnswer;
import com.pigeostudios.pwp.warfare.network.PacketVehicleDriveRequest;
import com.pigeostudios.pwp.warfare.vehicles.DriveRequests;
import com.pigeostudios.pwp.warfare.vehicles.VehicleActions;
import com.pigeostudios.pwp.warfare.vehicles.VehicleActions.Action;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Радиальное меню техники (этап 17a, как в Squad): закрепить за отрядом, «только мой отряд», открепить,
 * запросить вождение, разрешить/отказать. Правила — {@link VehicleActions} (pwp-logic); клиент присылает только
 * id машины и действие, сервер всё пересчитывает сам. Тип данных {@link #DATA_TYPE} — пункты для радиалки.
 * Запросы на вождение общие с прежними ссылками в чате ({@code /vrequest}, {@code /vanswer}).
 */
public final class VehicleActionService {
    public static final String DATA_TYPE = "vehicleActions";
    /** Дальше — не машина «перед тобой» (как дальность взаимодействия). */
    static final double MAX_DIST = 8.0;

    private static final DriveRequests REQUESTS = new DriveRequests();

    private VehicleActionService() {}

    public static void register() {
        DataRequests.register(DATA_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                // кривое значение от клиента — «нет машины», а не исключение со стеком в лог на каждый запрос
                int id = -1;
                if (q != null && q.get("entityId") instanceof com.google.gson.JsonPrimitive prim && prim.isNumber()) {
                    id = prim.getAsInt();
                }
                return describe(p, id).toString();
            }
        });
    }

    /** Пункты радиалки для машины {@code entityId}: {entityId, actions[], requests[{uuid,name}], locked}. */
    static JsonObject describe(ServerPlayer p, int entityId) {
        JsonObject o = new JsonObject();
        o.addProperty("entityId", entityId);
        JsonArray actions = new JsonArray();
        JsonArray requests = new JsonArray();
        Entity v = vehicle(p, entityId);
        if (v != null) {
            VehicleActions.State s = state(p, v);
            boolean truck = LogisticsService.isTruck(v);
            boolean[] ctx = truck
                    ? LogisticsService.context(
                            p.serverLevel(), v, WarfareData.of(v).getString(WarfareKeys.VEHICLE_TEAM))
                    : new boolean[] {false, false, false};
            for (Action a : VehicleActions.logistics(s.ownTeam(), truck, ctx[0], ctx[1], ctx[2])) actions.add(a.id());
            // запасы и места чужой машины врагу не уходят (античит): глазом их не видно, а меню открывается в 8 блоках
            // от любой машины — враг узнавал, сколько материалов везёт грузовик и сколько мест свободно
            boolean seeStock = com.pigeostudios.pwp.warfare.match.TeamVisibility.visible(
                    WarfareData.of(v).getString(WarfareKeys.VEHICLE_TEAM),
                    com.pigeostudios.pwp.warfare.network.PacketHandler.viewerKey(p));
            if (truck && seeStock) {
                o.addProperty("build", LogisticsService.build(v));
                o.addProperty("ammo", LogisticsService.ammo(v));
                o.addProperty("cap", LogisticsService.capacity(v));
            }
            for (Action a : VehicleActions.supply(s.ownTeam(), hasPool(v))) actions.add(a.id());
            for (Action a : VehicleActions.available(s)) actions.add(a.id());
            boolean staff = com.pwp.api.security.PwpPermissions.has(p, com.pwp.api.security.StaffPerm.VEHICLES);
            for (Action a : VehicleActions.admin(staff, padOf(p, v) != null)) actions.add(a.id());
            boolean lobbyV = LobbyRangeService.isVehicle(v);
            for (Action a : VehicleActions.training(
                    training(p) || lobbyV, s.ownTeam() || lobbyV, padOf(p, v) != null || lobbyV)) actions.add(a.id());
            if (seeStock) {
                o.addProperty("mats", WarfareData.of(v).getInt(WarfareKeys.VEHICLE_MATS));
                o.addProperty("pool", hasPool(v));
            }
            o.addProperty(
                    "roleSource",
                    com.pigeostudios.pwp.warfare.build.RoleSource.ofVehicle(category(p, v))
                            .name());
            if (s.squadLeader()) {
                for (DriveRequests.Request r : pendingForLeader(p, v)) {
                    JsonObject e = new JsonObject();
                    e.addProperty("uuid", r.playerId());
                    e.addProperty("name", r.playerName());
                    requests.add(e);
                }
            }
            o.addProperty("locked", s.locked());
            // «Сесть» и раздел «Пассажиры» (лидер в машине своего отряда)
            boolean in = p.getVehicle() != null && p.getVehicle().getRootVehicle() == v;
            int free = freeSeats(v);
            if (seeStock) o.addProperty("free", free);
            if (com.pigeostudios.pwp.warfare.vehicles.PassengerRules.canEnter(s.ownTeam(), in, free))
                actions.add(Action.ENTER.id());
            if (com.pigeostudios.pwp.warfare.vehicles.PassengerRules.canManage(
                    s.ownTeam(),
                    s.squadLeader(),
                    s.claimSquad() != 0 && s.claimAlive() && s.playerSquad() == s.claimSquad(),
                    s.claimSquad() != 0 && s.claimAlive(),
                    in)) {
                JsonArray ps = new JsonArray();
                for (Entity pass : v.getPassengers()) {
                    if (pass == p || !(pass instanceof ServerPlayer sp)) continue;
                    JsonObject e = new JsonObject();
                    e.addProperty("uuid", sp.getStringUUID());
                    e.addProperty("name", sp.getGameProfile().getName());
                    e.addProperty("seat", seatOf(v, sp) + 1);
                    ps.add(e);
                }
                o.add("passengers", ps);
            }
            // раздел «Двигатель» (как в Squad — у водителя всегда): пункт, прогресс запуска, время запуска
            var engine = EngineStartService.item(p, v);
            if (engine != com.pigeostudios.pwp.warfare.vehicles.EngineMenu.Item.NONE) {
                JsonObject e = new JsonObject();
                e.addProperty("item", engine.id());
                e.addProperty("progress", EngineStartService.progress(p, v));
                e.addProperty("ticks", EngineStartService.startTicks(v));
                e.addProperty("canStop", com.pigeostudios.pwp.warfare.vehicles.FcpEngine.canStop(v));
                o.add("engine", e);
            }
        }
        o.add("actions", actions);
        o.add("requests", requests);
        return o;
    }

    /** У машины есть свой запас боеприпасов (логистика): из него пополняют кит и меняют роль. */
    public static boolean hasPool(Entity v) {
        return WarfareData.of(v).contains(WarfareKeys.VEHICLE_MAX_MATS);
    }

    /** Категория пула машины ("" — неизвестна). */
    public static String category(ServerPlayer p, Entity v) {
        for (var rec : WarfareWorldData.get(p.serverLevel()).vehicles.markedVehicles) {
            if (v.getUUID().equals(rec.uuid)) return rec.category == null ? "" : rec.category;
        }
        return "";
    }

    /** Пополнить кит из запаса машины (как у ФОБа: цена роли, частично при нехватке). */
    static void rearm(ServerPlayer p, Entity v) {
        WarfareData d = WarfareData.of(v);
        var r = com.pigeostudios.pwp.warfare.network.ResupplyHandler.refillKit(p, d.getInt(WarfareKeys.VEHICLE_MATS));
        com.pigeostudios.pwp.warfare.network.ResupplyHandler.tellRefill(p, r);
        if (r.denyKey() == null && r.spend() > 0) {
            d.putInt(WarfareKeys.VEHICLE_MATS, Math.max(0, d.getInt(WarfareKeys.VEHICLE_MATS) - r.spend()));
        }
    }

    /** Машина своей стороны рядом с игроком (или под ним); иначе null. */
    static Entity vehicle(ServerPlayer p, int entityId) {
        Entity v = p.serverLevel().getEntity(entityId);
        if (v == null) return null;
        // машина PWP или машина танкодрома лобби (без команды: меню J — «Починить»/«Вернуть»)
        if (!WarfareData.of(v).contains(WarfareKeys.VEHICLE_TEAM) && !LobbyRangeService.isVehicle(v)) return null;
        // постройка-установка (ДШК, АГС, «Корнет», миномёт, РЭБ) — не техника: ни закрепления, ни замка, ни ролей
        if (Emplacements.is(v)) return null;
        // поставленная мина (Claymore/TM-62) записана как «техника» ради значка — меню машины у неё нет
        if (WarfareWorldData.VehicleRecord.isMine(v)) return null;
        if (p.getVehicle() != v && p.distanceTo(v) > MAX_DIST) return null;
        return v;
    }

    static String team(ServerPlayer p) {
        return com.pigeostudios.pwp.warfare.util.Teams.of(p);
    }

    static VehicleActions.State state(ServerPlayer p, Entity v) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        String team = team(p);
        String vTeam = WarfareData.of(v).getString(WarfareKeys.VEHICLE_TEAM);
        int claim = WarfareData.of(v).getInt(WarfareKeys.VEHICLE_CLAIM_SQUAD);
        String claimTeam = WarfareData.of(v).getString(WarfareKeys.VEHICLE_CLAIM_TEAM);
        boolean alive = claim != 0
                && data.squadRegistry.squads.stream()
                        .anyMatch(s -> s.id == claim && s.team.equalsIgnoreCase(claimTeam));
        int mySquad = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
        boolean leader = WarfareData.of(p).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
        boolean fresh = WarfareData.of(v).getBoolean(WarfareKeys.FRESH_VEHICLE)
                && PacketVehicleDriveRequest.needsLeaderPermission(v);
        boolean pending = leader && !pendingForLeader(p, v).isEmpty();
        boolean driverEngineOff = p.getVehicle() == v
                && v.getFirstPassenger() == p
                && com.pigeostudios.pwp.warfare.vehicles.FcpEngine.state(v)
                        == com.pigeostudios.pwp.warfare.vehicles.FcpEngine.OFF;
        return new VehicleActions.State(
                !team.isEmpty() && team.equalsIgnoreCase(vTeam),
                leader,
                // id отрядов уникальны только внутри команды: отряд чужой команды не «мой»
                claimTeam.isEmpty() || claimTeam.equalsIgnoreCase(team) ? mySquad : -1,
                claim,
                alive,
                WarfareData.of(v).getBoolean(WarfareKeys.VEHICLE_LOCKED),
                fresh,
                pending,
                !team.isEmpty() && MarkerManager.isCommander(p, team),
                claimsOf(data, team, mySquad, v.getUUID()),
                driverEngineOff);
    }

    /** Свободных мест в машине (SBW — по числу мест, прочее — одно место без пассажиров). */
    static int freeSeats(Entity v) {
        int max = v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve
                ? ve.getMaxPassengers()
                : 1;
        return Math.max(0, max - v.getPassengers().size());
    }

    static int seatOf(Entity v, Entity passenger) {
        return v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve
                ? ve.getSeatIndex(passenger)
                : v.getPassengers().indexOf(passenger);
    }

    /** «Сесть» / «Высадить» / «Пересадить» (решение — PassengerRules, посадка — обычные правила EntityMountEvent). */
    static void passengers(ServerPlayer p, Entity v, Action a, String target) {
        VehicleActions.State s = state(p, v);
        boolean in = p.getVehicle() != null && p.getVehicle().getRootVehicle() == v;
        if (a == Action.ENTER) {
            if (!com.pigeostudios.pwp.warfare.vehicles.PassengerRules.canEnter(s.ownTeam(), in, freeSeats(v))) {
                PlayerFeedback.deny(
                        p, s.ownTeam() ? "pwpwarfare.vehicle_menu.enter.full" : "pwpwarfare.msg.vehicle.enemy");
                return;
            }
            // кит экипажа, закрепление, замок, «до старта за руль нельзя» — проверит EntityMountEvent (с причиной)
            if (!p.startRiding(v)) PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.enter.failed");
            return;
        }
        boolean mine = s.claimSquad() != 0 && s.claimAlive() && s.playerSquad() == s.claimSquad();
        if (!com.pigeostudios.pwp.warfare.vehicles.PassengerRules.canManage(
                s.ownTeam(), s.squadLeader(), mine, s.claimSquad() != 0 && s.claimAlive(), in)) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.not_allowed");
            return;
        }
        UUID who = parseUuid(target);
        ServerPlayer passenger = null;
        for (Entity e : v.getPassengers())
            if (e instanceof ServerPlayer sp && sp.getUUID().equals(who) && sp != p) passenger = sp;
        if (passenger == null) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.passenger.gone");
            return;
        }
        if (a == Action.EJECT) {
            passenger.stopRiding();
            PlayerFeedback.info(
                    passenger,
                    "pwpwarfare.vehicle_menu.passenger.ejected_you",
                    p.getGameProfile().getName());
            PlayerFeedback.info(
                    p,
                    "pwpwarfare.vehicle_menu.passenger.ejected",
                    passenger.getGameProfile().getName());
            return;
        }
        if (!(v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve)) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.passenger.no_seats");
            return;
        }
        boolean[] occupied = new boolean[ve.getMaxPassengers()];
        for (Entity e : v.getPassengers()) {
            int i = ve.getSeatIndex(e);
            if (i >= 0 && i < occupied.length) occupied[i] = true;
        }
        int seat = com.pigeostudios.pwp.warfare.vehicles.PassengerRules.freeSeat(occupied);
        if (seat < 0 || !ve.changeSeat(passenger, seat)) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.passenger.no_seats");
            return;
        }
        PlayerFeedback.info(
                p,
                "pwpwarfare.vehicle_menu.passenger.moved",
                passenger.getGameProfile().getName(),
                seat + 1);
    }

    /**
     * Закрепление за распавшимся отрядом — снять (с замком), как в Squad. Номера отрядов переиспользуются
     * ({@code SquadActions} берёт наименьший свободный): новый отряд с тем же номером получал чужую машину вместе с
     * замком «только мой отряд» и лимитом закреплений. Зовётся из тика синхронизации записей техники.
     */
    public static void releaseOrphanClaim(WarfareWorldData data, Entity v) {
        WarfareData d = WarfareData.of(v);
        int claim = d.getInt(WarfareKeys.VEHICLE_CLAIM_SQUAD);
        if (claim == 0) return;
        String claimTeam = d.getString(WarfareKeys.VEHICLE_CLAIM_TEAM);
        for (var s : data.squadRegistry.squads) {
            if (s.id == claim && s.team.equalsIgnoreCase(claimTeam)) return;
        }
        d.remove(WarfareKeys.VEHICLE_CLAIM_SQUAD);
        d.remove(WarfareKeys.VEHICLE_CLAIM_TEAM);
        d.remove(WarfareKeys.VEHICLE_LOCKED);
    }

    /**
     * Закрепления за распавшимися отрядами — снять сразу (отряд распался, распущен): номер отряда тут же может взять
     * новый отряд, а тик записей техники снимал бы их только через 10 тиков. Машины во всех измерениях.
     */
    public static void releaseOrphanClaims(net.minecraft.server.MinecraftServer server, WarfareWorldData data) {
        if (server == null || data == null) return;
        for (var r : data.vehicles.markedVehicles) {
            if (r.claimSquad == 0) continue;
            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                Entity v = level.getEntity(r.uuid);
                if (v == null) continue;
                releaseOrphanClaim(data, v);
                r.claimSquad = WarfareData.of(v).getInt(WarfareKeys.VEHICLE_CLAIM_SQUAD);
                break;
            }
        }
    }

    /**
     * Сколько машин команды держит отряд: закреплённые живые (кроме {@code except}) и резервы площадок ({@code
     * PadReserve}) — общий лимит {@code VehicleClaim.MAX_PER_SQUAD}.
     */
    public static int claimsOf(WarfareWorldData data, String team, int squad, UUID except) {
        if (squad == 0) return 0;
        int n = 0;
        for (var r : data.vehicles.markedVehicles) {
            if (r.claimSquad == squad && r.team != null && r.team.equalsIgnoreCase(team) && !r.uuid.equals(except)) n++;
        }
        // резерв слота — тоже «машина за отрядом» (раньше отряд держал 2 закрепления и ещё резервы сверху)
        for (var pad : data.vehicles.pads.values()) {
            if (pad.reservedSquad == squad && pad.team != null && pad.team.equalsIgnoreCase(team)) n++;
        }
        return n;
    }

    /** Запросы на машину от игроков отряда этого лидера. */
    static java.util.List<DriveRequests.Request> pendingForLeader(ServerPlayer leader, Entity v) {
        int squad = WarfareData.of(leader).getInt(WarfareKeys.SQUAD_ID);
        return REQUESTS.pending(v.getStringUUID(), GameClock.realMillis()).stream()
                .filter(r -> {
                    ServerPlayer req = leader.server.getPlayerList().getPlayer(UUID.fromString(r.playerId()));
                    return req != null
                            && team(req).equals(team(leader))
                            && WarfareData.of(req).getInt(WarfareKeys.SQUAD_ID) == squad;
                })
                .toList();
    }

    /** Запрос отправлен (радиалкой или ссылкой в чате) — лидер увидит его в радиалке. */
    public static void noteRequest(Entity vehicle, ServerPlayer requester) {
        REQUESTS.add(
                vehicle.getStringUUID(),
                requester.getStringUUID(),
                requester.getGameProfile().getName(),
                GameClock.realMillis());
    }

    /** Ответ дан (радиалкой или ссылкой в чате). */
    public static void noteAnswer(Entity vehicle, UUID requester) {
        REQUESTS.remove(vehicle.getStringUUID(), requester.toString());
    }

    public static void forget(ServerPlayer p) {
        REQUESTS.forgetPlayer(p.getStringUUID());
    }

    static void execute(ServerPlayer p, int entityId, Action a, String target) {
        Entity v = vehicle(p, entityId);
        if (v == null) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.far");
            return;
        }
        if (a == Action.ADMIN_RETURN || a == Action.ADMIN_RESPAWN) {
            adminRemove(p, v, a == Action.ADMIN_RESPAWN);
            return;
        }
        if (a == Action.RANGE_REPAIR || a == Action.RANGE_RESET) {
            trainingAction(p, v, a);
            return;
        }
        // остов — не машина: груз не выгрузить, кит не пополнить, не закрепить, не сесть (админ и стрельбище — выше)
        if (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(v)) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.wreck");
            return;
        }
        if (a == Action.ENTER || a == Action.EJECT || a == Action.MOVE_SEAT) {
            passengers(p, v, a, target);
            return;
        }
        if (a == Action.ENGINE || a == Action.ENGINE_STOP || a == Action.ENGINE_CANCEL) {
            // раздел «Двигатель» — свои правила (EngineMenu), водителю любой команды
            switch (a) {
                case ENGINE -> EngineStartService.start(p, v);
                case ENGINE_STOP -> EngineStartService.stop(p, v);
                default -> EngineStartService.cancel(p, v);
            }
            return;
        }
        VehicleActions.State s = state(p, v);
        if (a == Action.UNLOAD_BUILD
                || a == Action.UNLOAD_AMMO
                || a == Action.LOAD_BUILD
                || a == Action.LOAD_AMMO
                || a == Action.UNLOAD_ALL
                || a == Action.LOAD_SPLIT) {
            if (!s.ownTeam() || !LogisticsService.isTruck(v)) {
                PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.not_allowed");
                return;
            }
            // перенос идёт во времени (LogisticsService): тот же пункт ещё раз — отмена
            LogisticsService.Job job =
                    switch (a) {
                        case UNLOAD_BUILD -> LogisticsService.Job.UNLOAD_BUILD;
                        case UNLOAD_AMMO -> LogisticsService.Job.UNLOAD_AMMO;
                        case UNLOAD_ALL -> LogisticsService.Job.UNLOAD_ALL;
                        case LOAD_BUILD -> LogisticsService.Job.LOAD_BUILD;
                        case LOAD_AMMO -> LogisticsService.Job.LOAD_AMMO;
                        default -> LogisticsService.Job.SPLIT;
                    };
            LogisticsService.start(p, v, job, com.pwp.api.util.Parse.intOr(target, 50));
            return;
        }
        if (a == Action.REARM || a == Action.ROLES) {
            // смена роли — экран на клиенте (RoleChangeService); здесь — только пополнение
            if (a == Action.REARM
                    && VehicleActions.supply(s.ownTeam(), hasPool(v)).contains(a)) rearm(p, v);
            else if (a == Action.REARM) PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.not_allowed");
            return;
        }
        if (!VehicleActions.allowed(s, a)) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.not_allowed");
            return;
        }
        WarfareData d = WarfareData.of(v);
        switch (a) {
            case ENGINE, ENGINE_STOP, ENGINE_CANCEL, ENTER, EJECT, MOVE_SEAT -> {}
            case CLAIM -> {
                d.putInt(WarfareKeys.VEHICLE_CLAIM_SQUAD, WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID));
                // учёт для лимита — сразу, не ждать синхронизации записей раз в 5 тиков
                for (var r : WarfareWorldData.get(p.serverLevel()).vehicles.markedVehicles) {
                    if (r.uuid.equals(v.getUUID()))
                        r.claimSquad = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
                }
                d.putString(WarfareKeys.VEHICLE_CLAIM_TEAM, team(p));
                PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.claimed");
            }
            case RELEASE -> {
                d.remove(WarfareKeys.VEHICLE_CLAIM_SQUAD);
                d.remove(WarfareKeys.VEHICLE_CLAIM_TEAM);
                d.remove(WarfareKeys.VEHICLE_LOCKED);
                PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.released");
            }
            case LOCK -> {
                d.putBoolean(WarfareKeys.VEHICLE_LOCKED, true);
                PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.locked");
            }
            case UNLOCK -> {
                d.remove(WarfareKeys.VEHICLE_LOCKED);
                PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.unlocked");
            }
            case REQUEST_DRIVE -> PacketVehicleDriveRequest.handleRequest(p, entityId);
            case REARM,
                    ROLES,
                    UNLOAD_BUILD,
                    UNLOAD_AMMO,
                    LOAD_BUILD,
                    LOAD_AMMO,
                    UNLOAD_ALL,
                    LOAD_SPLIT,
                    ADMIN_RETURN,
                    ADMIN_RESPAWN,
                    RANGE_REPAIR,
                    RANGE_RESET -> {}
            case APPROVE, DENY -> {
                UUID who = parseUuid(target);
                boolean known = who != null
                        && pendingForLeader(p, v).stream()
                                .anyMatch(r -> r.playerId().equals(who.toString()));
                if (!known) {
                    PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.no_request");
                    return;
                }
                PacketVehicleDriveAnswer.handleAnswer(p, a == Action.APPROVE, entityId, who);
            }
        }
    }

    /** Площадка, с которой выехала машина; null — машина вне площадок (поставлена вручную). */
    static com.pigeostudios.pwp.warfare.world.VehiclePad padOf(ServerPlayer p, Entity v) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        for (var rec : data.vehicles.markedVehicles) {
            if (v.getUUID().equals(rec.uuid) && rec.spawnerPos != null) return data.vehicles.padAt(rec.spawnerPos);
        }
        return null;
    }

    /**
     * Админ: убрать машину (экипаж высаживается, тикеты не снимаются) — в пул по таймеру респавна площадки или
     * {@code respawnNow} — новая на той же площадке сразу. Через {@code AdminAction} — с записью в аудит.
     */
    static void adminRemove(ServerPlayer p, Entity v, boolean respawnNow) {
        String action = respawnNow ? "vehicle.respawn" : "vehicle.return";
        var level = p.serverLevel();
        String details = v.getType().toShortString() + " " + v.getStringUUID() + " @"
                + v.blockPosition().toShortString();
        com.pwp.coreclient.network.data.AdminAction.runLocal(
                p, action, com.pwp.api.security.StaffPerm.VEHICLES, details, () -> {
                    WarfareWorldData data = WarfareWorldData.get(level);
                    var pad = padOf(p, v);
                    if (respawnNow && pad == null) return "pwpwarfare.vehicle_menu.admin.no_pad";
                    v.ejectPassengers();
                    data.vehicles.markedVehicles.removeIf(r -> r.uuid.equals(v.getUUID()));
                    data.removeApprovedDrivers(v.getUUID());
                    removeQuietly(v);
                    if (respawnNow) pad.timer.forceNow(GameClock.worldTicks(level));
                    data.setDirty();
                    com.pigeostudios.pwp.warfare.network.PacketHandler.sendToAllClients(level, data);
                    PlayerFeedback.info(
                            p,
                            respawnNow
                                    ? "pwpwarfare.vehicle_menu.admin.respawned"
                                    : "pwpwarfare.vehicle_menu.admin.returned");
                    return null;
                });
    }

    /** Режим «Стрельбище» на сервере игрока. */
    static boolean training(ServerPlayer p) {
        return com.pwp.api.match.GameModes.isTraining(WarfareWorldData.get(p.serverLevel()).match.gameMode);
    }

    /**
     * «Стрельбище» (docs/VEHICLE_GUIDE.md): починить и пополнить сразу или вернуть машину на площадку (новая встаёт
     * сразу). Право пересчитывает сервер: режим, своя машина, у возврата — площадка.
     */
    static void trainingAction(ServerPlayer p, Entity v, Action a) {
        if (LobbyRangeService.isVehicle(v)) {
            // танкодром лобби: починить — прочность и БК, вернуть — убрать (новую берут в карточке «Стрельбище»)
            if (a == Action.RANGE_REPAIR) LobbyRangeService.repairVehicle(p, v);
            else LobbyRangeService.returnVehicle(p, v);
            return;
        }
        VehicleActions.State s = state(p, v);
        var pad = padOf(p, v);
        if (!VehicleActions.training(training(p), s.ownTeam(), pad != null).contains(a)) {
            PlayerFeedback.deny(p, "pwpwarfare.range.menu_denied");
            return;
        }
        if (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(v) && a == Action.RANGE_REPAIR) {
            PlayerFeedback.deny(p, "pwpwarfare.range.wreck");
            return;
        }
        var level = p.serverLevel();
        if (a == Action.RANGE_REPAIR) {
            if (v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve)
                ve.setHealth(ve.getMaxHealth());
            var spawner = WarfareData.of(v).contains(WarfareKeys.SPAWNER_POS)
                    ? net.minecraft.core.BlockPos.of(WarfareData.of(v).getLong(WarfareKeys.SPAWNER_POS))
                    : null;
            // loadout == null — слота нет или чанк старого блока-спавнера выгружен: только ремонт (раньше NPE)
            var loadout = spawner == null ? null : VehiclePadService.loadout(level, spawner);
            if (loadout != null) {
                v.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
                        .ifPresent(h -> {
                            if (!(h instanceof net.minecraftforge.items.IItemHandlerModifiable m)) return;
                            int n = Math.min(32, m.getSlots());
                            for (int i = 0; i < n; i++) m.setStackInSlot(i, loadout.apply(i + 1));
                        });
            }
            PlayerFeedback.info(p, "pwpwarfare.range.repaired");
            return;
        }
        WarfareWorldData data = WarfareWorldData.get(level);
        v.ejectPassengers();
        data.vehicles.markedVehicles.removeIf(r -> r.uuid.equals(v.getUUID()));
        data.removeApprovedDrivers(v.getUUID());
        removeQuietly(v);
        pad.timer.forceNow(GameClock.worldTicks(level));
        data.setDirty();
        com.pigeostudios.pwp.warfare.network.PacketHandler.sendToAllClients(level, data);
        PlayerFeedback.info(p, "pwpwarfare.range.reset");
    }

    /**
     * Убрать машину без последствий боя: {@code discard()} — это {@code RemovalReason.DISCARDED}, его
     * {@code shouldDestroy()} = true, и {@link com.pigeostudios.pwp.warfare.events.VehicleLossEvents} снимал тикеты
     * как за потерю, а SBW высыпал груз на землю. Перед удалением — без штрафа и последнего урона, груз и запас
     * логистики очищаются (машина уходит в пул целиком).
     */
    public static void removeQuietly(Entity v) {
        WarfareData d = WarfareData.of(v);
        d.remove(WarfareKeys.TICKET_PENALTY);
        d.remove(WarfareKeys.LAST_DAMAGER);
        emptyCargo(v);
        v.discard();
    }

    /** Груз, БК и запас логистики машины — в никуда: SBW высыпает инвентарь на землю при удалении. */
    public static void emptyCargo(Entity v) {
        WarfareData d = WarfareData.of(v);
        d.remove(WarfareKeys.VEHICLE_MATS);
        d.remove(WarfareKeys.VEHICLE_BUILD);
        d.remove(WarfareKeys.INITIAL_LOADOUT);
        if (v instanceof net.minecraft.world.Container c) c.clearContent();
        v.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
                .ifPresent(h -> {
                    if (h instanceof net.minecraftforge.items.IItemHandlerModifiable m) {
                        for (int i = 0; i < m.getSlots(); i++)
                            m.setStackInSlot(i, net.minecraft.world.item.ItemStack.EMPTY);
                    }
                });
    }

    private static UUID parseUuid(String s) {
        try {
            return s == null || s.isEmpty() ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** C2S: действие над машиной. Только id машины, действие и (для ответа) UUID просившего. */
    public record Act(int entityId, String action, String target) implements Net.C2S {
        public static void encode(Act m, FriendlyByteBuf b) {
            b.writeVarInt(m.entityId);
            b.writeUtf(m.action, 16);
            b.writeUtf(m.target, 36);
        }

        public static Act decode(FriendlyByteBuf b) {
            return new Act(b.readVarInt(), b.readUtf(16), b.readUtf(36));
        }

        @Override
        public String validate() {
            if (Action.parse(action) == null) return "action: " + action;
            return Validate.first(
                    Validate.range("entityId", entityId, 0, Integer.MAX_VALUE),
                    Validate.optionalText("target", target, 36));
        }

        @Override
        public void handle(ServerPlayer sender) {
            execute(sender, entityId, Action.parse(action), target);
        }
    }

    /** Протокол 10 — в самый конец канала (после способностей командира). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Act.class, Act::encode, Act::decode)
                .nextId();
    }
}
