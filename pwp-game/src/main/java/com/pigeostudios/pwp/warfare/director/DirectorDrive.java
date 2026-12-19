package com.pigeostudios.pwp.warfare.director;

import com.atsuishio.superbwarfare.entity.vehicle.MortarEntity;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleVecUtils;
import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.item.projectile.MortarShellItem;
import com.atsuishio.superbwarfare.tools.TrajectoryCalculator;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.VehicleLossEvents;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.vehicles.FcpEngine;
import com.pwp.api.bot.Bots;
import com.pwp.api.util.LogOnce;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Техника «Режиссёра»: экипаж из ботов, водитель на маршруте и наводчик. Водитель жмёт те же клавиши, что живой, —
 * {@code VehicleEntity.processInput} (биты {@link RouteDriver}); движение считает сам SBW. Наводчик смотрит вдоль
 * нужного ствола (баллистика SBW), башню за взглядом SBW доворачивает сам ({@code adjustTurretAngle}, своей скоростью),
 * и стреляет {@code vehicleShoot} — тем же вызовом, что пакет огня клиента. Миномёт мест не имеет: его наводит
 * ближайший бот-расчёт штатными полями SBW. Мотор FCP заводится, как удержанием клавиши.
 */
final class DirectorDrive {
    private static final Logger LOG = LoggerFactory.getLogger(DirectorDrive.class);

    static final String ROLE_DRIVER = "driver";
    static final String ROLE_GUNNER = "gunner";
    static final String ROLE_PASSENGERS = "passengers";
    static final String ROLE_FILL = "fill";
    static final String ROLE_OUT = "out";

    /** Выстрел наводчика не чаще (тиков); SBW сам держит свою скорострельность через {@code canShoot}. */
    private static final int SHOT_EVERY = 4;
    /** Где наводчик ищет врага. */
    private static final double ENEMY_RANGE = 160;
    /** «Огонь сейчас» ждёт наводки ствола не дольше (тиков), потом стреляет как есть. */
    private static final int FIRE_WAIT = 60;
    /** Ствол «навёлся», если отклонение не больше (градусов). */
    private static final double ALIGNED_DEG = 1.5;
    /** Расчёт миномёта — бот не дальше (блоков). */
    private static final double CREW_RANGE = 6;
    /** «Огонь сейчас»: машина → тик, после которого стрелять, даже если ствол не довернулся. */
    private static final Map<UUID, Long> FIRE_ONCE = new HashMap<>();

    /** Водители колонны: машина → её место на маршруте. */
    private static final Map<UUID, RouteDriver> DRIVERS = new HashMap<>();
    /** A/D машины SBW повёрнуты против курса Minecraft — подбирается на стенде переключателем. */
    static boolean invertSteer;

    private static int ticks;
    /** Выстрелов наводчиков с запуска сервера — для журнала вождения. */
    private static int shots;
    /** Отказы SBW в выстреле (canShoot ложь) — для журнала вождения. */
    private static int refused;
    /** Журнал вождения раз в 2 с — для стенда ({@code -Dpwp.director.debug=true}). */
    private static final boolean DEBUG = Boolean.getBoolean("pwp.director.debug");

    private DirectorDrive() {}

    static void reset() {
        DRIVERS.clear();
    }

    /** Машина, на которую смотрит режиссёр (или в которой сидит); null — нет. */
    static VehicleEntity pointed(ServerPlayer admin) {
        if (admin.getRootVehicle() instanceof VehicleEntity v && admin.getVehicle() != null) return v;
        Vec3 eye = admin.getEyePosition();
        Vec3 look = admin.getLookAngle();
        Vec3 end = eye.add(look.scale(96));
        VehicleEntity best = null;
        double bestCos = -1;
        for (Entity e : admin.serverLevel()
                .getEntities(admin, admin.getBoundingBox().inflate(96), e -> e instanceof VehicleEntity)) {
            if (e.getBoundingBox().inflate(0.5).clip(eye, end).isEmpty()) continue;
            // коробки машин SBW большие и в колонне задевают друг друга: берём ту, чей центр ближе к взгляду
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double cos = to.lengthSqr() < 1.0E-6 ? 1 : to.normalize().dot(look);
            if (cos > bestCos) {
                bestCos = cos;
                best = (VehicleEntity) e;
            }
        }
        return best;
    }

    /**
     * Посадить ботов в машину по роли. Съёмка: правила экипажа и закрепления не действуют (садит сервер напрямую).
     *
     * @return сколько посажено
     */
    static int seat(VehicleEntity v, List<ServerPlayer> bots, String role) {
        if (role.equals(ROLE_OUT)) {
            int n = 0;
            for (Entity p : List.copyOf(v.getPassengers())) {
                if (p instanceof ServerPlayer sp && Bots.isBot(sp)) {
                    sp.stopRiding();
                    n++;
                }
            }
            return n;
        }
        List<Integer> free = new ArrayList<>();
        for (int seat : seatsFor(v, role)) {
            if (occupant(v, seat) == null) free.add(seat);
        }
        int seated = 0;
        for (ServerPlayer bot : bots) {
            if (seated >= free.size()) break;
            int seat = free.get(seated);
            if (bot.getVehicle() != v) {
                bot.stopRiding();
                bot.teleportTo(v.getX(), v.getY(), v.getZ());
                if (!bot.startRiding(v, true)) continue;
            }
            if (v.getSeatIndex(bot) != seat) v.changeSeat(bot, seat);
            bot.serverLevel().getChunkSource().move(bot);
            seated++;
        }
        return seated;
    }

    /** Места машины под роль: водитель — 0, наводчик — место управления башней, десант — прочие. */
    static List<Integer> seatsFor(VehicleEntity v, String role) {
        int max = Math.max(1, v.getMaxPassengers());
        int gunner = v.hasTurret() ? v.getTurretControllerIndex() : -1;
        List<Integer> out = new ArrayList<>();
        switch (role) {
            case ROLE_DRIVER -> out.add(0);
            case ROLE_GUNNER -> {
                if (gunner >= 0 && gunner < max) out.add(gunner);
            }
            case ROLE_PASSENGERS -> {
                for (int i = 1; i < max; i++) if (i != gunner) out.add(i);
            }
            default -> {
                for (int i = 0; i < max; i++) out.add(i);
            }
        }
        return out;
    }

    /** Кто сидит на месте (null — свободно). */
    private static Entity occupant(VehicleEntity v, int seat) {
        for (Entity p : v.getPassengers()) {
            if (v.getSeatIndex(p) == seat) return p;
        }
        return null;
    }

    // ───────────────────────────── тик ─────────────────────────────

    /**
     * Раз в тик после ботов: колонна едет, пока идёт дубль; наводчики целятся и стреляют.
     *
     * @param rolling идёт дубль («Мотор!» нажат)
     */
    static void tick(ServerLevel level, DirectorScene scene, List<UUID> column, boolean rolling) {
        ticks++;
        SplinePath path = path(scene);
        double speed = RouteDriver.kmh(scene.speedKmh);
        double prevProgress = Double.NaN;
        for (int i = 0; i < column.size(); i++) {
            Entity e = level.getEntity(column.get(i));
            if (!(e instanceof VehicleEntity v) || VehicleLossEvents.isWreck(v)) {
                prevProgress = Double.NaN;
                continue;
            }
            Entity driver = driverOf(v);
            if (DEBUG && ticks % 40 == 0) {
                LOG.info(
                        "Режиссёр/вождение: {} {} водитель {} мотор {} энергия {} здоровье {} выстрелов {} отказов {} дубль {} маршрут {} скорость {}",
                        v.getType().getDescriptionId(),
                        v.blockPosition().toShortString(),
                        driver == null ? "-" : driver.getScoreboardName(),
                        FcpEngine.state(v),
                        v.getEnergy(),
                        String.format(java.util.Locale.ROOT, "%.0f/%.0f", v.getHealth(), v.getMaxHealth()),
                        shots,
                        refused,
                        rolling,
                        path != null,
                        String.format(
                                java.util.Locale.ROOT,
                                "%.2f",
                                v.getDeltaMovement().horizontalDistance() * 20));
            }
            if (!rolling || path == null || driver == null) {
                v.processInput((short) 0);
                continue;
            }
            int engine = FcpEngine.state(v);
            if (engine >= 0 && engine != FcpEngine.RUNNING) {
                FcpEngine.holdStart(v);
                v.processInput((short) 0);
                continue;
            }
            // на съёмке бак колонны полон: машина, поставленная командой, стоит с нулём энергии и не едет
            if (v.getMaxEnergy() > 0 && v.getEnergy() < v.getMaxEnergy() / 2) {
                v.getEntityData().set(VehicleEntity.ENERGY, v.getMaxEnergy());
            }
            RouteDriver d = DRIVERS.computeIfAbsent(v.getUUID(), k -> new RouteDriver(path, speed, invertSteer));
            Vec3 motion = v.getDeltaMovement();
            double rad = Math.toRadians(v.getYRot());
            double forward = (-Math.sin(rad) * motion.x + Math.cos(rad) * motion.z) * 20;
            double ahead = Double.isNaN(prevProgress) ? Double.NaN : prevProgress - d.progress();
            RouteDriver.Keys keys = d.step(v.getX(), v.getZ(), v.getYRot(), forward, ahead, scene.gap);
            try {
                v.processInput((short) keys.bits());
            } catch (RuntimeException ex) {
                LogOnce.warn(LOG, "director-drive", "Режиссёр: SBW не принял ввод водителя", ex);
            }
            prevProgress = d.progress();
        }
        for (Entity e : List.copyOf(DirectorService.vehicleEntities(level))) {
            if (e instanceof VehicleEntity v && !VehicleLossEvents.isWreck(v)) gunner(level, v, scene);
        }
        // «огонь сейчас» без наводчика или без цели — не висит вечно
        FIRE_ONCE.values().removeIf(deadline -> ticks > deadline + FIRE_WAIT);
    }

    /** Бот на месте водителя или null. */
    private static Entity driverOf(VehicleEntity v) {
        for (Entity p : v.getPassengers()) {
            if (v.getSeatIndex(p) == 0 && p instanceof ServerPlayer sp && Bots.isBot(sp)) return p;
        }
        return null;
    }

    private static void gunner(ServerLevel level, VehicleEntity v, DirectorScene scene) {
        if (DirectorScene.GUNNER_OFF.equals(scene.gunner)) return;
        boolean mortar = v instanceof MortarEntity;
        if (!mortar && !v.hasTurret()) return;
        ServerPlayer bot = mortar ? mortarCrew(level, v) : seatedGunner(v);
        if (bot == null) return;
        Vec3 target = null;
        boolean onPoint =
                DirectorScene.GUNNER_POINT.equals(scene.gunner) || DirectorScene.GUNNER_AIM.equals(scene.gunner);
        if (onPoint && scene.gunnerTarget != null) {
            target = new Vec3(scene.gunnerTarget[0], scene.gunnerTarget[1], scene.gunnerTarget[2]);
        } else if (DirectorScene.GUNNER_ENEMY.equals(scene.gunner)) {
            Entity enemy = enemyOf(level, v, bot);
            if (enemy != null) target = enemy.getBoundingBox().getCenter();
        }
        if (target == null) return;
        try {
            Vec3 dir = mortar ? aimMortar((MortarEntity) v, bot, target) : aimSeated(v, bot, target);
            // «point» и «enemy» бьют сами, пока идёт дубль; «aim» молчит — только «огонь сейчас»
            boolean auto = !DirectorScene.GUNNER_AIM.equals(scene.gunner)
                    && DirectorService.rolling()
                    && ticks % SHOT_EVERY == 0;
            Long deadline = FIRE_ONCE.get(v.getUUID());
            // «огонь сейчас»: ждёт, пока ствол дойдёт до наводки (башня крутится со скоростью SBW), но не дольше
            boolean once = deadline != null && (aligned(v, mortar, dir) || ticks >= deadline);
            if (!auto && !once) return;
            boolean fired = mortar ? shootMortar((MortarEntity) v, bot, target) : shootSeated(v, bot, target);
            if (once && fired) FIRE_ONCE.remove(v.getUUID());
        } catch (RuntimeException ex) {
            LogOnce.warn(LOG, "director-gunner", "Режиссёр: SBW не принял наводку или выстрел", ex);
        }
    }

    /** Бот на месте управления башней или null. */
    private static ServerPlayer seatedGunner(VehicleEntity v) {
        int seat = v.getTurretControllerIndex();
        for (Entity p : v.getPassengers()) {
            if (v.getSeatIndex(p) == seat && p instanceof ServerPlayer sp && Bots.isBot(sp)) return sp;
        }
        return null;
    }

    /** Расчёт миномёта: ближайший пеший живой бот рядом (у миномёта SBW мест нет — стреляет стоящий рядом). */
    static ServerPlayer mortarCrew(ServerLevel level, VehicleEntity v) {
        ServerPlayer best = null;
        double bestDist = CREW_RANGE * CREW_RANGE;
        for (ServerPlayer p : level.players()) {
            if (!Bots.isBot(p) || !p.isAlive() || p.isPassenger()) continue;
            double d = p.distanceToSqr(v);
            if (d < bestDist) {
                best = p;
                bestDist = d;
            }
        }
        return best;
    }

    /**
     * Танк и прочие с башней: бот на месте наводчика смотрит вдоль нужного направления ствола (с поправкой на
     * падение снаряда), а башню к взгляду SBW доворачивает сам каждый тик ({@code adjustTurretAngle}) со своей
     * скоростью поворота — видно, как башня идёт. Возвращает нужное направление ствола.
     */
    private static Vec3 aimSeated(VehicleEntity v, ServerPlayer bot, Vec3 target) {
        Vec3 dir = launch(
                v, v.getShootPos(bot, 1F), target, v.getProjectileVelocity(bot), v.getProjectileGravity(bot), false);
        face(bot, dir);
        // боекомплект на съёмке бесконечный: SBW так считает, если у кого-то из экипажа есть творческий ящик патронов
        // (машина, поставленная командой, приезжает пустой — canShoot ложь); ящик живёт в инвентаре бота-актёра
        Item box = ModItems.CREATIVE_AMMO_BOX.get();
        if (!bot.getInventory().hasAnyOf(Set.of(box))) bot.getInventory().add(new ItemStack(box));
        return dir;
    }

    /**
     * Миномёт: курс и угол — штатные поля SBW ({@code look} и {@code TARGET_PITCH}, как при наводке по бумаге
     * огневых данных), миномёт доворачивается сам; навесная траектория, если по углам возможна. Бот стоит у
     * миномёта лицом к цели.
     */
    private static Vec3 aimMortar(MortarEntity m, ServerPlayer bot, Vec3 target) {
        Vec3 dir = launch(
                m, m.getEyePosition(), target, m.getProjectileVelocity("Main"), m.getProjectileGravity("Main"), true);
        m.look(target);
        m.getEntityData().set(MortarEntity.TARGET_PITCH, (float) -VehicleVecUtils.getXRotFromVector(dir));
        Vec3 to = target.subtract(bot.getEyePosition());
        float yaw = CameraPath.lookYaw(0, 0, to.x, to.z);
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setXRot(10);
        return dir;
    }

    private static boolean shootSeated(VehicleEntity v, ServerPlayer bot, Vec3 target) {
        if (!v.canShoot(bot)) {
            refused++;
            return false;
        }
        v.vehicleShoot(bot, (UUID) null, target);
        shots++;
        return true;
    }

    /** Мина в ствол и выстрел штатным путём SBW (звук досылки, через секунду — вылет); занят — false. */
    private static boolean shootMortar(MortarEntity m, ServerPlayer bot, Vec3 target) {
        Integer fireTime = m.getEntityData().get(MortarEntity.FIRE_TIME);
        if (fireTime != null && fireTime != 0) return false;
        if (!(m.getItems().get(0).getItem() instanceof MortarShellItem)) {
            m.setItem(0, new ItemStack(ModItems.MORTAR_SHELL.get()));
        }
        m.vehicleShoot(bot, "Main", target);
        bot.swing(InteractionHand.MAIN_HAND, true);
        shots++;
        return true;
    }

    /**
     * Направление ствола на цель с падением снаряда — тем же расчётом, что у SBW ({@code TrajectoryCalculator}):
     * настильная или навесная (что в пределах углов орудия); без баллистики — прямо на цель.
     */
    private static Vec3 launch(VehicleEntity v, Vec3 from, Vec3 target, double velocity, double gravity, boolean high) {
        Vec3 straight = target.subtract(from);
        if (velocity <= 0 || gravity <= 0) return straight;
        // isDepressed = true — настильная
        Vec3 first = TrajectoryCalculator.calculateLaunchVector(from, target, velocity, gravity, !high);
        Vec3 second = TrajectoryCalculator.calculateLaunchVector(from, target, velocity, gravity, high);
        if (first != null && pitchOk(v, first)) return first;
        if (second != null && pitchOk(v, second)) return second;
        if (first != null) return first;
        return second != null ? second : straight;
    }

    private static boolean pitchOk(VehicleEntity v, Vec3 dir) {
        double elevation = VehicleVecUtils.getXRotFromVector(dir);
        return elevation >= v.getTurretMinPitch() && elevation <= v.getTurretMaxPitch();
    }

    /** Ствол уже смотрит туда, куда надо (в пределах {@link #ALIGNED_DEG}). */
    private static boolean aligned(VehicleEntity v, boolean mortar, Vec3 dir) {
        Vec3 barrel = mortar ? v.getLookAngle() : v.getBarrelVector(1F);
        double len = barrel.length() * dir.length();
        if (len < 1.0E-6) return false;
        double cos = Math.max(-1, Math.min(1, barrel.dot(dir) / len));
        return Math.toDegrees(Math.acos(cos)) <= ALIGNED_DEG;
    }

    private static void face(ServerPlayer bot, Vec3 dir) {
        float yaw = CameraPath.lookYaw(0, 0, dir.x, dir.z);
        float pitch = CameraPath.lookPitch(dir.x, dir.y, dir.z);
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setXRot(pitch);
    }

    /** «Огонь сейчас»: каждый наводчик сцены даст один выстрел, как только ствол дойдёт до наводки. */
    static void fireOnce(ServerLevel level) {
        for (Entity e : DirectorService.vehicleEntities(level)) FIRE_ONCE.put(e.getUUID(), (long) ticks + FIRE_WAIT);
    }

    /** Ближайший враг наводчика: игрок или машина другой команды в прямой видимости. */
    private static Entity enemyOf(ServerLevel level, VehicleEntity v, ServerPlayer bot) {
        String team = Teams.of(bot);
        Entity best = null;
        double bestDist = ENEMY_RANGE * ENEMY_RANGE;
        for (Entity e : level.getEntities(v, v.getBoundingBox().inflate(ENEMY_RANGE), e -> true)) {
            String other;
            if (e instanceof ServerPlayer p) {
                if (!p.isAlive() || p.isSpectator() || p.isCreative() || p.getRootVehicle() == v) continue;
                other = Teams.of(p);
            } else if (e instanceof VehicleEntity ve) {
                if (VehicleLossEvents.isWreck(ve)) continue;
                other = WarfareData.of(ve).getString(WarfareKeys.VEHICLE_TEAM);
            } else {
                continue;
            }
            if (other.isEmpty() || other.equalsIgnoreCase(team)) continue;
            double d = e.distanceToSqr(v);
            if (d < bestDist && bot.hasLineOfSight(e)) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    private static int pathVersion = -1;
    private static SplinePath cachedPath;

    /** Сплайн маршрута — один раз на версию маршрута сцены (новый маршрут — водители заново). */
    private static SplinePath path(DirectorScene scene) {
        if (scene.route.size() < 2) return null;
        int version = DirectorService.routeVersion();
        if (cachedPath == null || pathVersion != version) {
            cachedPath = new SplinePath(scene.route);
            pathVersion = version;
            DRIVERS.clear();
        }
        return cachedPath;
    }
}
