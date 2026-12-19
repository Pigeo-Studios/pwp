package com.pigeostudios.pwp.warfare.client.director;

import com.pigeostudios.pwp.warfare.client.observe.ObserverClient;
import com.pigeostudios.pwp.warfare.director.CameraPath;
import com.pigeostudios.pwp.warfare.director.DirectorPackets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Камера «Режиссёра» — только клиент владельца, в режиме наблюдателя (вход — тем же пакетом, что «свободная камера»
 * наблюдения модератора). Положение — позиция зрителя раз в тик (игра сама сглаживает между тиками, чанки грузятся
 * вокруг), углы — каждый кадр из той же кривой. Пролёт по ключевым точкам ({@link CameraPath}), орбита, слежение.
 * «Чистый кадр» — без HUD, руки и ников, пока камера идёт. За снарядом, «снаряд мимо» и глазами дрона —
 * {@link DirectorShellCamera}.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class DirectorCamera {
    public enum Mode {
        PATH,
        ORBIT,
        FOLLOW,
        /** За снарядом (ракетой, дроном), вылетевшим у цели. */
        SHELL,
        /** Камера стоит, поворачивается вслед снаряду. */
        WATCH,
        /** Глазами дрона-цели. */
        POV
    }

    /** Ключевые точки пролёта (на сессию клиента). */
    public static final List<CameraPath.Key> KEYS = new ArrayList<>();

    public static Mode mode = Mode.PATH;
    /** Блоков в секунду. */
    public static int speed = 8;
    /** Секунд разгона и торможения. */
    public static int ramp = 2;
    /** Орбита: радиус, высота над целью, градусов в секунду. */
    public static int radius = 14;

    public static int height = 6;
    public static int orbitSpeed = 12;
    /** Слежение: сзади, сверху, сбоку. */
    public static int behind = 10;

    public static boolean clean = true;
    /** Камера стартует вместе с «Мотор!». */
    public static boolean withAction = true;

    /** Цель орбиты и слежения: сущность (id клиента) или точка. */
    private static int targetId = -1;

    private static Vec3 targetPoint;

    /** Тиков стоять в первой позе перед движением. */
    private static final int PRE_ROLL = 10;

    private static boolean running;
    private static int ticks;
    private static CameraPath path;
    private static float orbitStart;
    private static float followYaw;
    private static boolean hidGui;

    private DirectorCamera() {}

    public static boolean running() {
        return running;
    }

    public static void addKey() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) KEYS.add(new CameraPath.Key(p.getX(), p.getEyeY(), p.getZ(), p.getYRot(), p.getXRot()));
    }

    public static void undoKey() {
        if (!KEYS.isEmpty()) KEYS.remove(KEYS.size() - 1);
    }

    /** Длительность пролёта по точкам, секунд (0 — точек мало). */
    public static double pathSeconds() {
        return KEYS.size() < 2 ? 0 : new CameraPath(KEYS, speed, ramp).duration();
    }

    /** Цель — сущность под прицелом (до 256 блоков), иначе точка, куда смотрю. false — ничего не видно. */
    public static boolean pickTarget() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return false;
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(256));
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                p, eye, end, new AABB(eye, end).inflate(2), e -> e != p && !e.isSpectator(), 256 * 256);
        if (hit != null) {
            Entity e = hit.getEntity().getRootVehicle();
            targetId = e.getId();
            targetPoint = null;
            return true;
        }
        var block = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        targetId = -1;
        // мимо — цели нет: камера не улетит к прошлой
        if (block.getType() == HitResult.Type.MISS) {
            targetPoint = null;
            return false;
        }
        targetPoint = block.getLocation();
        return true;
    }

    /** Подпись цели для экрана; null — не выбрана. */
    public static String targetName() {
        Minecraft mc = Minecraft.getInstance();
        if (targetId >= 0 && mc.level != null) {
            Entity e = mc.level.getEntity(targetId);
            return e == null ? null : e.getDisplayName().getString();
        }
        return targetPoint == null
                ? null
                : String.format("%.0f %.0f %.0f", targetPoint.x, targetPoint.y, targetPoint.z);
    }

    /** Старт; false — нечего снимать (мало точек, нет цели). */
    public static boolean start() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return false;
        if (mode == Mode.PATH && KEYS.size() < 2) return false;
        if (mode != Mode.PATH && target(1F) == null) return false;
        // режим наблюдателя: полёт сквозь стены, чанки вокруг камеры — как у «свободной камеры» модератора
        if (!p.isSpectator()) ObserverClient.watch("");
        if (DirectorShellCamera.handles(mode)) return startShell(mc, p);
        path = mode == Mode.PATH ? new CameraPath(KEYS, speed, ramp) : null;
        if (mode == Mode.ORBIT) {
            Vec3 c = target(1F);
            orbitStart = CameraPath.lookYaw(c.x, c.z, p.getX(), p.getZ());
        }
        if (mode == Mode.FOLLOW) {
            Entity e = targetEntity();
            followYaw = e == null ? p.getYRot() : e.getYRot();
        }
        // сервер сам ставит наблюдателя в первую позу; полсекунды камера стоит — телепорт дошёл, чанки подгрузились
        ticks = -PRE_ROLL;
        CameraPath.Pose first = pose(0, 1F);
        if (first != null) {
            DirectorClient.send(new DirectorPackets.CameraAt(
                    first.x(), first.y() - p.getEyeHeight(), first.z(), first.yaw(), first.pitch()));
        }
        running = true;
        if (clean && !mc.options.hideGui) {
            mc.options.hideGui = true;
            hidGui = true;
        }
        return true;
    }

    /** Режимы «за летящим»: своя камера-сущность ({@link DirectorShellCamera}). */
    private static boolean startShell(Minecraft mc, LocalPlayer p) {
        CameraPath.Pose first = DirectorShellCamera.start(mode, targetId, targetPoint);
        if (first == null) return false;
        DirectorClient.send(new DirectorPackets.CameraAt(
                first.x(), first.y() - p.getEyeHeight(), first.z(), first.yaw(), first.pitch()));
        path = null;
        ticks = 0;
        running = true;
        if (clean && !mc.options.hideGui) {
            mc.options.hideGui = true;
            hidGui = true;
        }
        return true;
    }

    public static void stop() {
        if (!running) return;
        running = false;
        DirectorShellCamera.stop();
        Minecraft mc = Minecraft.getInstance();
        if (hidGui) mc.options.hideGui = false;
        hidGui = false;
    }

    public static void toggle() {
        if (running) stop();
        else start();
    }

    private static Entity targetEntity() {
        Minecraft mc = Minecraft.getInstance();
        return targetId < 0 || mc.level == null ? null : mc.level.getEntity(targetId);
    }

    /** Точка цели (центр сущности, сглаженный по кадру) или null. */
    private static Vec3 target(float partial) {
        Entity e = targetEntity();
        if (e != null) return e.getPosition(partial).add(0, e.getBbHeight() * 0.6, 0);
        return targetPoint;
    }

    /** Кадр на момент {@code t} секунд от старта (null — снимать нечего). */
    private static CameraPath.Pose pose(double t, float partial) {
        return switch (mode) {
            case PATH -> path == null ? null : path.at(t);
            case ORBIT -> {
                Vec3 c = target(partial);
                yield c == null ? null : CameraPath.orbit(c.x, c.y, c.z, radius, height, orbitSpeed, orbitStart, t);
            }
                // за летящим кадр ведёт DirectorShellCamera
            case SHELL, WATCH, POV -> null;
            case FOLLOW -> {
                Vec3 c = target(partial);
                if (c == null) yield null;
                double r = Math.toRadians(followYaw);
                double x = c.x + Math.sin(r) * behind + Math.cos(r) * behind * 0.35;
                double z = c.z - Math.cos(r) * behind + Math.sin(r) * behind * 0.35;
                double y = c.y + behind * 0.4;
                yield new CameraPath.Pose(
                        x, y, z, CameraPath.lookYaw(x, z, c.x, c.z), CameraPath.lookPitch(c.x - x, c.y - y, c.z - z));
            }
        };
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !running) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            stop();
            return;
        }
        ticks++;
        if (DirectorShellCamera.handles(mode)) {
            if (!DirectorShellCamera.tick()) stop();
            return;
        }
        if (mode == Mode.FOLLOW) {
            Entity e = targetEntity();
            // курс цели — плавно: машина дёрнулась — камера не дёргается
            if (e != null) followYaw += CameraPath.delta(followYaw, e.getYRot()) * 0.08F;
        }
        CameraPath.Pose pose = pose(Math.max(0, ticks) / 20.0, 1F);
        if (pose == null) {
            stop();
            return;
        }
        // позиция глаз = поза; xo/yo/zo игра выставила в начале тика — между тиками она плавно интерполирует
        p.setDeltaMovement(Vec3.ZERO);
        p.setPos(pose.x(), pose.y() - p.getEyeHeight(), pose.z());
        p.setYRot(pose.yaw());
        p.setXRot(pose.pitch());
        if (path != null && ticks / 20.0 > path.duration() + 1) stop();
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!running) return;
        if (DirectorShellCamera.handles(mode)) {
            DirectorShellCamera.angles(event);
            return;
        }
        double t = ticks < 0 ? 0 : (ticks + event.getPartialTick()) / 20.0;
        CameraPath.Pose pose = pose(t, (float) event.getPartialTick());
        if (pose == null) return;
        event.setYaw(pose.yaw());
        event.setPitch(pose.pitch());
        event.setRoll(0);
    }

    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent event) {
        if (running && clean) event.setResult(Event.Result.DENY);
    }
}
