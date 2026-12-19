package com.pigeostudios.pwp.warfare.director;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.atsuishio.superbwarfare.init.ModItems;
import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.LogOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

/**
 * Полёт дрона «Режиссёра» по ключевым точкам: боты дроном не управляют, поэтому сервер сам ведёт сущность дрона SBW
 * (FPV и Mavic из pwp-fpv — те же {@link DroneEntity}) по сплайну {@link CameraPath} с разгоном и торможением. Каждый
 * тик — позиция, скорость (её видят клиент и проверка удара SBW) и курс по направлению полёта; винты у FPV крутятся
 * сами. В конце маршрута — подрыв тем же путём SBW, что при гибели дрона ({@code destroy}: камикадзе-заряд взрывается,
 * если дрону назначен оператор). Удар о технику по пути SBW считает сам ({@code hitEntityCrash}).
 */
final class DirectorDrone {
    private static final Logger LOG = LoggerFactory.getLogger(DirectorDrone.class);

    private static final int MAX_KEYS = 32;
    /** Секунд разгона и торможения. */
    private static final double RAMP = 1.5;
    /** Где искать дрон под прицелом режиссёра (блоков). */
    private static final double PICK_RANGE = 128;
    /** Дрон без выбора — ближайший к режиссёру не дальше (блоков). */
    private static final double NEAR_RANGE = 64;
    /** Наклон носа дрона по траектории — не круче (градусов). */
    private static final float MAX_PITCH = 35;

    private static final List<CameraPath.Key> KEYS = new ArrayList<>();
    private static UUID drone;
    private static CameraPath path;
    private static long start;
    private static Vec3 prev;

    private DirectorDrone() {}

    static void reset() {
        KEYS.clear();
        drone = null;
        path = null;
        prev = null;
    }

    /** Точка маршрута — где глаза режиссёра. */
    static String key(ServerPlayer admin) {
        if (KEYS.size() >= MAX_KEYS) return DirectorService.ERR_NO_ROUTE;
        Vec3 eye = admin.getEyePosition();
        KEYS.add(new CameraPath.Key(eye.x, eye.y, eye.z, admin.getYRot(), admin.getXRot()));
        return null;
    }

    static String undo() {
        if (!KEYS.isEmpty()) KEYS.remove(KEYS.size() - 1);
        return null;
    }

    static String clear() {
        KEYS.clear();
        return null;
    }

    /** Дрон под прицелом режиссёра. */
    static String pick(ServerPlayer admin) {
        Vec3 eye = admin.getEyePosition();
        Vec3 look = admin.getLookAngle();
        Vec3 end = eye.add(look.scale(PICK_RANGE));
        DroneEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity e : admin.serverLevel()
                .getEntities(admin, admin.getBoundingBox().inflate(PICK_RANGE), e -> e instanceof DroneEntity)) {
            var hit = e.getBoundingBox().inflate(0.6).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = (DroneEntity) e;
            }
        }
        if (best == null) return DirectorService.ERR_NO_VEHICLE;
        drone = best.getUUID();
        return null;
    }

    /** Лететь от текущего места дрона по точкам на {@code kmh}; дрон не выбран — ближайший к режиссёру. */
    static String fly(ServerPlayer admin, int kmh) {
        if (KEYS.isEmpty()) return DirectorService.ERR_NO_ROUTE;
        ServerLevel level = admin.serverLevel();
        DroneEntity d = drone == null ? null : level.getEntity(drone) instanceof DroneEntity x ? x : null;
        if (d == null) d = nearest(admin);
        if (d == null) return DirectorService.ERR_NO_VEHICLE;
        drone = d.getUUID();
        List<CameraPath.Key> keys = new ArrayList<>();
        keys.add(new CameraPath.Key(d.getX(), d.getY(), d.getZ(), d.getYRot(), d.getXRot()));
        keys.addAll(KEYS);
        path = new CameraPath(keys, Math.max(1, kmh / 3.6), RAMP);
        start = GameClock.serverTicks(admin.server);
        prev = d.position();
        // оператор: SBW взрывает камикадзе-заряд, только если найден игрок-оператор дрона
        ServerPlayer operator = operator(admin);
        d.getEntityData().set(DroneEntity.CONTROLLER, operator.getStringUUID());
        // заряд, если пусто: тот же подвес, что игрок вешает предметом (FPV принимает выстрел РПГ)
        if (d instanceof AddonDroneEntity addon && d.getCurrentItem().isEmpty()) {
            addon.quickLoadAttachment(new ItemStack(ModItems.RPG_ROCKET_STANDARD.get()));
        }
        return null;
    }

    static String stop(ServerPlayer admin) {
        Entity e = drone == null ? null : admin.serverLevel().getEntity(drone);
        if (e instanceof DroneEntity d) d.getEntityData().set(DroneEntity.CONTROLLER, "none");
        path = null;
        prev = null;
        return null;
    }

    /** Раз в тик сервера (после сущностей): дрон — в точку сплайна. */
    static void tick(MinecraftServer server) {
        if (path == null || drone == null) return;
        Entity e = server.overworld().getEntity(drone);
        if (!(e instanceof DroneEntity d) || d.isRemoved()) {
            // врезался по пути — SBW уже подорвал
            path = null;
            prev = null;
            return;
        }
        double t = (GameClock.serverTicks(server) - start) / 20.0;
        if (t > path.duration()) {
            path = null;
            prev = null;
            detonate(d);
            return;
        }
        CameraPath.Pose pose = path.at(t);
        Vec3 pos = new Vec3(pose.x(), pose.y(), pose.z());
        Vec3 vel = prev == null ? Vec3.ZERO : pos.subtract(prev);
        prev = pos;
        d.setPos(pos);
        d.setDeltaMovement(vel);
        float heading = ShellCam.heading(vel.x, vel.z);
        if (!Float.isNaN(heading)) {
            d.setYRot(heading);
            d.setYHeadRot(heading);
        }
        float pitch = CameraPath.lookPitch(vel.x, vel.y, vel.z);
        if (vel.lengthSqr() > 1.0E-6) d.setXRot(Math.max(-MAX_PITCH, Math.min(MAX_PITCH, pitch)));
        d.fallDistance = 0;
    }

    /** Подрыв как при гибели дрона в SBW: заряд камикадзе взрывается, дрон исчезает. */
    private static void detonate(DroneEntity d) {
        try {
            d.destroy();
        } catch (RuntimeException ex) {
            LogOnce.warn(LOG, "director-drone", "Режиссёр: SBW не подорвал дрон", ex);
        }
        if (!d.isRemoved()) d.discard();
    }

    private static DroneEntity nearest(ServerPlayer admin) {
        DroneEntity best = null;
        double bestDist = NEAR_RANGE * NEAR_RANGE;
        for (Entity e : admin.serverLevel()
                .getEntities(admin, admin.getBoundingBox().inflate(NEAR_RANGE), e -> e instanceof DroneEntity)) {
            double dist = e.distanceToSqr(admin);
            if (dist < bestDist) {
                bestDist = dist;
                best = (DroneEntity) e;
            }
        }
        return best;
    }

    /** Ближайший к режиссёру бот (оператор «за кадром»); ботов нет — сам режиссёр. */
    private static ServerPlayer operator(ServerPlayer admin) {
        ServerPlayer best = admin;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer p : admin.serverLevel().players()) {
            if (!Bots.isBot(p) || !p.isAlive()) continue;
            double dist = p.distanceToSqr(admin);
            if (dist < bestDist) {
                bestDist = dist;
                best = p;
            }
        }
        return best;
    }
}
