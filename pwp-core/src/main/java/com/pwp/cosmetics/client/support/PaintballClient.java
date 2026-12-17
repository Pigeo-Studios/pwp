package com.pwp.cosmetics.client.support;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pwp.api.cosmetics.Paintball;
import com.pwp.api.cosmetics.SupportPerks;
import com.pwp.cosmetics.support.PaintballPackets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Клиент пейнтбола лобби ({@link Paintball}, {@code docs/SUPPORT.md}; стреляют предметом лобби —
 * {@link com.pwp.lobby.gadget.LobbyGadgets}): шарики в полёте
 * (ведёт сам по тем же правилам, что сервер), кляксы на гранях блоков, на игроках ({@link PaintBodyLayer}) и на
 * экране у того, в кого попали. Чужое прячет настройка «Эффекты поддержки в лобби»; своё и попавшее в тебя видно всегда.
 */
@OnlyIn(Dist.CLIENT)
public final class PaintballClient {
    /** Лист: три кляксы и шарик (клетки по горизонтали, белые — красятся цветом игрока). */
    static final ResourceLocation SHEET = new ResourceLocation("pwp_cosmetics", "textures/support/paint_splat.png");

    private static final class Ball {
        final int id;
        final boolean mine;
        final int color;
        final byte kind;
        final double[] pos;
        final double[] prev;
        final double[] vel;
        int age;
        boolean stopped;

        Ball(PaintballPackets.Shot s, boolean mine) {
            id = s.id();
            this.mine = mine;
            color = s.color();
            kind = s.kind();
            pos = new double[] {s.x(), s.y(), s.z()};
            prev = pos.clone();
            vel = new double[] {s.vx(), s.vy(), s.vz()};
        }
    }

    private static final class BlockSplat {
        final BlockPos pos;
        final Direction face;
        final double u;
        final double v;
        final float size;
        final float rot;
        final int variant;
        final int color;
        final long born;
        final boolean mine;
        /** Свет перед гранью — раз в {@link #LIGHT_REFRESH_MS}, а не каждый кадр на каждую кляксу. */
        int light;

        boolean lit;
        long lightAt;

        BlockSplat(
                BlockPos pos,
                Direction face,
                double u,
                double v,
                float size,
                float rot,
                int variant,
                int color,
                long born,
                boolean mine) {
            this.pos = pos;
            this.face = face;
            this.u = u;
            this.v = v;
            this.size = size;
            this.rot = rot;
            this.variant = variant;
            this.color = color;
            this.born = born;
            this.mine = mine;
        }
    }

    private static final long LIGHT_REFRESH_MS = 1000L;

    record BodySplat(Paintball.BodySplat at, float rot, int variant, int color, long born, boolean mine) {}

    private record ScreenSplat(float x, float y, float size, float rot, int variant, int color, long born, long life) {}

    private static final List<Ball> BALLS = new ArrayList<>();
    private static final ArrayDeque<BlockSplat> BLOCKS = new ArrayDeque<>();
    private static final Map<Integer, ArrayDeque<BodySplat>> BODY = new HashMap<>();
    private static final List<ScreenSplat> SCREEN = new ArrayList<>();
    private static final Random RNG = new Random();

    private PaintballClient() {}

    // ── пакеты ──

    public static void onShot(PaintballPackets.Shot s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean mine = s.shooter() == mc.player.getId();
        if (!mine && !SupportPerks.visible(show(), false)) return;
        if (BALLS.size() < 512) BALLS.add(new Ball(s, mine));
    }

    public static void onHit(PaintballPackets.Hit h) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        boolean mine = false;
        for (Iterator<Ball> it = BALLS.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            if (b.id == h.id()) {
                mine = b.mine;
                it.remove();
            }
        }
        boolean onMe = h.target() == mc.player.getId();
        if (!mine && !onMe && !SupportPerks.visible(show(), false)) return;
        long now = System.currentTimeMillis();
        if (h.kind() == Paintball.CONFETTI) {
            confetti(level, h);
            return;
        }
        burst(level, h);
        float rot = RNG.nextFloat() * 360F;
        int variant = RNG.nextInt(Paintball.VARIANTS);
        if (h.target() < 0) {
            blockSplat(level, h, rot, variant, now, mine);
            return;
        }
        Entity e = level.getEntity(h.target());
        if (!(e instanceof AbstractClientPlayer p)) return;
        double[] m = Paintball.toModel(h.x() - p.getX(), h.y() - p.getY(), h.z() - p.getZ(), p.yBodyRot);
        double[] d = Paintball.dirToModel(h.dx(), h.dy(), h.dz(), p.yBodyRot);
        Paintball.BodySplat at = Paintball.onBody(m, d, "slim".equals(p.getModelName()), Paintball.BODY_SIZE);
        ArrayDeque<BodySplat> list = BODY.computeIfAbsent(p.getId(), k -> new ArrayDeque<>());
        list.addLast(new BodySplat(at, rot, variant, h.color(), now, mine || onMe));
        while (list.size() > Paintball.MAX_BODY) list.removeFirst();
        if (onMe) screenSplat(mc, at.part() == Paintball.Part.HEAD, variant, h.color(), now);
    }

    private static void blockSplat(
            ClientLevel level, PaintballPackets.Hit h, float rot, int variant, long now, boolean mine) {
        Direction face = Direction.from3DDataValue(h.face());
        Vec3 at = new Vec3(h.x(), h.y(), h.z());
        BlockPos pos = BlockPos.containing(
                at.subtract(face.getStepX() * 0.01, face.getStepY() * 0.01, face.getStepZ() * 0.01));
        Vector3f[] axes = axes(face);
        double lu = local(at, pos, axes[0]), lv = local(at, pos, axes[1]);
        boolean[] over = new boolean[4];
        Direction[] edges = edges(face);
        for (int i = 0; i < 4; i++) over[i] = continues(level, pos, edges[i], face);
        double[] c = Paintball.clampOnFace(lu, lv, Paintball.BLOCK_SIZE, over);
        BLOCKS.addLast(new BlockSplat(
                pos, face, c[0], c[1], (float) Paintball.BLOCK_SIZE, rot, variant, h.color(), now, mine));
        while (BLOCKS.size() > Paintball.MAX_BLOCK) BLOCKS.removeFirst();
    }

    /** За краем грани та же плоскость: сосед — целый блок, и перед его такой же гранью пусто. */
    private static boolean continues(ClientLevel level, BlockPos pos, Direction edge, Direction face) {
        BlockPos n = pos.relative(edge);
        return level.getBlockState(n).isSolidRender(level, n)
                && !level.getBlockState(n.relative(face)).isSolidRender(level, n.relative(face));
    }

    private static void screenSplat(Minecraft mc, boolean head, int variant, int color, long now) {
        float size = head ? 0.5F : 0.24F;
        float x = head ? 0.35F + RNG.nextFloat() * 0.3F : (RNG.nextBoolean() ? 0.08F : 0.78F) + RNG.nextFloat() * 0.14F;
        float y = head ? 0.3F + RNG.nextFloat() * 0.3F : 0.15F + RNG.nextFloat() * 0.6F;
        SCREEN.add(new ScreenSplat(
                x, y, size, RNG.nextFloat() * 360F, variant, color, now, head ? Paintball.SCREEN_MS : 1_500L));
        while (SCREEN.size() > 6) SCREEN.remove(0);
    }

    /**
     * Конфетти: вспышка и разноцветные искры фейерверка во все стороны (пыль гасит скорость в 10 раз и падала кольцом
     * у ног — искры летят и мерцают), плюс медленные хлопья пыли.
     */
    private static void confetti(ClientLevel level, PaintballPackets.Hit h) {
        net.minecraft.client.particle.ParticleEngine engine = Minecraft.getInstance().particleEngine;
        level.addParticle(net.minecraft.core.particles.ParticleTypes.FLASH, h.x(), h.y(), h.z(), 0, 0, 0);
        for (int i = 0; i < 60; i++) {
            Vector3f c = rgb(Paintball.COLORS[RNG.nextInt(Paintball.COLORS.length)]);
            double vx = RNG.nextGaussian() * 0.12,
                    vy = RNG.nextGaussian() * 0.12 + 0.08,
                    vz = RNG.nextGaussian() * 0.12;
            net.minecraft.client.particle.Particle spark = engine.createParticle(
                    net.minecraft.core.particles.ParticleTypes.FIREWORK, h.x(), h.y(), h.z(), vx, vy, vz);
            if (spark != null) spark.setColor(c.x(), c.y(), c.z());
        }
        for (int i = 0; i < 24; i++) {
            int c = Paintball.COLORS[RNG.nextInt(Paintball.COLORS.length)];
            level.addParticle(
                    new DustParticleOptions(rgb(c), 1.0F + RNG.nextFloat() * 0.6F),
                    h.x() + (RNG.nextDouble() - 0.5) * 2.4,
                    h.y() + RNG.nextDouble() * 1.2,
                    h.z() + (RNG.nextDouble() - 0.5) * 2.4,
                    0,
                    0,
                    0);
        }
    }

    private static void burst(ClientLevel level, PaintballPackets.Hit h) {
        Vector3f c = rgb(h.color());
        DustParticleOptions dust = new DustParticleOptions(c, 1.1F);
        for (int i = 0; i < 9; i++) {
            level.addParticle(
                    dust,
                    h.x(),
                    h.y(),
                    h.z(),
                    (RNG.nextDouble() - 0.5) * 0.6 - h.dx() * 0.2,
                    RNG.nextDouble() * 0.4,
                    (RNG.nextDouble() - 0.5) * 0.6 - h.dz() * 0.2);
        }
    }

    // ── тик ──

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        if (mc.isPaused()) return;
        for (Iterator<Ball> it = BALLS.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            if (++b.age > Paintball.maxTicks(b.kind) + 5) {
                it.remove();
                continue;
            }
            System.arraycopy(b.pos, 0, b.prev, 0, 3);
            if (b.stopped) continue;
            Paintball.step(b.pos, b.vel);
            Vec3 from = new Vec3(b.prev[0], b.prev[1], b.prev[2]), to = new Vec3(b.pos[0], b.pos[1], b.pos[2]);
            var hit = level.clip(
                    new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) {
                Vec3 l = hit.getLocation();
                b.pos[0] = l.x;
                b.pos[1] = l.y;
                b.pos[2] = l.z;
                b.stopped = true; // ждём попадание от сервера
            }
        }
        long now = System.currentTimeMillis();
        BLOCKS.removeIf(s -> Paintball.alpha(s.born, Paintball.BLOCK_LIFE_MS, now) < 0
                || level.getBlockState(s.pos).isAir());
        for (Iterator<Map.Entry<Integer, ArrayDeque<BodySplat>>> it =
                        BODY.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<Integer, ArrayDeque<BodySplat>> en = it.next();
            en.getValue().removeIf(s -> Paintball.alpha(s.born, Paintball.BODY_LIFE_MS, now) < 0);
            if (en.getValue().isEmpty() || level.getEntity(en.getKey()) == null) it.remove();
        }
        SCREEN.removeIf(s -> now - s.born > s.life);
    }

    /** Кляксы на игроке для {@link PaintBodyLayer} (по настройке видимости). */
    static List<BodySplat> body(int entityId) {
        ArrayDeque<BodySplat> list = BODY.get(entityId);
        if (list == null || list.isEmpty()) return List.of();
        SupportPerks.Show show = show();
        List<BodySplat> out = new ArrayList<>(list.size());
        for (BodySplat s : list) if (SupportPerks.visible(show, s.mine)) out.add(s);
        return out;
    }

    // ── рисовка ──

    private static void renderWorld(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (BLOCKS.isEmpty() && BALLS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        Vec3 cam = e.getCamera().getPosition();
        PoseStack pose = e.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.entityTranslucent(SHEET);
        VertexConsumer vc = buffers.getBuffer(type);
        long now = System.currentTimeMillis();
        SupportPerks.Show show = show();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        int i = 0;
        for (BlockSplat s : BLOCKS) {
            i++;
            if (!SupportPerks.visible(show, s.mine)) continue;
            float a = Paintball.alpha(s.born, Paintball.BLOCK_LIFE_MS, now);
            if (a <= 0) continue;
            Vector3f[] ax = axes(s.face);
            Vector3f nrm = FACE_NORMALS[s.face.ordinal()];
            double off = 0.004 + 0.0004 * (i % 10);
            double ox = s.pos.getX() + (s.face.getStepX() > 0 ? 1 : 0) + nrm.x * off;
            double oy = s.pos.getY() + (s.face.getStepY() > 0 ? 1 : 0) + nrm.y * off;
            double oz = s.pos.getZ() + (s.face.getStepZ() > 0 ? 1 : 0) + nrm.z * off;
            if (!s.lit || now - s.lightAt >= LIGHT_REFRESH_MS || now < s.lightAt) {
                s.light = LevelRenderer.getLightColor(level, s.pos.relative(s.face));
                s.lit = true;
                s.lightAt = now;
            }
            quad(vc, m, n, ox, oy, oz, ax[0], ax[1], s.u, s.v, s.size / 2F, s.rot, s.variant, s.color, a, s.light, nrm);
        }
        float partial = e.getPartialTick();
        Vec3 eye = e.getCamera().getPosition();
        for (Ball b : BALLS) {
            double x = b.prev[0] + (b.pos[0] - b.prev[0]) * partial;
            double y = b.prev[1] + (b.pos[1] - b.prev[1]) * partial;
            double z = b.prev[2] + (b.pos[2] - b.prev[2]) * partial;
            // у самой камеры шарик закрывает полэкрана серым диском — рисуем, когда отлетел
            if (eye.distanceToSqr(x, y, z) < 1.5 * 1.5) continue;
            pose.pushPose();
            pose.translate(x, y, z);
            pose.mulPose(e.getCamera().rotation());
            Matrix4f bm = pose.last().pose();
            Matrix3f bn = pose.last().normal();
            quad(
                    vc,
                    bm,
                    bn,
                    0,
                    0,
                    0,
                    AXIS_X,
                    AXIS_Y,
                    0,
                    0,
                    0.07F,
                    0,
                    Paintball.VARIANTS,
                    b.kind == Paintball.CONFETTI ? 0xF4F1E8 : b.color,
                    1F,
                    net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                    AXIS_Z);
            pose.popPose();
        }
        pose.popPose();
        buffers.endBatch(type);
    }

    /** Квадрат кляксы в плоскости осей {@code au}, {@code av} с центром {@code (u, v)} от точки {@code o}. */
    static void quad(
            VertexConsumer vc,
            Matrix4f m,
            Matrix3f n,
            double ox,
            double oy,
            double oz,
            Vector3f au,
            Vector3f av,
            double u,
            double v,
            float half,
            float rotDeg,
            int variant,
            int color,
            float alpha,
            int light,
            Vector3f nrm) {
        float cs = (float) Math.cos(Math.toRadians(rotDeg)), sn = (float) Math.sin(Math.toRadians(rotDeg));
        float r = ((color >> 16) & 255) / 255F, g = ((color >> 8) & 255) / 255F, b = (color & 255) / 255F;
        float u0 = variant / (float) (Paintball.VARIANTS + 1), u1 = (variant + 1) / (float) (Paintball.VARIANTS + 1);
        for (float[] c : CORNERS) {
            float cu = c[2] == 0 ? u0 : u1;
            float du = (c[0] * cs - c[1] * sn) * half, dv = (c[0] * sn + c[1] * cs) * half;
            double pu = u + du, pv = v + dv;
            float x = (float) (ox + au.x * pu + av.x * pv);
            float y = (float) (oy + au.y * pu + av.y * pv);
            float z = (float) (oz + au.z * pu + av.z * pv);
            vc.vertex(m, x, y, z)
                    .color(r, g, b, alpha)
                    .uv(cu, c[3])
                    .overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light)
                    .normal(n, nrm.x, nrm.y, nrm.z)
                    .endVertex();
        }
    }

    private static void renderScreen(GuiGraphics g, int w, int h) {
        if (SCREEN.isEmpty()) return;
        long now = System.currentTimeMillis();
        RenderSystem.enableBlend();
        for (ScreenSplat s : SCREEN) {
            float left = 1F - (now - s.born) / (float) s.life;
            if (left <= 0) continue;
            float a = Math.min(1F, left * 2.5F);
            int size = Math.max(16, (int) (s.size * h));
            g.pose().pushPose();
            g.pose().translate(s.x * w, s.y * h, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(s.rot));
            g.setColor(
                    ((s.color >> 16) & 255) / 255F, ((s.color >> 8) & 255) / 255F, (s.color & 255) / 255F, a * 0.92F);
            g.blit(
                    SHEET,
                    -size / 2,
                    -size / 2,
                    size,
                    size,
                    s.variant * 32F,
                    0F,
                    32,
                    32,
                    32 * (Paintball.VARIANTS + 1),
                    32);
            g.pose().popPose();
        }
        g.setColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    // ── оси граней ──

    /** Оси грани (u, v) в мире. */
    // общие только для чтения (каждый кадр на каждую кляксу раньше создавались заново) — не менять на месте
    private static final Vector3f AXIS_X = new Vector3f(1, 0, 0);

    private static final Vector3f AXIS_Y = new Vector3f(0, 1, 0);
    private static final Vector3f AXIS_Z = new Vector3f(0, 0, 1);
    private static final Vector3f[] AXES_Y = {AXIS_X, AXIS_Z};
    private static final Vector3f[] AXES_Z = {AXIS_X, AXIS_Y};
    private static final Vector3f[] AXES_X = {AXIS_Z, AXIS_Y};
    /** Нормаль грани по {@code Direction.ordinal()}. */
    private static final Vector3f[] FACE_NORMALS = new Vector3f[Direction.values().length];

    static {
        for (Direction d : Direction.values()) {
            FACE_NORMALS[d.ordinal()] = new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ());
        }
    }

    /** Углы квадрата: знаки по u и v, столбец текстуры (0 — u0, 1 — u1), строка v. */
    private static final float[][] CORNERS = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};

    private static Vector3f[] axes(Direction face) {
        return switch (face.getAxis()) {
            case Y -> AXES_Y;
            case Z -> AXES_Z;
            case X -> AXES_X;
        };
    }

    /** Соседи за краями грани по порядку −u, +u, −v, +v. */
    private static Direction[] edges(Direction face) {
        return switch (face.getAxis()) {
            case Y -> new Direction[] {Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH};
            case Z -> new Direction[] {Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP};
            case X -> new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.DOWN, Direction.UP};
        };
    }

    private static double local(Vec3 at, BlockPos pos, Vector3f axis) {
        double d = (at.x - pos.getX()) * axis.x + (at.y - pos.getY()) * axis.y + (at.z - pos.getZ()) * axis.z;
        return Math.max(0, Math.min(1, d));
    }

    static Vector3f rgb(int color) {
        return new Vector3f(((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F);
    }

    private static SupportPerks.Show show() {
        return com.pwp.coreclient.settings.CoreUiSettings.SUPPORT_FX.get();
    }

    @Mod.EventBusSubscriber(
            modid = com.pwp.api.PwpCoreMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.FORGE,
            value = Dist.CLIENT)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent e) {
            if (e.phase == TickEvent.Phase.END) tick();
        }

        @SubscribeEvent
        public static void onRenderLevel(RenderLevelStageEvent e) {
            renderWorld(e);
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
            BALLS.clear();
            BLOCKS.clear();
            BODY.clear();
            SCREEN.clear();
        }
    }

    @Mod.EventBusSubscriber(
            modid = com.pwp.api.PwpCoreMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent
        public static void onRegisterOverlays(RegisterGuiOverlaysEvent e) {
            e.registerBelowAll("pwp_paint_screen", (gui, g, partial, w, h) -> renderScreen(g, w, h));
        }
    }
}
