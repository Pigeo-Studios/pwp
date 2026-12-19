package com.pwp.cosmetics.client.founder;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pwp.api.cosmetics.FounderFx;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Клиент визуалов основателя: список тех, у кого они горят (присылает сервер, {@code FounderFxPacket}), сглаженное
 * состояние крыльев на игрока, частицы (угли, споры, дым, след от кончиков крыльев), печать под ногами и вспышка с
 * рыком, когда основатель «включается». Крылья и нимб — слой игрока {@link FounderLayer}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(
        modid = com.pwp.api.PwpCoreMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class FounderFxClient {
    static final ResourceLocation SIGIL = new ResourceLocation("pwp_cosmetics", "textures/founder/demon_sigil.png");

    /** Частицы — только у основателей не дальше этого (блоков). */
    private static final double FX_RANGE = 64;

    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.85F, 0.06F, 0.04F), 1.3F);
    private static final DustParticleOptions ASH = new DustParticleOptions(new Vector3f(0.12F, 0.05F, 0.05F), 1.6F);

    private static final Set<UUID> ACTIVE = new HashSet<>();
    private static final Map<UUID, Wing> WINGS = new HashMap<>();

    /**
     * «Чистый кадр»: пока true, у своего игрока частиц основателя нет (споры, пыль, угли висели розовыми квадратами
     * в кадре съёмки). Ставит «Режиссёр» из pwp-game; читается раз в тик клиента.
     */
    public static java.util.function.BooleanSupplier quiet = () -> false;

    /** Первый список после входа — без вспышек (иначе вспыхнут все, кто уже горел). */
    private static boolean primed;

    private FounderFxClient() {}

    /** Сглаженное состояние крыльев игрока (тик клиента). */
    static final class Wing {
        float air, airO;
        float moving, movingO;
        float crouch, crouchO;
        float phase, phaseO;
    }

    public static void set(List<UUID> players) {
        Set<UUID> next = new HashSet<>(players);
        if (primed) {
            for (UUID id : next) if (!ACTIVE.contains(id)) burst(id);
        }
        ACTIVE.clear();
        ACTIVE.addAll(next);
        WINGS.keySet().retainAll(ACTIVE);
        primed = true;
    }

    public static boolean active(Player p) {
        return p != null && ACTIVE.contains(p.getUUID()) && !p.isInvisible() && !p.isSpectator();
    }

    /** Поза крыльев на кадр: сглаженные состояния и фаза взмаха, интерполированные по {@code partial}. */
    static FounderFx.WingPose pose(Player p, float partial) {
        Wing w = WINGS.get(p.getUUID());
        if (w == null) return FounderFx.target(0F, p.isCrouching(), 0F, 0F);
        float air = Mth.lerp(partial, w.airO, w.air);
        float moving = Mth.lerp(partial, w.movingO, w.moving);
        float crouch = Mth.lerp(partial, w.crouchO, w.crouch);
        float phase = Mth.lerp(partial, w.phaseO, w.phase);
        FounderFx.WingPose stand = FounderFx.target(air, false, moving, phase);
        if (crouch <= 0.001F) return stand;
        FounderFx.WingPose low = FounderFx.target(air, true, moving, phase);
        return new FounderFx.WingPose(
                Mth.lerp(crouch, stand.xRot(), low.xRot()),
                Mth.lerp(crouch, stand.yRot(), low.yRot()),
                Mth.lerp(crouch, stand.zRot(), low.zRot()),
                Mth.lerp(crouch, stand.y(), low.y()),
                Mth.lerp(crouch, stand.joint(), low.joint()));
    }

    static float air(Player p, float partial) {
        Wing w = WINGS.get(p.getUUID());
        return w == null ? 0F : Mth.lerp(partial, w.airO, w.air);
    }

    /** Пульс свечения 0.65..1 — общий для крыльев, нимба и печати. */
    static float pulse(Player p, float partial) {
        float t = p.tickCount + partial;
        return 0.82F + 0.18F * Mth.sin(t * 0.12F);
    }

    // --- тик: состояние крыльев и частицы -------------------------------------------------------------

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) return;
        ParticleStatus ps = mc.options.particles().get();
        for (Player p : level.players()) {
            if (!active(p)) continue;
            Wing w = WINGS.computeIfAbsent(p.getUUID(), k -> new Wing());
            boolean flying = p == mc.player ? p.getAbilities().flying : false;
            boolean airborne = flying || (!p.onGround() && !p.isInWater() && !p.isPassenger());
            double dx = p.getX() - p.xo, dz = p.getZ() - p.zo;
            float speed = (float) Math.sqrt(dx * dx + dz * dz);
            w.airO = w.air;
            w.movingO = w.moving;
            w.crouchO = w.crouch;
            w.phaseO = w.phase;
            w.air = FounderFx.approach(w.air, airborne ? 1F : 0F, 0.18F);
            w.moving = FounderFx.approach(w.moving, Mth.clamp(speed / 0.6F, 0F, 1F), 0.2F);
            w.crouch = FounderFx.approach(w.crouch, p.isCrouching() ? 1F : 0F, 0.3F);
            w.phase += FounderFx.flapFreq(w.air, w.moving);
            if (ps != ParticleStatus.MINIMAL
                    && mc.player != null
                    && !(p == mc.player && quiet.getAsBoolean())
                    && p.distanceToSqr(mc.player) < FX_RANGE * FX_RANGE)
                particles(level, p, w, ps == ParticleStatus.DECREASED);
        }
    }

    private static void particles(ClientLevel level, Player p, Wing w, boolean fewer) {
        RandomSource r = level.random;
        if (fewer && r.nextBoolean()) return;
        double x = p.getX(), y = p.getY(), z = p.getZ();
        // угли поднимаются с кольца печати
        if (w.air < 0.5F && p.tickCount % 2 == 0) {
            double a = r.nextDouble() * Math.PI * 2, rad = 1.0 + r.nextDouble() * 0.15;
            level.addParticle(
                    ParticleTypes.SMALL_FLAME, x + Math.cos(a) * rad, y + 0.05, z + Math.sin(a) * rad, 0, 0.025, 0);
        }
        // багровые споры вокруг тела
        if (r.nextFloat() < 0.35F) {
            double a = r.nextDouble() * Math.PI * 2, rad = 0.6 + r.nextDouble() * 0.7;
            level.addParticle(
                    ParticleTypes.CRIMSON_SPORE,
                    x + Math.cos(a) * rad,
                    y + 0.2 + r.nextDouble() * 1.8,
                    z + Math.sin(a) * rad,
                    0,
                    0.01,
                    0);
        }
        // кровавая пыль и пепел у ног
        if (r.nextFloat() < 0.25F) {
            ParticleOptions o = r.nextBoolean() ? BLOOD : ASH;
            level.addParticle(o, x + r.nextGaussian() * 0.35, y + 0.1, z + r.nextGaussian() * 0.35, 0, 0.02, 0);
        }
        // в воздухе — дымный след от кончиков крыльев
        if (w.air > 0.5F) {
            float yaw = Mth.rotLerp(1F, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
            double fx = -Math.sin(yaw), fz = Math.cos(yaw); // вперёд
            double rx = -fz, rz = fx; // вбок
            for (int s = -1; s <= 1; s += 2) {
                double tx = x - fx * 0.55 + rx * s * 1.45, tz = z - fz * 0.55 + rz * s * 1.45;
                double ty = y + 1.75 + Math.sin(w.phase) * 0.35;
                level.addParticle(BLOOD, tx, ty, tz, 0, 0, 0);
                if (r.nextFloat() < 0.4F) level.addParticle(ParticleTypes.SMOKE, tx, ty, tz, 0, 0.01, 0);
            }
        }
    }

    /** Вспышка: кольцо огня от ног, столб искр, дым и низкий рык. */
    private static void burst(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Player p = mc.level.getPlayerByUUID(id);
        if (p == null || p.distanceToSqr(mc.player) > FX_RANGE * FX_RANGE) return;
        RandomSource r = mc.level.random;
        double x = p.getX(), y = p.getY(), z = p.getZ();
        for (int i = 0; i < 64; i++) {
            double a = i * Math.PI * 2 / 64;
            mc.level.addParticle(ParticleTypes.FLAME, x, y + 0.15, z, Math.cos(a) * 0.32, 0.01, Math.sin(a) * 0.32);
        }
        for (int i = 0; i < 14; i++) mc.level.addParticle(ParticleTypes.LAVA, x, y + 1, z, 0, 0, 0);
        for (int i = 0; i < 30; i++)
            mc.level.addParticle(
                    ParticleTypes.LARGE_SMOKE,
                    x + r.nextGaussian() * 0.5,
                    y + r.nextDouble() * 2,
                    z + r.nextGaussian() * 0.5,
                    0,
                    0.04,
                    0);
        mc.level.playLocalSound(x, y, z, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.8F, 0.6F, false);
        mc.level.playLocalSound(x, y, z, SoundEvents.WITHER_AMBIENT, SoundSource.PLAYERS, 0.35F, 0.55F, false);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
        ACTIVE.clear();
        WINGS.clear();
        primed = false;
    }

    // --- печать под ногами ---------------------------------------------------------------------------

    @SubscribeEvent
    public static void onRenderLiving(RenderLivingEvent.Post<?, ?> e) {
        if (!(e.getEntity() instanceof Player p) || !active(p)) return;
        float partial = e.getPartialTick();
        float fade = 1F - air(p, partial);
        if (fade <= 0.02F) return;
        float glow = fade * pulse(p, partial);
        PoseStack pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(0, 0.02, 0);
        pose.mulPose(Axis.YP.rotationDegrees((p.tickCount + partial) * 0.9F));
        quadXZ(pose, e.getMultiBufferSource(), SIGIL, 1.25F, glow);
        // второй, меньший и встречный — печать «дышит»
        pose.mulPose(Axis.YP.rotationDegrees(-(p.tickCount + partial) * 2.3F));
        pose.translate(0, 0.005, 0);
        quadXZ(pose, e.getMultiBufferSource(), SIGIL, 0.55F, glow * 0.6F);
        pose.popPose();
    }

    /** Светящийся квадрат текстуры на плоскости XZ, обе стороны. */
    static void quadXZ(PoseStack pose, MultiBufferSource buf, ResourceLocation tex, float half, float glow) {
        VertexConsumer vc = buf.getBuffer(RenderType.eyes(tex));
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        int c = Mth.clamp(Math.round(glow * 255), 0, 255);
        float[][] pts = {{-half, -half, 0, 0}, {-half, half, 0, 1}, {half, half, 1, 1}, {half, -half, 1, 0}};
        for (int i = 0; i < 4; i++) vertex(vc, m, n, pts[i][0], 0, pts[i][1], pts[i][2], pts[i][3], c);
        for (int i = 3; i >= 0; i--) vertex(vc, m, n, pts[i][0], 0, pts[i][1], pts[i][2], pts[i][3], c);
    }

    static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float z, float u, float v, int c) {
        vc.vertex(m, x, y, z)
                .color(c, c, c, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(n, 0, 1, 0)
                .endVertex();
    }
}
