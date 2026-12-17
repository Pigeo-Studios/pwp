package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pigeostudios.pwp.warfare.build.MineBurial;
import com.pigeostudios.pwp.warfare.server.MineBurialService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Прикопанные мины на клиенте: кто прикопан (id сущностей из {@code MineBurialService.Buried}), насколько опустить
 * картинку ({@code mixin.MineBurialOffsetMixin}) и клочки грунта поверх — текстурой и оттенком блока под миной.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientMineBurial {
    private ClientMineBurial() {}

    /**
     * Кэш прикопанной мины: вид и клочки не меняются (тип сущности, UUID), текстура и оттенок грунта под миной —
     * раз в {@link #GROUND_REFRESH_TICKS} (раньше всё это — каждый кадр: реестр, список клочков, квады модели).
     */
    private static final class Burial {
        boolean resolved;
        MineBurial.Kind kind;
        List<MineBurial.Patch> patches;
        boolean groundKnown;
        long groundAt;
        boolean groundAir;
        TextureAtlasSprite sprite;
        int color = -1;

        MineBurial.Kind kind(Entity e) {
            if (!resolved) {
                resolved = true;
                kind = MineBurialService.kindOf(e);
                if (kind != null) patches = MineBurial.patches(kind, e.getUUID().getLeastSignificantBits());
            }
            return kind;
        }
    }

    private static final Map<Integer, Burial> BURIED = new HashMap<>();
    private static final double DRAW_DISTANCE_SQ = 64 * 64;
    private static final float PX = 1F / 16F;
    private static final long GROUND_REFRESH_TICKS = 20L;

    public static void add(int entityId) {
        BURIED.put(entityId, new Burial());
    }

    public static boolean isBuried(Entity e) {
        return BURIED.containsKey(e.getId());
    }

    /** На сколько опустить картинку сущности; 0 — не прикопанная мина. */
    public static float sink(Entity e) {
        if (BURIED.isEmpty()) return 0F;
        Burial b = BURIED.get(e.getId());
        if (b == null) return 0F;
        MineBurial.Kind kind = b.kind(e);
        return kind == null ? 0F : kind.sink();
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) BURIED.remove(event.getEntity().getId());
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) BURIED.clear();
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || BURIED.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS);
        long now = mc.level.getGameTime();
        for (Map.Entry<Integer, Burial> entry : BURIED.entrySet()) {
            Entity mine = mc.level.getEntity(entry.getKey());
            if (mine == null || mine.position().distanceToSqr(camera) > DRAW_DISTANCE_SQ) continue;
            Burial b = entry.getValue();
            if (b.kind(mine) != null) draw(mc, event.getPoseStack(), buffers.getBuffer(type), mine, b, camera, now);
        }
        buffers.endBatch(type);
    }

    /** Текстура и оттенок грунта под миной — в кэш мины (раз в секунду). */
    private static void refreshGround(Minecraft mc, Entity mine, Burial b, long now) {
        b.groundKnown = true;
        b.groundAt = now;
        BlockPos below = BlockPos.containing(mine.getX(), mine.getY() - 0.1, mine.getZ());
        BlockState ground = mc.level.getBlockState(below);
        b.groundAir = ground.isAir();
        if (b.groundAir) return;
        var model = mc.getBlockRenderer().getBlockModel(ground);
        List<BakedQuad> up = model.getQuads(ground, Direction.UP, RandomSource.create(42L));
        b.sprite = up.isEmpty() ? model.getParticleIcon() : up.get(0).getSprite();
        int color = -1;
        if (!up.isEmpty() && up.get(0).isTinted()) {
            color = mc.getBlockColors()
                    .getColor(ground, mc.level, below, up.get(0).getTintIndex());
        }
        b.color = color;
    }

    private static void draw(
            Minecraft mc, PoseStack pose, VertexConsumer out, Entity mine, Burial b, Vec3 camera, long now) {
        // время мира могут перевести назад — тогда тоже обновить
        if (!b.groundKnown || now - b.groundAt >= GROUND_REFRESH_TICKS || now < b.groundAt) {
            refreshGround(mc, mine, b, now);
        }
        if (b.groundAir) return;
        MineBurial.Kind kind = b.kind;
        TextureAtlasSprite sprite = b.sprite;
        int color = b.color;
        int light = LevelRenderer.getLightColor(mc.level, mine.blockPosition());

        pose.pushPose();
        pose.translate(mine.getX() - camera.x, mine.getY() - camera.y, mine.getZ() - camera.z);
        Matrix4f matrix = pose.last().pose();
        Matrix3f normal = pose.last().normal();
        float y = kind.top() + 0.1F * PX;
        int layer = 0;
        for (MineBurial.Patch patch : b.patches) {
            // соседние клочки перекрываются: чуть разная высота, чтобы не мерцали
            float h = y + (layer++) * 0.0004F;
            float x0 = patch.x() - patch.half();
            float x1 = patch.x() + patch.half();
            float z0 = patch.z() - patch.half();
            float z1 = patch.z() + patch.half();
            // кусок текстуры по мировым координатам — рисунок совпадает с блоком под миной
            float u = (float) Mth.frac(mine.getX() + x0) * 16F;
            float v = (float) Mth.frac(mine.getZ() + z0) * 16F;
            float u1 = Math.min(16F, u + patch.half() * 32F);
            float v1 = Math.min(16F, v + patch.half() * 32F);
            vertex(out, matrix, normal, x0, h, z0, color, sprite.getU(u), sprite.getV(v), light);
            vertex(out, matrix, normal, x0, h, z1, color, sprite.getU(u), sprite.getV(v1), light);
            vertex(out, matrix, normal, x1, h, z1, color, sprite.getU(u1), sprite.getV(v1), light);
            vertex(out, matrix, normal, x1, h, z0, color, sprite.getU(u1), sprite.getV(v), light);
        }
        pose.popPose();
    }

    private static void vertex(
            VertexConsumer out,
            Matrix4f matrix,
            Matrix3f normal,
            float x,
            float y,
            float z,
            int color,
            float u,
            float v,
            int light) {
        out.vertex(matrix, x, y, z)
                .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(normal, 0F, 1F, 0F)
                .endVertex();
    }
}
