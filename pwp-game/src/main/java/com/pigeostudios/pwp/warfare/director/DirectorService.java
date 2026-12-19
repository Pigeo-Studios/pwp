package com.pigeostudios.pwp.warfare.director;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.bots.BotDirection;
import com.pigeostudios.pwp.warfare.bots.BotFire;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.DownedHandler;
import com.pigeostudios.pwp.warfare.events.KitUtil;
import com.pigeostudios.pwp.warfare.events.VehicleLossEvents;
import com.pigeostudios.pwp.warfare.match.CommanderRules;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.server.CommanderAbilities;
import com.pigeostudios.pwp.warfare.server.VehicleActionService;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Режиссёр» (ADMIN+, только матч-сервер): снаряжение ботам, экипажи и колонна, дубль «Запомнить → Мотор! → Сброс»,
 * сцены в файлах, время и погода на съёмку. Всё в памяти сервера, кроме сцен и наборов (папка
 * {@code ~/pwp-director} или {@code -Dpwp.director.dir}: папка матча удаляется после боя). Права и аудит — у пакетов
 * ({@link DirectorPackets}); здесь — сами действия, ответ — null или ключ ошибки.
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class DirectorService {
    private static final Logger LOG = LoggerFactory.getLogger(DirectorService.class);

    private static final String E = "pwpwarfare.director.error.";
    static final String ERR_NO_BOTS = E + "no_bots";
    static final String ERR_NO_KIT = E + "no_kit";
    static final String ERR_NO_VEHICLE = E + "no_vehicle";
    static final String ERR_NO_SEATS = E + "no_seats";
    static final String ERR_DRIVER_AIMS = E + "driver_aims";
    static final String ERR_NO_ROUTE = E + "no_route";
    static final String ERR_NO_COLUMN = E + "no_column";
    static final String ERR_NOT_TAKEN = E + "not_taken";
    static final String ERR_NAME = E + "name";
    static final String ERR_NOT_FOUND = E + "not_found";
    static final String ERR_IO = E + "io";
    static final String ERR_NO_TARGET = E + "no_target";

    /** «Как у меня» вместо id кита. */
    static final String KIT_ME = "$me";
    /** Не режим, а действие наводчиков: один выстрел сейчас. */
    static final String GUNNER_FIRE = "fire";

    static final List<String> TIMES = List.of("dawn", "day", "sunset", "night");
    static final List<String> WEATHERS = List.of("clear", "rain", "thunder");
    private static final int MAX_ROUTE = 32;
    /** Куда смотрит режиссёр, выбирая точку: дальше — «не видно». */
    private static final double LOOK_RANGE = 256;

    private static DirectorScene scene = new DirectorScene();
    private static int routeVersion;
    private static boolean rolling;
    private static long rollStart;
    private static long strikeAt = -1;
    private static UUID strikeBy;
    /** Огонь пехоты до «Мотор!» — вернуть после дубля. */
    private static BotFire fireBefore;

    private static boolean immortal;
    private static boolean armor;
    private static Env saved;

    /** Время и погода до съёмки. */
    private record Env(long dayTime, boolean daylight, boolean weatherCycle, boolean raining, boolean thundering) {}

    private DirectorService() {}

    /** Сцена снята: погибший бот ждёт «Сброса», а не уходит на базу. */
    public static boolean holdsDead() {
        return scene.taken();
    }

    public static boolean rolling() {
        return rolling;
    }

    static int routeVersion() {
        return routeVersion;
    }

    static DirectorScene scene() {
        return scene;
    }

    /** Машина сцены неуязвима на время съёмки (миксин урона SBW). */
    public static boolean protects(Entity vehicle) {
        if (!armor) return false;
        String id = vehicle.getStringUUID();
        for (DirectorScene.Vehicle v : scene.vehicles) {
            if (v.uuid().equals(id)) return true;
        }
        return false;
    }

    // ───────────────────────────── кого выбрали ─────────────────────────────

    static List<ServerPlayer> bots(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.isBot(p)) out.add(p);
        }
        out.sort((a, b) -> a.getScoreboardName().compareToIgnoreCase(b.getScoreboardName()));
        return out;
    }

    static List<ServerPlayer> select(ServerPlayer admin, DirectorSelect sel) {
        List<ServerPlayer> all = bots(admin.server);
        if (sel.kind() == DirectorSelect.Kind.LOOK) {
            ServerPlayer looked = lookedBot(admin, all);
            return looked == null ? List.of() : List.of(looked);
        }
        WarfareWorldData data = WarfareWorldData.get(admin.serverLevel());
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer bot : all) {
            WarfareWorldData.Squad squad = KitAccess.squadOf(bot.getScoreboardName(), data);
            if (sel.matches(bot.getScoreboardName(), Teams.of(bot), squad == null ? 0 : squad.id)) out.add(bot);
        }
        return out;
    }

    private static ServerPlayer lookedBot(ServerPlayer admin, List<ServerPlayer> bots) {
        Vec3 eye = admin.getEyePosition();
        Vec3 end = eye.add(admin.getLookAngle().scale(LOOK_RANGE));
        ServerPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer bot : bots) {
            if (bot.level() != admin.level()) continue;
            var hit = bot.getBoundingBox().inflate(0.4).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = bot;
            }
        }
        return best;
    }

    /** Точка, на которую смотрит режиссёр (блок под прицелом), или его ноги. */
    static Vec3 lookPoint(ServerPlayer admin) {
        Vec3 eye = admin.getEyePosition();
        Vec3 end = eye.add(admin.getLookAngle().scale(LOOK_RANGE));
        var hit = admin.level()
                .clip(new net.minecraft.world.level.ClipContext(
                        eye,
                        end,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,
                        admin));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? null : hit.getLocation();
    }

    // ───────────────────────────── снаряжение ─────────────────────────────

    /** Кит {@code kitId} (или «как у меня») выбранным ботам; лимиты ролей не действуют — это съёмка. */
    static String kit(ServerPlayer admin, DirectorSelect sel, String kitId) {
        List<ServerPlayer> bots = select(admin, sel);
        if (bots.isEmpty()) return ERR_NO_BOTS;
        WarfareWorldData data = WarfareWorldData.get(admin.serverLevel());
        CompoundTag mine = KIT_ME.equals(kitId) ? inventoryOf(admin) : null;
        int given = 0;
        for (ServerPlayer bot : bots) {
            if (mine != null) {
                loadInventory(bot, mine);
            } else {
                WarfareWorldData.KitInfo kit = kitFor(data, Teams.of(bot), kitId);
                if (kit == null) continue;
                WarfareData.of(bot).putString(WarfareKeys.CURRENT_KIT, kitId);
                WarfareData.of(bot).remove(WarfareKeys.PENDING_KIT);
                ResupplyHandler.applyKitToPlayer(bot, kit);
            }
            BotDirection.direct(bot);
            given++;
        }
        if (given == 0) return ERR_NO_KIT;
        PacketHandler.sendToAllClients(admin.serverLevel(), data);
        return null;
    }

    /** Кит своей команды, иначе такой же у другой (съёмка: можно одеть синих в красное). */
    private static WarfareWorldData.KitInfo kitFor(WarfareWorldData data, String team, String kitId) {
        Map<String, WarfareWorldData.KitInfo> own = "RED".equals(team) ? data.redKits : data.blueKits;
        Map<String, WarfareWorldData.KitInfo> other = "RED".equals(team) ? data.blueKits : data.redKits;
        WarfareWorldData.KitInfo kit = own.get(kitId);
        return kit != null ? kit : other.get(kitId);
    }

    /** Инвентарь и Curios игрока — в тег. */
    static CompoundTag inventoryOf(ServerPlayer p) {
        CompoundTag tag = new CompoundTag();
        tag.put("inv", p.getInventory().save(new ListTag()));
        ListTag curios = new ListTag();
        for (ItemStack s : ResupplyHandler.curioStacks(p)) curios.add(s.save(new CompoundTag()));
        tag.put("curios", curios);
        return tag;
    }

    static void loadInventory(ServerPlayer bot, CompoundTag tag) {
        bot.getInventory().clearContent();
        bot.getInventory().load(tag.getList("inv", Tag.TAG_COMPOUND));
        ResupplyHandler.clearCurios(bot);
        for (Tag t : tag.getList("curios", Tag.TAG_COMPOUND)) {
            ItemStack s = ItemStack.of((CompoundTag) t);
            if (!s.isEmpty()) ResupplyHandler.equipCurio(bot, s);
        }
        bot.inventoryMenu.broadcastChanges();
    }

    // ───────────────────────────── наборы снаряжения ─────────────────────────────

    static String saveLoadout(ServerPlayer admin, String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("items", inventoryOf(admin).toString());
        return write(dir("loadouts").resolve(DirectorSelect.fileName(name)), o) ? null : ERR_IO;
    }

    static String giveLoadout(ServerPlayer admin, DirectorSelect sel, String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        JsonObject o = read(dir("loadouts").resolve(DirectorSelect.fileName(name)));
        if (o == null || !o.has("items")) return ERR_NOT_FOUND;
        CompoundTag tag;
        try {
            tag = TagParser.parseTag(o.get("items").getAsString());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
            LOG.warn("Режиссёр: набор {} не читается", name, e);
            return ERR_IO;
        }
        List<ServerPlayer> bots = select(admin, sel);
        if (bots.isEmpty()) return ERR_NO_BOTS;
        for (ServerPlayer bot : bots) {
            loadInventory(bot, tag);
            BotDirection.direct(bot);
        }
        return null;
    }

    static String deleteLoadout(String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        return delete(dir("loadouts").resolve(DirectorSelect.fileName(name)));
    }

    // ───────────────────────────── техника ─────────────────────────────

    static String crew(ServerPlayer admin, DirectorSelect sel, String role) {
        VehicleEntity v = DirectorDrive.pointed(admin);
        if (v == null) return ERR_NO_VEHICLE;
        if (v instanceof com.atsuishio.superbwarfare.entity.vehicle.MortarEntity mortar)
            return mortarCrew(admin, sel, role, mortar);
        // в машинах SBW «на одного» башню ведёт водитель (место 0): отдельного наводчика нет
        if (role.equals(DirectorDrive.ROLE_GUNNER) && v.hasTurret() && v.getTurretControllerIndex() == 0) {
            return ERR_DRIVER_AIMS;
        }
        List<ServerPlayer> bots = role.equals(DirectorDrive.ROLE_OUT) ? List.of() : select(admin, sel);
        if (!role.equals(DirectorDrive.ROLE_OUT)) {
            if (bots.isEmpty()) return ERR_NO_BOTS;
            // уже сидящие в этой машине — в конец: сначала сажаем новых
            bots = new ArrayList<>(bots);
            bots.removeIf(
                    b -> b.getVehicle() == v && DirectorDrive.seatsFor(v, role).contains(v.getSeatIndex(b)));
            if (bots.isEmpty()) return null;
        }
        // до посадки: правила посадки (кит экипажа, до старта, закрепление) актёров пропускают по BotDirection
        for (ServerPlayer bot : bots) BotDirection.direct(bot);
        int n = DirectorDrive.seat(v, bots, role);
        track(v);
        if (n > 0 || role.equals(DirectorDrive.ROLE_OUT)) return null;
        LOG.info(
                "Режиссёр: роль {} в {} — мест нет (места роли {}, экипаж {})",
                role,
                v.getType().getDescriptionId(),
                DirectorDrive.seatsFor(v, role),
                v.getPassengers().stream()
                        .map(p -> p.getScoreboardName() + "@" + v.getSeatIndex(p))
                        .toList());
        return ERR_NO_SEATS;
    }

    /**
     * Расчёт миномёта: мест у миномёта SBW нет — первый выбранный бот встаёт за ним (наводчик/все места), машина
     * идёт в сцену; наводит и стреляет ближайший бот ({@code DirectorDrive.mortarCrew}). «Высадить» — бот на месте.
     */
    private static String mortarCrew(
            ServerPlayer admin,
            DirectorSelect sel,
            String role,
            com.atsuishio.superbwarfare.entity.vehicle.MortarEntity mortar) {
        track(mortar);
        if (role.equals(DirectorDrive.ROLE_OUT)) return null;
        if (!role.equals(DirectorDrive.ROLE_GUNNER) && !role.equals(DirectorDrive.ROLE_FILL)) return ERR_NO_SEATS;
        List<ServerPlayer> bots = select(admin, sel);
        if (bots.isEmpty()) return ERR_NO_BOTS;
        ServerPlayer bot = bots.get(0);
        BotDirection.direct(bot);
        bot.stopRiding();
        // за плитой, против хода ствола: в кадре видно, кто опускает мину
        double rad = Math.toRadians(mortar.getYRot());
        double x = mortar.getX() + Math.sin(rad) * 1.4;
        double z = mortar.getZ() - Math.cos(rad) * 1.4;
        bot.teleportTo(admin.serverLevel(), x, mortar.getY(), z, mortar.getYRot(), 10);
        bot.setYHeadRot(mortar.getYRot());
        bot.serverLevel().getChunkSource().move(bot);
        return null;
    }

    /** Машина в списке сцены (номер); нет — добавить. */
    static int track(VehicleEntity v) {
        String id = v.getStringUUID();
        for (int i = 0; i < scene.vehicles.size(); i++) {
            if (scene.vehicles.get(i).uuid().equals(id)) return i;
        }
        scene.vehicles.add(snapshot(v));
        return scene.vehicles.size() - 1;
    }

    private static DirectorScene.Vehicle snapshot(Entity v) {
        CompoundTag nbt = v.saveWithoutId(new CompoundTag());
        var key = ForgeRegistries.ENTITY_TYPES.getKey(v.getType());
        return new DirectorScene.Vehicle(
                v.getStringUUID(),
                key == null ? "" : key.toString(),
                nbt.toString(),
                v.getX(),
                v.getY(),
                v.getZ(),
                v.getYRot());
    }

    static List<Entity> vehicleEntities(ServerLevel level) {
        List<Entity> out = new ArrayList<>();
        for (DirectorScene.Vehicle v : scene.vehicles) {
            Entity e = entity(level, v.uuid());
            if (e != null) out.add(e);
        }
        return out;
    }

    private static Entity entity(ServerLevel level, String uuid) {
        try {
            return uuid.isEmpty() ? null : level.getEntity(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            LOG.warn("Режиссёр: битый uuid машины {}", uuid, e);
            return null;
        }
    }

    /** Точка маршрута там, где стоит (летит) режиссёр; {@code undo} — убрать последнюю, {@code clear} — все. */
    static String route(ServerPlayer admin, String action) {
        switch (action) {
            case "add" -> {
                if (scene.route.size() >= MAX_ROUTE) return ERR_NO_ROUTE;
                scene.route.add(new double[] {admin.getX(), admin.getY(), admin.getZ()});
            }
            case "undo" -> {
                if (!scene.route.isEmpty()) scene.route.remove(scene.route.size() - 1);
            }
            default -> scene.route.clear();
        }
        routeVersion++;
        return null;
    }

    static void routeSettings(int speedKmh, int gap) {
        scene.speedKmh = speedKmh;
        scene.gap = gap;
        routeVersion++;
    }

    /**
     * Колонна: машины с ботом за рулём рядом с началом маршрута, ближние к старту — впереди; {@code line} — ещё и
     * выстроить их в линию «за спиной» первой точки, носом по маршруту.
     */
    static String column(ServerPlayer admin, boolean line) {
        if (scene.route.size() < 2) return ERR_NO_ROUTE;
        ServerLevel level = admin.serverLevel();
        double[] start = scene.route.get(0);
        Vec3 from = new Vec3(start[0], start[1], start[2]);
        List<VehicleEntity> found = new ArrayList<>();
        for (Entity e : level.getEntities(
                (Entity) null, new net.minecraft.world.phys.AABB(BlockPos.containing(from)).inflate(160), e -> true)) {
            if (e instanceof VehicleEntity v && !VehicleLossEvents.isWreck(v) && hasBotDriver(v)) found.add(v);
        }
        if (found.isEmpty()) return ERR_NO_COLUMN;
        found.sort((a, b) -> Double.compare(a.distanceToSqr(from), b.distanceToSqr(from)));
        scene.column.clear();
        for (VehicleEntity v : found) scene.column.add(track(v));
        if (line) {
            SplinePath path = new SplinePath(scene.route);
            double[] t = path.tangent(0);
            float yaw = (float) Math.toDegrees(Math.atan2(-t[0], t[2]));
            for (int i = 0; i < found.size(); i++) {
                double[] p = path.at(-2 - i * (double) scene.gap);
                BlockPos top = level.getHeightmapPos(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(p[0], p[1], p[2]));
                VehicleEntity v = found.get(i);
                v.setDeltaMovement(Vec3.ZERO);
                v.teleportTo(p[0], top.getY() + 0.5, p[2]);
                v.setYRot(yaw);
            }
        }
        routeVersion++;
        return null;
    }

    private static boolean hasBotDriver(VehicleEntity v) {
        for (Entity p : v.getPassengers()) {
            if (v.getSeatIndex(p) == 0 && p instanceof ServerPlayer sp && Bots.isBot(sp)) return true;
        }
        return false;
    }

    /**
     * Наводчики: {@code point} — по точке под прицелом и огонь на «Мотор!», {@code aim} — навести и молчать,
     * {@code enemy} — по врагу, {@code off}; {@code fire} — один выстрел сейчас каждым наводчиком сцены (как только
     * ствол дойдёт до наводки). Без наводки до {@code fire} — сначала навести на точку под прицелом.
     */
    static String gunner(ServerPlayer admin, String mode) {
        if (GUNNER_FIRE.equals(mode)) {
            boolean hasTarget = DirectorScene.GUNNER_ENEMY.equals(scene.gunner)
                    || (!DirectorScene.GUNNER_OFF.equals(scene.gunner) && scene.gunnerTarget != null);
            if (!hasTarget) {
                Vec3 p = lookPoint(admin);
                if (p == null) return ERR_NO_TARGET;
                scene.gunnerTarget = new double[] {p.x, p.y, p.z};
                scene.gunner = DirectorScene.GUNNER_AIM;
            }
            DirectorDrive.fireOnce(admin.serverLevel());
            return null;
        }
        if (DirectorScene.GUNNER_POINT.equals(mode) || DirectorScene.GUNNER_AIM.equals(mode)) {
            Vec3 p = lookPoint(admin);
            if (p == null) return ERR_NO_TARGET;
            scene.gunnerTarget = new double[] {p.x, p.y, p.z};
        }
        scene.gunner = mode;
        return null;
    }

    /** Пехота на «Мотор!»: {@code here} — к точке под прицелом, {@code stay} — стоять; огонь — id {@link BotFire}. */
    static String infantry(ServerPlayer admin, String goal, String fire) {
        if ("here".equals(goal)) {
            Vec3 p = lookPoint(admin);
            if (p == null) return ERR_NO_TARGET;
            scene.infantryGoal = new double[] {p.x, p.y, p.z};
        } else if ("stay".equals(goal)) {
            scene.infantryGoal = null;
        }
        scene.infantryFire = fire;
        return null;
    }

    /** Артналёт по точке под прицелом через {@code delay} с после «Мотор!»; {@code off} — без него. */
    static String strike(ServerPlayer admin, boolean on, int delay) {
        if (!on) {
            scene.strike = null;
            return null;
        }
        Vec3 p = lookPoint(admin);
        if (p == null) return ERR_NO_TARGET;
        scene.strike = new double[] {p.x, p.y, p.z};
        scene.strikeDelay = delay;
        return null;
    }

    // ───────────────────────────── дубль ─────────────────────────────

    /** Запомнить расстановку: все боты и машины сцены (и те, где сидят боты). */
    static String remember(ServerPlayer admin) {
        List<ServerPlayer> bots = bots(admin.server);
        if (bots.isEmpty()) return ERR_NO_BOTS;
        for (ServerPlayer bot : bots) {
            if (bot.getRootVehicle() instanceof VehicleEntity v && bot.getVehicle() != null) track(v);
        }
        ServerLevel level = admin.serverLevel();
        List<DirectorScene.Vehicle> vehicles = new ArrayList<>();
        for (DirectorScene.Vehicle v : scene.vehicles) {
            Entity e = entity(level, v.uuid());
            vehicles.add(e != null && !VehicleLossEvents.isWreck(e) ? snapshot(e) : v);
        }
        scene.vehicles.clear();
        scene.vehicles.addAll(vehicles);
        scene.actors.clear();
        for (ServerPlayer bot : bots) {
            int vehicle = -1;
            int seat = -1;
            if (bot.getVehicle() != null && bot.getRootVehicle() instanceof VehicleEntity v) {
                vehicle = track(v);
                seat = v.getSeatIndex(bot);
            }
            scene.actors.add(new DirectorScene.Actor(
                    bot.getScoreboardName(),
                    Teams.of(bot),
                    WarfareData.of(bot).getString(WarfareKeys.CURRENT_KIT),
                    bot.getX(),
                    bot.getY(),
                    bot.getZ(),
                    bot.getYRot(),
                    bot.getXRot(),
                    vehicle,
                    seat,
                    inventoryOf(bot).toString()));
            BotDirection.direct(bot);
        }
        return null;
    }

    /** «Мотор!»: колонна едет, пехота идёт и стреляет, артналёт по таймеру. */
    static String action(ServerPlayer admin) {
        if (rolling) cut();
        rolling = true;
        rollStart = GameClock.serverTicks(admin.server);
        DirectorDrive.reset();
        strikeAt = scene.strike == null ? -1 : rollStart + scene.strikeDelay * 20L;
        strikeBy = admin.getUUID();
        BotFire fire = BotFire.byId(scene.infantryFire);
        if (fire != null) fireBefore = BotDirection.setFire(fire);
        int i = 0;
        for (ServerPlayer bot : bots(admin.server)) {
            if (bot.getVehicle() != null) continue;
            Vec3 goal = null;
            if (scene.infantryGoal != null) {
                // у каждого своё место у точки: золотой угол, как на точке захвата
                double angle = i * 2.4;
                double radius = 2 + (i % 5);
                goal = new Vec3(
                        scene.infantryGoal[0] + Math.cos(angle) * radius,
                        scene.infantryGoal[1],
                        scene.infantryGoal[2] + Math.sin(angle) * radius);
            }
            BotDirection.goal(bot, goal);
            i++;
        }
        return null;
    }

    /** «Стоп»: колонна встаёт, пехота стоит, огонь как был. */
    static String cut() {
        rolling = false;
        strikeAt = -1;
        if (fireBefore != null) {
            BotDirection.setFire(fireBefore);
            fireBefore = null;
        }
        BotDirection.clearGoals();
        DirectorDrive.reset();
        return null;
    }

    /** «Сброс»: машины и боты — на запомненные места, живые, полные, в своих машинах. */
    static String reset(ServerPlayer admin) {
        if (!scene.taken()) return ERR_NOT_TAKEN;
        cut();
        MinecraftServer server = admin.server;
        ServerLevel level = admin.serverLevel();
        List<Entity> live = new ArrayList<>();
        for (int i = 0; i < scene.vehicles.size(); i++) {
            DirectorScene.Vehicle v = scene.vehicles.get(i);
            Entity e = entity(level, v.uuid());
            if (e != null && VehicleLossEvents.isWreck(e)) {
                VehicleActionService.removeQuietly(e);
                e = null;
            }
            if (e == null) {
                e = respawnVehicle(level, v);
                if (e != null) {
                    scene.vehicles.set(
                            i,
                            new DirectorScene.Vehicle(
                                    e.getStringUUID(), v.type(), v.nbt(), v.x(), v.y(), v.z(), v.yaw()));
                }
            } else {
                e.ejectPassengers();
                e.setDeltaMovement(Vec3.ZERO);
                e.teleportTo(v.x(), v.y(), v.z());
                e.setYRot(v.yaw());
                if (e instanceof VehicleEntity ve) {
                    ve.setHealth(ve.getMaxHealth());
                    // тяга SBW живёт в своём поле: без сброса машина после телепорта докатывается на 3–4 блока
                    ve.getEntityData().set(VehicleEntity.POWER, 0F);
                }
                e.clearFire();
            }
            live.add(e);
        }
        for (DirectorScene.Actor a : scene.actors) {
            ServerPlayer bot = server.getPlayerList().getPlayerByName(a.name());
            if (bot == null || !Bots.isBot(bot)) continue;
            bot = revive(bot);
            bot.stopRiding();
            bot.teleportTo(level, a.x(), a.y(), a.z(), a.yaw(), a.pitch());
            bot.setYHeadRot(a.yaw());
            if (!a.inv().isEmpty()) {
                try {
                    loadInventory(bot, TagParser.parseTag(a.inv()));
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    LOG.warn("Режиссёр: инвентарь {} не читается", a.name(), e);
                }
            }
            bot.setHealth(bot.getMaxHealth());
            bot.getFoodData().setFoodLevel(20);
            level.getChunkSource().move(bot);
            BotDirection.direct(bot);
            if (a.vehicle() >= 0 && a.vehicle() < live.size() && live.get(a.vehicle()) instanceof VehicleEntity v) {
                if (bot.startRiding(v, true) && a.seat() >= 0 && v.getSeatIndex(bot) != a.seat()) {
                    v.changeSeat(bot, a.seat());
                }
            }
        }
        PacketHandler.sendToAllClients(level, WarfareWorldData.get(level));
        return null;
    }

    /** Мёртвого — возродить, раненого — поднять. Возвращает актуального игрока (возрождение пересоздаёт его). */
    private static ServerPlayer revive(ServerPlayer bot) {
        if (bot.isDeadOrDying() || bot.isRemoved()) {
            ServerPlayer fresh = bot.server.getPlayerList().respawn(bot, false);
            fresh.connection.player = fresh;
            bot = fresh;
        }
        if (WarfareData.of(bot).getBoolean(WarfareKeys.IS_DOWNED)) DownedHandler.revivePlayer(bot);
        if (bot.isSpectator()) bot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return bot;
    }

    private static Entity respawnVehicle(ServerLevel level, DirectorScene.Vehicle v) {
        try {
            CompoundTag tag = TagParser.parseTag(v.nbt());
            tag.remove("UUID");
            tag.remove("Passengers");
            tag.putString("id", v.type());
            Entity e = EntityType.loadEntityRecursive(tag, level, x -> {
                x.moveTo(v.x(), v.y(), v.z(), v.yaw(), 0);
                return x;
            });
            if (e == null) return null;
            if (e instanceof VehicleEntity ve) ve.setHealth(ve.getMaxHealth());
            return level.addFreshEntity(e) ? e : null;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException ex) {
            LOG.warn("Режиссёр: машину {} не поставить заново", v.type(), ex);
            return null;
        }
    }

    // ───────────────────────────── сцены ─────────────────────────────

    static String saveScene(ServerPlayer admin, String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        scene.name = name;
        return write(sceneDir(admin).resolve(DirectorSelect.fileName(name)), scene.toJson()) ? null : ERR_IO;
    }

    static String loadScene(ServerPlayer admin, String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        JsonObject o = read(sceneDir(admin).resolve(DirectorSelect.fileName(name)));
        if (o == null) return ERR_NOT_FOUND;
        cut();
        scene = DirectorScene.fromJson(o);
        routeVersion++;
        return scene.taken() ? reset(admin) : null;
    }

    static String deleteScene(ServerPlayer admin, String rawName) {
        String name = DirectorSelect.cleanName(rawName);
        if (name == null) return ERR_NAME;
        return delete(sceneDir(admin).resolve(DirectorSelect.fileName(name)));
    }

    /** Новая пустая сцена (боты остаются где стоят). */
    static String newScene() {
        cut();
        scene = new DirectorScene();
        routeVersion++;
        return null;
    }

    /**
     * Шаблон сцены перед режиссёром. {@code assault} — синие линией в 40 блоках, красные на точке под прицелом, пехота
     * идёт к ней с огнём по врагу. {@code column} — колонна из машин с ботами за рулём, маршрут — прямо по взгляду.
     */
    static String template(ServerPlayer admin, String kind) {
        Vec3 target = lookPoint(admin);
        if (target == null) return ERR_NO_TARGET;
        List<ServerPlayer> bots = bots(admin.server);
        if (bots.isEmpty()) return ERR_NO_BOTS;
        ServerLevel level = admin.serverLevel();
        if (kind.equals("column")) {
            Vec3 me = admin.position();
            scene.route.clear();
            for (int i = 0; i <= 3; i++) {
                Vec3 p = me.lerp(target, i / 3.0);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(p));
                scene.route.add(new double[] {p.x, top.getY(), p.z});
            }
            routeVersion++;
            return column(admin, true);
        }
        Vec3 dir = new Vec3(target.x - admin.getX(), 0, target.z - admin.getZ()).normalize();
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        int blue = 0;
        int red = 0;
        for (ServerPlayer bot : bots) {
            boolean isRed = "RED".equals(Teams.of(bot));
            int n = isRed ? red++ : blue++;
            Vec3 base = isRed ? target.add(dir.scale(6)) : target.subtract(dir.scale(40));
            Vec3 p = base.add(side.scale((n % 8 - 3.5) * 2.5)).subtract(dir.scale((n / 8) * 3.0));
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(p));
            bot.stopRiding();
            float yaw = CameraPath.lookYaw(p.x, p.z, isRed ? p.x - dir.x : target.x, isRed ? p.z - dir.z : target.z);
            bot.teleportTo(level, p.x, top.getY(), p.z, yaw, 0);
            bot.setYHeadRot(yaw);
            level.getChunkSource().move(bot);
            BotDirection.direct(bot);
        }
        scene.infantryGoal = new double[] {target.x, target.y, target.z};
        scene.infantryFire = BotFire.ENEMY.id();
        return remember(admin);
    }

    // ───────────────────────────── съёмка: время, погода, бессмертие ─────────────────────────────

    static String env(ServerPlayer admin, String time, String weather, boolean immortalBots, boolean armorVehicles) {
        ServerLevel level = admin.serverLevel();
        if (saved == null) {
            GameRules rules = level.getGameRules();
            saved = new Env(
                    level.getDayTime(),
                    rules.getBoolean(GameRules.RULE_DAYLIGHT),
                    rules.getBoolean(GameRules.RULE_WEATHER_CYCLE),
                    level.isRaining(),
                    level.isThundering());
        }
        if (!time.isEmpty()) {
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, admin.server);
            long day = level.getDayTime() / 24000 * 24000;
            level.setDayTime(day
                    + switch (time) {
                        case "dawn" -> 23200;
                        case "sunset" -> 12600;
                        case "night" -> 18000;
                        default -> 6000;
                    });
            scene.time = time;
        }
        if (!weather.isEmpty()) {
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, admin.server);
            switch (weather) {
                case "rain" -> level.setWeatherParameters(0, 24000 * 10, true, false);
                case "thunder" -> level.setWeatherParameters(0, 24000 * 10, true, true);
                default -> level.setWeatherParameters(24000 * 10, 0, false, false);
            }
            scene.weather = weather;
        }
        immortal = immortalBots;
        armor = armorVehicles;
        for (ServerPlayer bot : bots(admin.server)) bot.setInvulnerable(immortal);
        return null;
    }

    /** «Конец съёмки»: время, погода и правила — как были; боты снова сами по себе. */
    static String end(ServerPlayer admin) {
        cut();
        ServerLevel level = admin.serverLevel();
        if (saved != null) {
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(saved.daylight(), admin.server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(saved.weatherCycle(), admin.server);
            level.setDayTime(saved.dayTime());
            level.setWeatherParameters(
                    saved.raining() ? 0 : 6000, saved.raining() ? 6000 : 0, saved.raining(), saved.thundering());
            saved = null;
        }
        immortal = false;
        armor = false;
        for (ServerPlayer bot : bots(admin.server)) bot.setInvulnerable(false);
        BotDirection.releaseAll();
        return null;
    }

    // ───────────────────────────── тик ─────────────────────────────

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        // дрон на маршруте летит и без машин сцены
        DirectorDrone.tick(server);
        if (scene.vehicles.isEmpty() && !rolling && !immortal) return;
        ServerLevel level = server.overworld();
        long now = GameClock.serverTicks(server);
        List<UUID> column = new ArrayList<>();
        for (int i : scene.column) {
            if (i < scene.vehicles.size()) {
                try {
                    column.add(UUID.fromString(scene.vehicles.get(i).uuid()));
                } catch (IllegalArgumentException e) {
                    LOG.warn("Режиссёр: битый uuid в колонне", e);
                }
            }
        }
        DirectorDrive.tick(level, scene, column, rolling);
        if (rolling && strikeAt >= 0 && now >= strikeAt) {
            strikeAt = -1;
            ServerPlayer by = strikeBy == null ? null : server.getPlayerList().getPlayer(strikeBy);
            if (by != null && scene.strike != null) {
                String team = "RED".equals(Teams.of(by)) ? "RED" : "BLUE";
                String err = CommanderAbilities.adminFire(
                        by,
                        CommanderRules.Ability.ARTILLERY,
                        team,
                        (int) Math.floor(scene.strike[0]),
                        (int) Math.floor(scene.strike[2]),
                        by.getYRot());
                if (err != null) com.pwp.api.util.PlayerFeedback.deny(by, err);
            }
        }
        // бессмертие переживает возрождение (новый игрок — новый флаг)
        if (immortal && now % 20 == 0) {
            for (ServerPlayer bot : bots(server)) bot.setInvulnerable(true);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        scene = new DirectorScene();
        rolling = false;
        strikeAt = -1;
        immortal = false;
        armor = false;
        saved = null;
        fireBefore = null;
        DirectorDrive.reset();
        DirectorDrone.reset();
    }

    // ───────────────────────────── экран ─────────────────────────────

    /** Состояние для экрана «Режиссёр» (только ADMIN: проверяет тип данных). */
    static JsonObject info(ServerPlayer admin) {
        ServerLevel level = admin.serverLevel();
        WarfareWorldData data = WarfareWorldData.get(level);
        JsonObject o = new JsonObject();
        JsonArray bots = new JsonArray();
        for (ServerPlayer bot : bots(admin.server)) {
            JsonObject b = new JsonObject();
            b.addProperty("n", bot.getScoreboardName());
            b.addProperty("t", Teams.of(bot));
            WarfareWorldData.Squad squad = KitAccess.squadOf(bot.getScoreboardName(), data);
            b.addProperty("sq", squad == null ? 0 : squad.id);
            b.addProperty("kit", KitUtil.getEffectiveKit(bot));
            if (bot.getVehicle() != null && bot.getRootVehicle() instanceof VehicleEntity v) {
                b.addProperty("veh", v.getType().getDescriptionId());
                b.addProperty("seat", v.getSeatIndex(bot));
            }
            b.addProperty("dead", bot.isDeadOrDying() || WarfareData.of(bot).getBoolean(WarfareKeys.IS_DOWNED));
            b.addProperty("d", Math.round(Math.sqrt(bot.distanceToSqr(admin))));
            bots.add(b);
        }
        o.add("bots", bots);
        JsonObject kits = new JsonObject();
        kits.add("BLUE", kitIds(data.blueKits));
        kits.add("RED", kitIds(data.redKits));
        o.add("kits", kits);
        o.add("loadouts", names(dir("loadouts")));
        o.add("scenes", names(sceneDir(admin)));
        o.addProperty("scene", scene.name);
        o.addProperty("taken", scene.taken());
        o.addProperty("actors", scene.actors.size());
        o.addProperty("vehicles", scene.vehicles.size());
        o.addProperty("rolling", rolling);
        o.addProperty("rollSec", rolling ? (GameClock.serverTicks(admin.server) - rollStart) / 20 : 0);
        o.addProperty("route", scene.route.size());
        o.addProperty("column", scene.column.size());
        o.addProperty("speed", scene.speedKmh);
        o.addProperty("gap", scene.gap);
        o.addProperty("gunner", scene.gunner);
        o.addProperty("goal", scene.infantryGoal != null);
        o.addProperty("fire", scene.infantryFire);
        o.addProperty("strike", scene.strike != null);
        o.addProperty("strikeDelay", scene.strikeDelay);
        o.addProperty("time", scene.time);
        o.addProperty("weather", scene.weather);
        o.addProperty("immortal", immortal);
        o.addProperty("armor", armor);
        o.addProperty("shooting", saved != null);
        o.addProperty("invertSteer", DirectorDrive.invertSteer);
        VehicleEntity pointed = DirectorDrive.pointed(admin);
        if (pointed != null) {
            o.addProperty("pointed", pointed.getType().getDescriptionId());
            o.addProperty("seats", pointed.getMaxPassengers());
            o.addProperty("taken_seats", pointed.getPassengers().size());
        }
        return o;
    }

    private static JsonArray kitIds(Map<String, WarfareWorldData.KitInfo> kits) {
        JsonArray a = new JsonArray();
        List<String> ids = new ArrayList<>(kits.keySet());
        ids.removeIf(KitAccess.UNASSIGNED::equals);
        ids.sort(String.CASE_INSENSITIVE_ORDER);
        ids.forEach(a::add);
        return a;
    }

    // ───────────────────────────── файлы ─────────────────────────────

    private static Path base() {
        String custom = System.getProperty("pwp.director.dir");
        return custom != null && !custom.isBlank()
                ? Paths.get(custom)
                : Paths.get(System.getProperty("user.home"), "pwp-director");
    }

    private static Path dir(String sub) {
        return base().resolve(sub);
    }

    private static Path sceneDir(ServerPlayer admin) {
        String map = WarfareWorldData.get(admin.serverLevel()).match.currentMapImage;
        String safe = map == null || map.isBlank() ? "map" : map.replaceAll("[^A-Za-z0-9_-]", "_");
        return dir("scenes").resolve(safe);
    }

    private static boolean write(Path file, JsonObject o) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, o.toString(), StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            LOG.warn("Режиссёр: не записать {}", file, e);
            return false;
        }
    }

    private static JsonObject read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            LOG.warn("Режиссёр: не прочитать {}", file, e);
            return null;
        }
    }

    private static String delete(Path file) {
        try {
            return Files.deleteIfExists(file) ? null : ERR_NOT_FOUND;
        } catch (IOException e) {
            LOG.warn("Режиссёр: не удалить {}", file, e);
            return ERR_IO;
        }
    }

    /** Имена сохранённого (из файлов, поле name). */
    private static JsonArray names(Path dir) {
        JsonArray a = new JsonArray();
        if (!Files.isDirectory(dir)) return a;
        Set<String> seen = new HashSet<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(f -> f.toString().endsWith(".json")).sorted().forEach(f -> {
                JsonObject o = read(f);
                String n = o != null && o.has("name") ? o.get("name").getAsString() : null;
                if (n != null && seen.add(n)) a.add(n);
            });
        } catch (IOException e) {
            LOG.warn("Режиссёр: не прочитать папку {}", dir, e);
        }
        return a;
    }
}
