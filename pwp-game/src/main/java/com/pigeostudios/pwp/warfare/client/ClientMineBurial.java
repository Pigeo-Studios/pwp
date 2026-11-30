package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pigeostudios.pwp.warfare.build.MineBurial;
import com.pigeostudios.pwp.warfare.server.MineBurialService;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

    private static final Set<Integer> BURIED = new HashSet<>();
    private static final double DRAW_DISTANCE_SQ = 64 * 64;
    private static final float PX = 1F / 16F;

    public static void add(int entityId) {
        BURIED.add(entityId);
    }

    public static boolean isBuried(Entity e) {
        return BURIED.contains(e.getId());
    }

    /** На сколько опустить картинку сущности; 0 — не прикопанная мина. */
    public static float sink(Entity e) {
        if (BURIED.isEmpty() || !isBuried(e)) return 0F;
        MineBurial.Kind kind = MineBurialService.kindOf(e);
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
        for (int id : BURIED) {
            Entity mine = mc.level.getEntity(id);
            if (mine == null || mine.position().distanceToSqr(camera) > DRAW_DISTANCE_SQ) continue;
            MineBurial.Kind kind = MineBurialService.kindOf(mine);
            if (kind != null) draw(mc, event.getPoseStack(), buffers.getBuffer(type), mine, kind, camera);
        }
        buffers.endBatch(type);
    }

    private static void draw(
            Minecraft mc, PoseStack pose, VertexConsumer out, Entity mine, MineBurial.Kind kind, Vec3 camera) {
        BlockPos below = BlockPos.containing(mine.getX(), mine.getY() - 0.1, mine.getZ());
        BlockState ground = mc.level.getBlockState(below);
        if (ground.isAir()) return;
        var model = mc.getBlockRenderer().getBlockModel(ground);
        List<BakedQuad> up = model.getQuads(ground, Direction.UP, RandomSource.create(42L));
        TextureAtlasSprite sprite =
                up.isEmpty() ? model.getParticleIcon() : up.get(0).getSprite();
        int color = -1;
        if (!up.isEmpty() && up.get(0).isTinted()) {
            color = mc.getBlockColors()
                    .getColor(ground, mc.level, below, up.get(0).getTintIndex());
        }
        int light = LevelRenderer.getLightColor(mc.level, mine.blockPosition());

        pose.pushPose();
        pose.translate(mine.getX() - camera.x, mine.getY() - camera.y, mine.getZ() - camera.z);
        Matrix4f matrix = pose.last().pose();
        Matrix3f normal = pose.last().normal();
        float y = kind.top() + 0.1F * PX;
        int layer = 0;
        for (MineBurial.Patch patch : MineBurial.patches(kind, mine.getUUID().getLeastSignificantBits())) {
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
