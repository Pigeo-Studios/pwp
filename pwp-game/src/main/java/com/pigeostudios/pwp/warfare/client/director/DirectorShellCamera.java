package com.pigeostudios.pwp.warfare.client.director;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.pigeostudios.pwp.warfare.director.CameraPath;
import com.pigeostudios.pwp.warfare.director.ShellCam;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Камера «Режиссёра» за летящим — режимы {@code shell}, {@code watch}, {@code pov} ({@link DirectorCamera.Mode}).
 *
 * <ul>
 *   <li><b>shell</b> — камера «взведена» на цель (орудие, танк, бот с трубой): пока выстрела нет, медленно облетает
 *       цель; как только у цели появился снаряд, ракета или дрон ({@link #flyer}), идёт за ним сзади-сверху по ходу
 *       полёта и смотрит вперёд по траектории; снаряд исчез (попал) — стоп-кадр и плавный отъезд назад-вверх, потом
 *       стоп. Цель сама летит (дрон) — сразу за ней.
 *   <li><b>watch</b> — «снаряд мимо камеры»: камера стоит, где её поставили (или медленно едет), только поворачивается
 *       вслед снаряду; после попадания смотрит на место попадания.
 *   <li><b>pov</b> — глазами дрона (цель — дрон): взгляд по скорости, крен в поворотах.
 * </ul>
 *
 * Снаряд летит по 10–20 блоков за тик, а сервер не пускает игрока быстрее 10 блоков за тик («moved too quickly»).
 * Поэтому в этих режимах кадр снимает своя клиентская сущность-камера ({@link Marker}, в мир не добавляется,
 * {@code setCameraEntity}); игрок-наблюдатель тянется за ней не быстрее {@link #PLAYER_STEP} блоков за тик — чанки
 * сервер шлёт вокруг него. Сглаживание — по направлению полёта ({@link ShellCam}), углы — каждый кадр по partialTick.
 * Наклон и крен дрона, за которым идёт камера, считаются на этом клиенте по его полёту (SBW считает их у себя от
 * клавиш пилота, а у дрона «Режиссёра» пилота нет) — это только картинка у режиссёра.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class DirectorShellCamera {
    /** За снарядом: сзади, выше, сбоку (плюс — вправо по ходу), взгляд на столько блоков вперёд. */
    public static double behind = 6;

    public static double up = 1.5;
    public static double side = 0;
    public static double lead = 25;
    /** Снаряд «наш», если появился не дальше стольких блоков от коробки цели. */
    public static double radius = 8;
    /** Какой по счёту снаряд брать (залп — веер ракет: 1 — первую). */
    public static int pick = 1;
    /** После попадания: секунд кадра, отъезд назад и вверх (блоков). */
    public static double hold = 2.5;

    public static double back = 6;
    public static double rise = 3;
    /** Полураспад сглаживания направления, тиков (больше — плавнее и ленивее). */
    public static double smooth = 3;
    /** Тиков перелёта от позы «у орудия» к позе «за снарядом» (0 — склейка). */
    public static double blend = 3;
    /** watch: камера едет вслед снаряду, блоков в секунду. */
    public static double drift = 0;
    /** pov: градусов крена на градус поворота в секунду. */
    public static double roll = 0.25;
    /** Брать и пули (по умолчанию пули TaCZ и пулемётов SBW пропускаются). */
    public static boolean bullets;

    /** Облёт цели до выстрела, градусов в секунду. */
    private static final double ARMED_ORBIT = 4;
    /** Игрок тянется за камерой не быстрее (блоков за тик) — сервер не отвергнет движение. */
    private static final double PLAYER_STEP = 8;
    /** Крен и наклон дрона — не больше (градусов). */
    private static final double MAX_TILT = 30;
    /** pov: после гибели дрона кадр держится не дольше (секунд). */
    private static final double POV_HOLD = 0.4;

    private enum Phase {
        ARMED,
        CHASE,
        AFTER
    }

    private static DirectorCamera.Mode mode;
    private static Phase phase;
    private static Marker cam;
    private static int targetId = -1;
    private static Vec3 targetPoint;
    private static int lockedId = -1;
    private static int seen;
    private static int ticks;
    private static int lockTick;
    private static Vec3 lockFrom;
    private static Vec3 watchFrom;
    private static double[] dir;
    private static double[] right = {1, 0, 0};
    private static Vec3 look;
    private static Vec3 lookO;
    private static Vec3 lastFlyer;
    private static Vec3 afterCam;
    private static Vec3 afterLook;
    private static int afterTicks;
    private static float orbitStart;
    private static float rollNow;
    private static float rollO;
    private static float lastHeading = Float.NaN;
    private static double lastSpeed;
    private static float noseNow;
    private static float droneRollNow;

    private DirectorShellCamera() {}

    public static boolean handles(DirectorCamera.Mode m) {
        return m == DirectorCamera.Mode.SHELL || m == DirectorCamera.Mode.WATCH || m == DirectorCamera.Mode.POV;
    }

    /** Настройка из сценария: {@code camera shell<имя> <значение>}; false — нет такой. */
    public static boolean set(String name, String value) {
        double v;
        try {
            v = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            v = Double.NaN;
        }
        switch (name.toLowerCase(Locale.ROOT)) {
            case "bullets" -> bullets = value.equalsIgnoreCase("on") || value.equalsIgnoreCase("true") || v == 1;
            case "pick" -> pick = Double.isNaN(v) ? pick : Math.max(1, (int) v);
            default -> {
                if (Double.isNaN(v)) return false;
                switch (name.toLowerCase(Locale.ROOT)) {
                    case "behind" -> behind = v;
                    case "up" -> up = v;
                    case "side" -> side = v;
                    case "lead" -> lead = v;
                    case "radius" -> radius = Math.max(1, v);
                    case "hold" -> hold = Math.max(0, v);
                    case "back" -> back = v;
                    case "rise" -> rise = v;
                    case "smooth" -> smooth = Math.max(0, v);
                    case "blend" -> blend = Math.max(0, v);
                    case "drift" -> drift = v;
                    case "roll" -> roll = v;
                    default -> {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Старт. Цель — сущность (id клиента) или точка; {@code pov} — только сущность.
     *
     * @return первая поза (сервер ставит туда наблюдателя) или null — снимать нечего
     */
    static CameraPath.Pose start(DirectorCamera.Mode m, int entityId, Vec3 point) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        Entity target = entityId < 0 ? null : mc.level.getEntity(entityId);
        if (m == DirectorCamera.Mode.POV && target == null) return null;
        if (target == null && point == null) return null;
        mode = m;
        targetId = target == null ? -1 : target.getId();
        targetPoint = target == null ? point : null;
        lockedId = -1;
        seen = 0;
        ticks = 0;
        dir = null;
        right = new double[] {1, 0, 0};
        lastFlyer = null;
        afterTicks = 0;
        lastHeading = Float.NaN;
        lastSpeed = 0;
        rollNow = rollO = 0;
        noseNow = droneRollNow = 0;
        Vec3 eye = p.getEyePosition();
        watchFrom = eye;
        Vec3 c = center(target, 1F);
        orbitStart = CameraPath.lookYaw(c.x, c.z, eye.x, eye.z);
        phase = Phase.ARMED;
        // цель сама летит (дрон, ракета под прицелом) — сразу за ней
        if (target != null && flyer(target)) lock(target, eye);
        if (m == DirectorCamera.Mode.POV && phase != Phase.CHASE) return null;
        cam = new Marker(EntityType.MARKER, mc.level);
        Vec3[] pose = frame(target);
        if (pose == null) return null;
        cam.setPos(pose[0]);
        cam.setOldPosAndRot();
        look = lookO = pose[1];
        mc.setCameraEntity(cam);
        return ShellCam.look(pose[0].x, pose[0].y, pose[0].z, pose[1].x, pose[1].y, pose[1].z);
    }

    static void stop() {
        Minecraft mc = Minecraft.getInstance();
        if (cam != null && mc.getCameraEntity() == cam && mc.player != null) mc.setCameraEntity(mc.player);
        cam = null;
        mode = null;
        phase = null;
        lockedId = -1;
    }

    /** Раз в тик клиента; false — снято, камеру остановить. */
    static boolean tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (cam == null || p == null || mc.level == null || cam.level() != mc.level) return false;
        ticks++;
        Entity target = targetId < 0 ? null : mc.level.getEntity(targetId);
        if (phase == Phase.ARMED && targetId >= 0 && target == null) return false;
        Vec3[] pose = frame(target);
        if (pose == null) return false;
        cam.setOldPosAndRot();
        cam.setPos(pose[0]);
        lookO = look;
        look = pose[1];
        // наблюдатель тянется за камерой: сервер шлёт чанки вокруг него
        Vec3 at = p.position().add(0, p.getEyeHeight(), 0);
        Vec3 to = pose[0].subtract(at);
        double len = to.length();
        if (len > 0.5) {
            Vec3 step = len > PLAYER_STEP ? to.scale(PLAYER_STEP / len) : to;
            p.setDeltaMovement(Vec3.ZERO);
            p.setPos(p.getX() + step.x, p.getY() + step.y, p.getZ() + step.z);
        }
        return true;
    }

    /** Углы кадра по partialTick: из сглаженной позиции камеры на сглаженную точку взгляда. */
    static void angles(ViewportEvent.ComputeCameraAngles event) {
        if (cam == null || look == null) return;
        float partial = (float) event.getPartialTick();
        Vec3 c = cam.getPosition(partial);
        Vec3 l = lookO.lerp(look, partial);
        CameraPath.Pose pose = ShellCam.look(c.x, c.y, c.z, l.x, l.y, l.z);
        event.setYaw(pose.yaw());
        event.setPitch(pose.pitch());
        event.setRoll(mode == DirectorCamera.Mode.POV ? rollO + (rollNow - rollO) * partial : 0);
    }

    /** Снаряд, ракета или дрон, появившиеся у цели, — «наш» по счёту {@link #pick}. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (cam == null || phase != Phase.ARMED || !event.getLevel().isClientSide()) return;
        Entity e = event.getEntity();
        if (e == cam || e.getId() == targetId || !flyer(e)) return;
        Minecraft mc = Minecraft.getInstance();
        Entity target = targetId < 0 || mc.level == null ? null : mc.level.getEntity(targetId);
        AABB area = target != null
                ? target.getBoundingBox().inflate(radius)
                : new AABB(targetPoint, targetPoint).inflate(radius);
        if (!area.contains(e.position())) return;
        if (++seen < pick) return;
        lock(e, cam.position());
    }

    private static void lock(Entity e, Vec3 from) {
        lockedId = e.getId();
        lockTick = ticks;
        lockFrom = from;
        double[] d = ShellCam.unit(e.getDeltaMovement().x, e.getDeltaMovement().y, e.getDeltaMovement().z);
        dir = d != null
                ? d
                : ShellCam.unit(Math.sin(Math.toRadians(-e.getYRot())), 0, Math.cos(Math.toRadians(e.getYRot())));
        right = ShellCam.right(dir, right);
        lastFlyer = e.position();
        phase = Phase.CHASE;
    }

    /** Летит ли: снаряд и ракета (пули — по флагу), дрон SBW и дроны/«Шахед» pwp-fpv. */
    static boolean flyer(Entity e) {
        if (e instanceof LivingEntity || e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof Marker) {
            return false;
        }
        if (e instanceof DroneEntity) return true;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        String ns = id == null ? "" : id.getNamespace();
        String path = id == null ? "" : id.getPath();
        if (ns.equals("uncomplicatedfpv")) return path.contains("drone") || path.contains("shahed");
        if (!(e instanceof Projectile)) return false;
        if (bullets) return true;
        return !ns.equals("tacz") && !(ns.equals("superbwarfare") && path.equals("projectile"));
    }

    private static Vec3 center(Entity target, float partial) {
        return target != null ? target.getPosition(partial).add(0, target.getBbHeight() * 0.6, 0) : targetPoint;
    }

    /** Поза на этот тик: {камера, точка взгляда}; null — снимать нечего. */
    private static Vec3[] frame(Entity target) {
        Minecraft mc = Minecraft.getInstance();
        if (phase == Phase.CHASE) {
            Entity f = mc.level == null ? null : mc.level.getEntity(lockedId);
            if (f == null || f.isRemoved()) {
                afterCam = cam == null ? lockFrom : cam.position();
                afterLook = lastFlyer;
                afterTicks = 0;
                phase = Phase.AFTER;
            } else {
                return chase(f);
            }
        }
        if (phase == Phase.AFTER) {
            afterTicks++;
            double t = afterTicks / 20.0;
            double limit = mode == DirectorCamera.Mode.POV ? Math.min(hold, POV_HOLD) : hold;
            if (t > limit) return null;
            if (mode == DirectorCamera.Mode.SHELL) {
                double[] c = ShellCam.pullback(
                        afterCam.x, afterCam.y, afterCam.z, afterLook.x, afterLook.z, t, limit, back, rise);
                return new Vec3[] {new Vec3(c[0], c[1], c[2]), afterLook};
            }
            return new Vec3[] {afterCam, afterLook};
        }
        // ждём выстрела
        Vec3 c = center(target, 1F);
        if (c == null) return null;
        if (mode == DirectorCamera.Mode.WATCH) return new Vec3[] {watchFrom, c};
        CameraPath.Pose o = CameraPath.orbit(
                c.x, c.y, c.z, DirectorCamera.radius, DirectorCamera.height, ARMED_ORBIT, orbitStart, ticks / 20.0);
        return new Vec3[] {new Vec3(o.x(), o.y(), o.z()), c};
    }

    private static Vec3[] chase(Entity f) {
        Vec3 pos = f.position();
        Vec3 vel = new Vec3(f.getX() - f.xo, f.getY() - f.yo, f.getZ() - f.zo);
        if (vel.lengthSqr() < 1.0E-6) vel = f.getDeltaMovement();
        dir = ShellCam.smoothDir(dir, ShellCam.unit(vel.x, vel.y, vel.z), ShellCam.alpha(smooth));
        right = ShellCam.right(dir, right);
        lastFlyer = pos;
        if (f instanceof DroneEntity drone) tilt(drone, vel);
        switch (mode) {
            case WATCH -> {
                // камера стоит (или едет вслед), взгляд догоняет снаряд — как у оператора с камерой на плече
                Vec3 from = watchFrom.add(dir[0] * drift / 20, dir[1] * drift / 20, dir[2] * drift / 20);
                watchFrom = from;
                Vec3 l = look == null ? pos : look.lerp(pos, ShellCam.alpha(smooth * 0.5));
                return new Vec3[] {from, l};
            }
            case POV -> {
                Vec3 eye = pos.add(0, f.getBbHeight() * 0.5, 0).add(dir[0] * 0.3, dir[1] * 0.3, dir[2] * 0.3);
                return new Vec3[] {eye, eye.add(dir[0] * 16, dir[1] * 16, dir[2] * 16)};
            }
            default -> {
                double[] c = ShellCam.chase(pos.x, pos.y, pos.z, dir, right, behind, up, side, lead);
                Vec3 camPos = new Vec3(c[0], c[1], c[2]);
                double k = blend <= 0 ? 1 : ShellCam.ease((ticks - lockTick) / blend);
                if (k < 1 && lockFrom != null) camPos = lockFrom.lerp(camPos, k);
                return new Vec3[] {camPos, new Vec3(c[3], c[4], c[5])};
            }
        }
    }

    /** Наклон носа и крен дрона по его полёту — у режиссёра на клиенте; крен камеры pov — от того же поворота. */
    private static void tilt(DroneEntity drone, Vec3 vel) {
        double speed = vel.length() * 20;
        double accel = (speed - lastSpeed) * 20;
        lastSpeed = speed;
        float heading = ShellCam.heading(vel.x, vel.z);
        double yawRate =
                Float.isNaN(heading) || Float.isNaN(lastHeading) ? 0 : CameraPath.delta(lastHeading, heading) * 20;
        if (!Float.isNaN(heading)) lastHeading = heading;
        float a = (float) ShellCam.alpha(smooth);
        float nose = ShellCam.noseDown(speed, accel, MAX_TILT);
        float bank = ShellCam.bank(yawRate, roll, MAX_TILT);
        float prevNose = noseNow;
        float prevRoll = droneRollNow;
        noseNow += (nose - noseNow) * a;
        droneRollNow += (bank - droneRollNow) * a;
        drone.setPitchO(prevNose);
        drone.setBodyXRot(noseNow);
        drone.setPrevRoll(prevRoll);
        drone.setZRot(droneRollNow);
        rollO = rollNow;
        rollNow = droneRollNow;
    }
}
