package com.pigeostudios.pwp.warfare.bots;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.SquadPick;
import com.pigeostudios.pwp.warfare.network.PacketVehicleDriveRequest;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.stats.PlayerMatchStats;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.lobby.match.MatchAllocator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Разовые приказы болванчикам. Приказы «как игрок» ({@code VEHICLE}, {@code TRY_SQUAD}, {@code SWITCH}) идут по тем же
 * правилам, что и у людей, и отвечают отчётом: кому можно, а кому отказал сервер и почему.
 */
public final class BotOrders {
    private static final String E = "pwpwarfare.bots.error.";
    public static final String ERR_MATCH_ONLY = E + "match_only";
    public static final String ERR_LOBBY_ONLY = E + "lobby_only";
    public static final String ERR_NEED_PLAYER = E + "need_player";
    private static final String ERR_NO_SQUAD = E + "no_squad";
    private static final String ERR_NO_VEHICLE = E + "no_vehicle";
    private static final String ERR_NO_POINT = E + "no_point";
    private static final String ERR_NO_BATTLE = E + "no_battle";
    private static final String ERR_NO_MATCH = E + "no_match";
    private static final String ERR_NO_ENEMY = E + "no_enemy";

    /** Где ищется техника вокруг админа. */
    private static final double VEHICLE_RADIUS = 64;

    public enum Order {
        /** Все ко мне. */
        HERE(true, false),
        /** Сразу на доступную точку захвата своей команды. */
        POINT(false, false),
        /** В мой отряд (нет отряда — создать; не хватает своих — перевести из другой команды). */
        MY_SQUAD(true, false),
        /** Сесть в мою технику (или в ту, на которую смотрю; иначе в ближайшую своей команды) — как игрок. */
        VEHICLE(true, false),
        /** Проситься в мой отряд, как игрок: проверка замка и мест. */
        TRY_SQUAD(true, false),
        /** Сменить команду, как игрок: проверка баланса и кулдауна. */
        SWITCH(false, false),
        /** Все из техники. */
        DISMOUNT(false, false),
        /** Все в противоположную команду без проверок. */
        SWAP(false, false),
        /** Накрутить случайную статистику матча (проверка табло и итогов). */
        STATS(false, false),
        /** Синие и красные встают друг напротив друга и открывают огонь — статистика набирается по-настоящему. */
        FIGHT(false, false),
        /** Вражеский бот уничтожает технику (на которую смотрю): потеря, тикеты и зачёт — обычным путём. */
        DESTROY(false, false),
        /** Из лобби в идущий матч: как кнопка «Играть» — переброс или очередь. */
        JOIN(false, true),
        /** Две минуты оттаскивать раненых союзников рядом (по 8 с, с паузой) — проверка перетаскивания. */
        DRAG(false, false);

        private final boolean needsPlayer;
        private final boolean lobby;

        Order(boolean needsPlayer, boolean lobby) {
            this.needsPlayer = needsPlayer;
            this.lobby = lobby;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        public boolean lobbyOnly() {
            return lobby;
        }

        /** null — неизвестный id. */
        public static Order byId(String id) {
            for (Order o : values()) {
                if (o.id().equals(id)) return o;
            }
            return null;
        }
    }

    private BotOrders() {}

    /**
     * @param admin кто приказал; null — консоль (приказы «ко мне» тогда невозможны)
     * @param team кому приказ: ALL, BLUE или RED
     * @param report куда писать отчёт приказов «как игрок»
     * @return null или ключ ошибки
     */
    public static String run(
            MinecraftServer server, ServerPlayer admin, Order order, String team, Consumer<Component> report) {
        if (order.lobby != BotService.isLobby()) return order.lobby ? ERR_LOBBY_ONLY : ERR_MATCH_ONLY;
        if (order.needsPlayer && admin == null) return ERR_NEED_PLAYER;
        List<ServerPlayer> bots = BotService.bots(server);
        if (!team.equals("ALL")) bots.removeIf(b -> !Teams.of(b).equals(team));
        if (bots.isEmpty()) return BotService.ERR_NONE;
        return switch (order) {
            case HERE -> gather(admin, bots);
            case POINT -> toPoints(bots);
            case MY_SQUAD -> joinSquadOf(admin, bots);
            case VEHICLE -> board(admin, bots, report);
            case TRY_SQUAD -> trySquad(admin, bots, report);
            case SWITCH -> switchTeams(bots, admin, report);
            case DISMOUNT -> dismount(bots);
            case SWAP -> swap(bots);
            case STATS -> randomStats(bots);
            case JOIN -> joinMatch(bots);
            case FIGHT -> fight(admin, bots);
            case DESTROY -> destroy(admin, bots, report);
            case DRAG -> armDrag(bots);
        };
    }

    /** Сколько тиков действует приказ «тащить раненых». */
    private static final int DRAG_ARMED_TICKS = 2 * 60 * 20;

    private static String armDrag(List<ServerPlayer> bots) {
        long until = GameClock.serverTicks(bots.get(0).server) + DRAG_ARMED_TICKS;
        for (ServerPlayer bot : bots) {
            BotBrain brain = BotService.BRAINS.get(bot.getUUID());
            if (brain != null) brain.dragArmedUntil = until;
        }
        return null;
    }

    static boolean movable(ServerPlayer bot) {
        return !bot.isDeadOrDying()
                && !bot.isSpectator()
                && !WarfareData.of(bot).getBoolean(WarfareKeys.IS_DOWNED);
    }

    /** Все — кольцами вокруг админа. */
    private static String gather(ServerPlayer admin, List<ServerPlayer> bots) {
        int i = 0;
        for (ServerPlayer bot : bots) {
            if (!movable(bot)) continue;
            double angle = i * 2.4;
            double radius = 3 + i / 8 * 2;
            i++;
            place(
                    bot,
                    admin.serverLevel(),
                    admin.getX() + Math.cos(angle) * radius,
                    admin.getY(),
                    admin.getZ() + Math.sin(angle) * radius);
        }
        return null;
    }

    private static String toPoints(List<ServerPlayer> bots) {
        boolean any = false;
        for (ServerPlayer bot : bots) {
            BotBrain brain = BotService.BRAINS.get(bot.getUUID());
            if (brain == null || !movable(bot)) continue;
            Vec3 target = BotBrain.captureTarget(bot, WarfareWorldData.get(bot.serverLevel()), brain.index);
            if (target == null) continue;
            place(bot, bot.serverLevel(), target.x, target.y, target.z);
            any = true;
        }
        return any ? null : ERR_NO_POINT;
    }

    /** Телепорт; если на запрошенной высоте занято — на поверхность. */
    private static void place(ServerPlayer bot, ServerLevel level, double x, double y, double z) {
        bot.stopRiding();
        BlockPos wanted = BlockPos.containing(x, y, z);
        level.getChunk(wanted);
        boolean free =
                level.getBlockState(wanted).getCollisionShape(level, wanted).isEmpty()
                        && level.getBlockState(wanted.above())
                                .getCollisionShape(level, wanted.above())
                                .isEmpty();
        double height = free
                ? y
                : level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wanted)
                        .getY();
        bot.teleportTo(level, x, height, z, bot.getYRot(), 0);
        level.getChunkSource().move(bot);
        BotBrain brain = BotService.BRAINS.get(bot.getUUID());
        if (brain != null) brain.forgetPlace();
    }

    private static String joinSquadOf(ServerPlayer admin, List<ServerPlayer> bots) {
        String team = Teams.of(admin);
        if (team.isEmpty()) return ERR_NO_SQUAD;
        SquadActions.createOwn(admin);
        WarfareWorldData data = WarfareWorldData.get(admin.serverLevel());
        WarfareWorldData.Squad mine = SquadActions.getPlayerSquad(admin.getScoreboardName(), data);
        if (mine == null) return ERR_NO_SQUAD;
        // сначала свои по команде, потом перевести из другой
        List<ServerPlayer> ordered = new ArrayList<>(bots);
        ordered.sort(Comparator.comparing(b -> !Teams.of(b).equals(team)));
        for (ServerPlayer bot : ordered) {
            if (mine.members.size() >= SquadPick.MAX_MEMBERS) break;
            if (mine.members.contains(bot.getScoreboardName())) continue;
            if (!Teams.of(bot).equals(team)) {
                bot.stopRiding();
                StagingService.assignTeam(bot, team);
            }
            SquadActions.joinInvited(bot, mine.id);
        }
        return null;
    }

    /** Техника с командой рядом с точкой, ближние первыми. */
    static List<Entity> vehiclesNear(ServerPlayer around, double radius, String team) {
        List<Entity> found = around.serverLevel()
                .getEntities(
                        around,
                        around.getBoundingBox().inflate(radius),
                        e -> WarfareData.of(e).contains(WarfareKeys.VEHICLE_TEAM)
                                && (team.isEmpty()
                                        || WarfareData.of(e)
                                                .getString(WarfareKeys.VEHICLE_TEAM)
                                                .equalsIgnoreCase(team)));
        found = new ArrayList<>(found);
        found.sort(Comparator.comparingDouble(around::distanceToSqr));
        return found;
    }

    /** Машина, которую имеет в виду админ: в которой сидит, на которую смотрит, ближайшая своей команды. */
    private static Entity pointedVehicle(ServerPlayer admin) {
        if (admin.getVehicle() != null) return admin.getRootVehicle();
        Vec3 eye = admin.getEyePosition();
        Vec3 end = eye.add(admin.getLookAngle().scale(16));
        for (Entity e : vehiclesNear(admin, 16, "")) {
            if (e.getBoundingBox().inflate(0.5).clip(eye, end).isPresent()) return e;
        }
        List<Entity> own = vehiclesNear(admin, VEHICLE_RADIUS, Teams.of(admin));
        return own.isEmpty() ? null : own.get(0);
    }

    /**
     * Все свободные боты пробуют сесть так же, как человек (правый клик): враг, экипаж, разрешение лидера, закрепление и
     * замок отряда действуют на них. Отказ «нужно разрешение лидера» — бот сразу шлёт запрос, как нажал бы игрок.
     */
    private static String board(ServerPlayer admin, List<ServerPlayer> bots, Consumer<Component> out) {
        Entity vehicle = pointedVehicle(admin);
        if (vehicle == null) return ERR_NO_VEHICLE;
        Report report = new Report(admin);
        boolean any = false;
        int silent = 0;
        for (ServerPlayer bot : mySquadFirst(admin, bots)) {
            if (!movable(bot) || bot.isPassenger()) continue;
            any = true;
            Bots.takeReply(bot);
            boolean seated = board(bot, vehicle);
            Component reason = seated ? null : Bots.takeReply(bot);
            report.add(bot, seated, reason);
            if (!seated && reason != null && isKey(reason, "pwpwarfare.msg.vehicle.need_sl_permission")) {
                PacketVehicleDriveRequest.handleRequest(bot, vehicle.getId());
            }
            // молчаливые отказы подряд — мест больше нет
            silent = !seated && reason == null ? silent + 1 : 0;
            if (silent >= 3) break;
        }
        if (!any) return BotService.ERR_NONE;
        report.send(out, Component.translatable("pwpwarfare.bots.report.vehicle", vehicle.getDisplayName()));
        return null;
    }

    static boolean board(ServerPlayer bot, Entity vehicle) {
        InteractionResult result = bot.interactOn(vehicle, InteractionHand.MAIN_HAND);
        // не села по клику и никто не запретил (предмет в руке перехватил клик) — обычная посадка
        if (!bot.isPassenger() && result == InteractionResult.PASS) bot.startRiding(vehicle);
        if (!bot.isPassenger()) return false;
        bot.serverLevel().getChunkSource().move(bot);
        return true;
    }

    private static String trySquad(ServerPlayer admin, List<ServerPlayer> bots, Consumer<Component> out) {
        WarfareWorldData data = WarfareWorldData.get(admin.serverLevel());
        WarfareWorldData.Squad mine = SquadActions.getPlayerSquad(admin.getScoreboardName(), data);
        if (mine == null) return ERR_NO_SQUAD;
        Report report = new Report(admin);
        boolean any = false;
        for (ServerPlayer bot : bots) {
            if (!Teams.of(bot).equals(Teams.of(admin)) || mine.members.contains(bot.getScoreboardName())) continue;
            any = true;
            Bots.takeReply(bot);
            SquadActions.joinAsPlayer(bot, mine.id);
            boolean joined = mine.members.contains(bot.getScoreboardName());
            report.add(bot, joined, joined ? null : Bots.takeReply(bot));
            // отряд заперт или полон — остальным ответят так же
            if (!joined) break;
        }
        if (!any) return BotService.ERR_NONE;
        report.send(out, Component.translatable("pwpwarfare.bots.report.squad", mine.name));
        return null;
    }

    private static String switchTeams(List<ServerPlayer> bots, ServerPlayer admin, Consumer<Component> out) {
        Report report = new Report(admin);
        for (ServerPlayer bot : bots) {
            String team = Teams.of(bot);
            if (team.isEmpty()) continue;
            String result = StagingService.selectTeam(bot, team.equals("BLUE") ? "RED" : "BLUE");
            boolean ok = StagingService.RESULT_JOINED.equals(result);
            report.add(bot, ok, ok ? null : Component.translatable(result));
        }
        report.send(out, Component.translatable("pwpwarfare.bots.report.switch"));
        return null;
    }

    private static List<ServerPlayer> mySquadFirst(ServerPlayer admin, List<ServerPlayer> bots) {
        WarfareWorldData.Squad mine =
                SquadActions.getPlayerSquad(admin.getScoreboardName(), WarfareWorldData.get(admin.serverLevel()));
        List<ServerPlayer> ordered = new ArrayList<>(bots);
        ordered.sort(
                Comparator.comparing((ServerPlayer b) -> mine == null || !mine.members.contains(b.getScoreboardName()))
                        .thenComparing(b -> !Teams.of(b).equals(Teams.of(admin))));
        return ordered;
    }

    private static boolean isKey(Component message, String key) {
        if (message.getContents() instanceof TranslatableContents t
                && t.getKey().equals(key)) return true;
        return message.getSiblings().stream().anyMatch(s -> isKey(s, key));
    }

    /** Кому удалось и кому отказано (причины сгруппированы); ★ — бот из отряда админа. */
    private static final class Report {
        private static final int NAMES = 8;
        private final ServerPlayer admin;
        private final List<String> ok = new ArrayList<>();
        private final Map<String, Component> reasons = new LinkedHashMap<>();
        private final Map<String, List<String>> denied = new LinkedHashMap<>();

        Report(ServerPlayer admin) {
            this.admin = admin;
        }

        void add(ServerPlayer bot, boolean success, Component reason) {
            String name = bot.getScoreboardName();
            if (admin != null) {
                WarfareWorldData.Squad mine = SquadActions.getPlayerSquad(
                        admin.getScoreboardName(), WarfareWorldData.get(admin.serverLevel()));
                if (mine != null && mine.members.contains(name)) name = "★" + name;
            }
            if (success) {
                ok.add(name);
                return;
            }
            Component why = reason != null ? reason : Component.translatable("pwpwarfare.bots.report.no_reason");
            String key = why.getContents().toString();
            reasons.putIfAbsent(key, why);
            denied.computeIfAbsent(key, k -> new ArrayList<>()).add(name);
        }

        void send(Consumer<Component> out, Component title) {
            out.accept(title.copy().withStyle(net.minecraft.ChatFormatting.GOLD));
            if (!ok.isEmpty()) {
                out.accept(Component.translatable("pwpwarfare.bots.report.ok", ok.size(), names(ok))
                        .withStyle(net.minecraft.ChatFormatting.GREEN));
            }
            for (var e : denied.entrySet()) {
                out.accept(Component.translatable(
                                "pwpwarfare.bots.report.denied", e.getValue().size(), names(e.getValue()))
                        .withStyle(net.minecraft.ChatFormatting.RED)
                        .append(" ")
                        .append(reasons.get(e.getKey())));
            }
        }

        private static String names(List<String> all) {
            String shown = String.join(", ", all.subList(0, Math.min(NAMES, all.size())));
            return all.size() > NAMES ? shown + "…" : shown;
        }
    }

    /** Дистанция между линиями в «бою»: видно друг друга и далеко от ножей. */
    private static final double FIGHT_GAP = 24;

    /** Место боя — перед админом; из консоли — первая точка захвата (иначе где стоит первый бот). */
    private static String fight(ServerPlayer admin, List<ServerPlayer> bots) {
        ServerLevel level = admin != null ? admin.serverLevel() : bots.get(0).serverLevel();
        var points = WarfareWorldData.get(level).match.capturePoints;
        Vec3 center = admin != null
                ? admin.position()
                        .add(Vec3.directionFromRotation(0, admin.getYRot()).scale(FIGHT_GAP))
                : !points.isEmpty()
                        ? points.get(0).area.getCenter()
                        : bots.get(0).position();
        int blue = 0;
        int red = 0;
        for (ServerPlayer bot : bots) {
            String team = Teams.of(bot);
            if (team.isEmpty() || !movable(bot)) continue;
            boolean isBlue = team.equals("BLUE");
            int n = isBlue ? blue++ : red++;
            double x = center.x + (isBlue ? -FIGHT_GAP : FIGHT_GAP) / 2 + (isBlue ? -1 : 1) * (n / 8) * 3;
            double z = center.z + (n % 8 - 3.5) * 2;
            place(bot, level, x, center.y, z);
        }
        if (blue == 0 || red == 0) return ERR_NO_ENEMY;
        BotService.apply(BotService.settings()
                .withTasks(BotBehavior.STAY, BotBehavior.STAY)
                .withFire(BotFire.ENEMY));
        return null;
    }

    private static String destroy(ServerPlayer admin, List<ServerPlayer> bots, Consumer<Component> out) {
        Entity vehicle = admin != null ? pointedVehicle(admin) : null;
        if (admin == null) {
            for (ServerPlayer bot : bots) {
                List<Entity> near = vehiclesNear(bot, 256, "");
                if (near.isEmpty()) continue;
                vehicle = near.get(0);
                break;
            }
        }
        if (vehicle == null) return ERR_NO_VEHICLE;
        String vehicleTeam = WarfareData.of(vehicle).getString(WarfareKeys.VEHICLE_TEAM);
        ServerPlayer attacker = null;
        for (ServerPlayer bot : bots) {
            String team = Teams.of(bot);
            if (!team.isEmpty() && !team.equalsIgnoreCase(vehicleTeam) && movable(bot)) {
                attacker = bot;
                break;
            }
        }
        if (attacker == null) return ERR_NO_ENEMY;
        Component name = vehicle.getDisplayName();
        WarfareData.of(vehicle).putString(WarfareKeys.LAST_DAMAGER, attacker.getStringUUID());
        // настоящий урон взрывом от бота: остов, высадка и гибель экипажа — как от попадания человека
        vehicle.hurt(attacker.damageSources().explosion(attacker, attacker), 100_000F);
        out.accept(Component.translatable("pwpwarfare.bots.report.destroy", attacker.getScoreboardName(), name)
                .withStyle(net.minecraft.ChatFormatting.GOLD));
        return null;
    }

    private static String dismount(List<ServerPlayer> bots) {
        for (ServerPlayer bot : bots) bot.stopRiding();
        return null;
    }

    private static String swap(List<ServerPlayer> bots) {
        for (ServerPlayer bot : bots) {
            String team = Teams.of(bot);
            if (team.isEmpty()) continue;
            bot.stopRiding();
            StagingService.assignTeam(bot, team.equals("BLUE") ? "RED" : "BLUE");
        }
        return null;
    }

    private static String joinMatch(List<ServerPlayer> bots) {
        var match = MatchAllocator.getActiveMatch();
        if (match == null || match.phase != MatchAllocator.MatchPhase.PLAYING) return ERR_NO_MATCH;
        for (ServerPlayer bot : bots) MatchAllocator.joinActiveMatch(bot);
        return null;
    }

    private static String randomStats(List<ServerPlayer> bots) {
        MatchStatsTracker tracker = MatchStatsTracker.get();
        if (!tracker.isActive()) return ERR_NO_BATTLE;
        for (ServerPlayer bot : bots) {
            if (Teams.of(bot).isEmpty()) continue;
            var r = bot.getRandom();
            PlayerMatchStats s = tracker.getOrCreate(bot);
            s.kills = r.nextInt(20);
            s.deaths = r.nextInt(12);
            s.assists = r.nextInt(8);
            s.captures = r.nextInt(5);
            s.revives = r.nextInt(6);
            s.vehiclesDestroyed = r.nextInt(3);
            s.healingDone = r.nextInt(150);
            s.suppliesDelivered = r.nextInt(5) * 100;
        }
        return null;
    }
}
