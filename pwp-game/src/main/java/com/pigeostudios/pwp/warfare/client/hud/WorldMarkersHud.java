package com.pigeostudios.pwp.warfare.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.hud.WorldMarks;
import com.pigeostudios.pwp.warfare.map.MapMarks;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Метки в мире (как в Squad) — единственный рендер меток в мире. В мире только приказы своего отряда/звена (движение,
 * атака, оборона, стройка) с дальномером и пинги лидеров без дальномера; информационные метки карты (ФОБ, ралли,
 * враг) — только на карте ({@link WorldMarks#inWorld}).
 *
 * <p>Рисуется в мировых координатах (билборд, постоянный экранный размер), а не проекцией на HUD: проекция по вектору
 * камеры не учитывала покачивание вида, и значок «плыл» за камерой. Стадии и матрицы — см. {@link
 * #onRenderLevel}. Приказ звена видят лидер отряда и само звено
 * ({@link WorldMarks#seesFireteamMark}). Гейт — {@link WHud#hudVisible}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class WorldMarkersHud {
    private WorldMarkersHud() {}

    /** Подъём значка над блоком метки. */
    private static final double LIFT = 1.5;
    /** Полуразмер квадрата значка в единицах билборда. */
    private static final float HALF = 8F;
    /** Масштаб на блок дистанции при FOV 70 — значок около 12 px GUI на любом расстоянии. */
    private static final float SCALE_PER_BLOCK = 0.0032F;
    /** Дальномер относительно значка: шрифт 9 px против значка 16 — без увеличения цифры мелкие. */
    private static final float TEXT_SCALE = 1.35F;

    private static final ResourceLocation[] ORDER = icons("");
    private static final ResourceLocation[] ORDER_BRAVO = icons("_bravo");
    private static final ResourceLocation[] ORDER_CHARLIE = icons("_charlie");
    private static final ResourceLocation PING = tex("ping_eye");
    private static final ResourceLocation PING_BRAVO = tex("ping_eye_bravo");
    private static final ResourceLocation PING_CHARLIE = tex("ping_eye_charlie");

    private static ResourceLocation tex(String name) {
        return new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + name + ".png");
    }

    private static ResourceLocation[] icons(String s) {
        return new ResourceLocation[] {
            tex("marker_move" + s), tex("marker_attack" + s), tex("marker_defend" + s), tex("marker_build" + s)
        };
    }

    /** Поворот камеры этого кадра — снят в AFTER_WEATHER, рисуем по нему в AFTER_LEVEL. */
    private static final Matrix4f VIEW = new Matrix4f();

    private static boolean viewReady;

    /**
     * Две стадии одного кадра. Рисовать в AFTER_WEATHER нельзя: при «Фантастической» графике там включён слой погоды,
     * и при сведении слоёв текст и значок без глубины уходят под блоки. AFTER_LEVEL рисует прямо в кадр, уже собранный
     * целиком, но Forge 47.x отдаёт туда PoseStack проекции (с покачиванием), а не камеры, поэтому поворот камеры
     * берём из AFTER_WEATHER того же кадра.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onRenderLevel(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            VIEW.set(e.getPoseStack().last().pose());
            viewReady = true;
            return;
        }
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || !viewReady) return;
        viewReady = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || !WHud.hudVisible()) return;
        String me = mc.player.getScoreboardName();
        WarfareWorldData.Squad squad = null;
        for (var s : ClientData.clientSquads) {
            if (s.members.contains(me)) {
                squad = s;
                break;
            }
        }
        var gate = com.pigeostudios.pwp.warfare.client.ClientRange.markerGate();
        var fire = com.pigeostudios.pwp.warfare.client.ClientRange.fireMarker();
        if (squad == null && gate == null && fire == null) return;
        boolean sl = squad != null && me.equals(squad.leader);
        boolean bravo = squad != null
                && WorldMarks.seesFireteamMark(sl, squad.bravoMembers.contains(me) || me.equals(squad.bravoLeader));
        boolean charlie = squad != null
                && WorldMarks.seesFireteamMark(sl, squad.charlieMembers.contains(me) || me.equals(squad.charlieLeader));
        long now = mc.level.getGameTime();

        // Поворот камеры — только в VIEW. Глобальная modelview должна быть единичной: в части стадий (AFTER_WEATHER,
        // облака) Minecraft вписывает туда тот же поворот, и он применился бы дважды — значок ехал бы за взглядом.
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            drawAll(mc, e, squad, bravo, charlie, now);
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void drawAll(
            Minecraft mc,
            RenderLevelStageEvent e,
            WarfareWorldData.Squad squad,
            boolean bravo,
            boolean charlie,
            long now) {
        PoseStack view = new PoseStack();
        view.last().pose().set(VIEW);
        Ctx c = new Ctx(mc, view, e.getCamera().getPosition());
        // «Стрельбище»: следующие ворота трассы (или стартовые) — водителю, с дальномером
        var gate = com.pigeostudios.pwp.warfare.client.ClientRange.markerGate();
        if (gate != null) {
            int gx = (int) Math.floor(gate.x());
            int gz = (int) Math.floor(gate.z());
            double gy = groundY(mc, gx, gz, (int) mc.player.getY());
            draw(c, ORDER[0], WorldMarks.Kind.RANGE_GATE, 1F, gate.x(), gy + LIFT + 2, gate.z());
        }
        // огневой рубеж — всему экипажу: значок «атака», мишени видны от него
        var fire = com.pigeostudios.pwp.warfare.client.ClientRange.fireMarker();
        if (fire != null) {
            int fx = (int) Math.floor(fire.x());
            int fz = (int) Math.floor(fire.z());
            double fy = groundY(mc, fx, fz, (int) mc.player.getY());
            draw(c, ORDER[1], WorldMarks.Kind.RANGE_GATE, 1F, fire.x(), fy + LIFT + 2, fire.z());
        }
        if (squad == null) {
            c.buffers.endBatch();
            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
            return;
        }
        // приказы: лидера отряда — всему отряду, звеньев — лидеру отряда и звену
        order(c, squad.marker, ORDER, now);
        if (bravo) order(c, squad.bravoMarker, ORDER_BRAVO, now);
        if (charlie) order(c, squad.charlieMarker, ORDER_CHARLIE, now);
        // пинги «смотри сюда» — мигают, без дальномера
        float blink = 0.7F + (float) Math.sin(now * 0.4F) * 0.25F;
        ping(c, squad.pingPos, squad.pingExpiry, PING, now, blink);
        if (bravo) ping(c, squad.bravoPingPos, squad.bravoPingExpiry, PING_BRAVO, now, blink);
        if (charlie) ping(c, squad.charliePingPos, squad.charliePingExpiry, PING_CHARLIE, now, blink);
        c.buffers.endBatch();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    /**
     * Свой буфер текста: общий {@code renderBuffers().bufferSource()} может держать чужую отложенную геометрию, и она
     * отрисовалась бы с нашей единичной modelview.
     */
    private static final MultiBufferSource.BufferSource TEXT = MultiBufferSource.immediate(new BufferBuilder(1536));

    private record Ctx(Minecraft mc, PoseStack pose, Vec3 cam, MultiBufferSource.BufferSource buffers, Font font) {
        Ctx(Minecraft mc, PoseStack pose, Vec3 cam) {
            this(mc, pose, cam, TEXT, PWPTheme.Fonts.display());
        }
    }

    private static void order(Ctx c, WarfareWorldData.SquadMarker m, ResourceLocation[] icons, long now) {
        // истёкший приказ не рисуем, даже если сервер ещё не снял его; к концу срока гаснет (MapMarks)
        if (m == null || m.type < 0 || m.type > 3 || now >= m.expiryTick) return;
        float age = MapMarks.alphaUntil(MapMarks.Kind.ORDER, m.expiryTick, now);
        // приказ с карты стоит на Y=64 — поднимаем на рельеф (если чанк загружен)
        double y = m.isPhysical ? m.y : groundY(c.mc, m.x, m.z, m.y);
        draw(c, icons[m.type], WorldMarks.Kind.ORDER, age, m.x + 0.5, y + LIFT, m.z + 0.5);
    }

    private static void ping(Ctx c, BlockPos pos, long expiry, ResourceLocation icon, long now, float blink) {
        if (pos == null || now >= expiry) return;
        float age = blink * MapMarks.alphaUntil(MapMarks.Kind.PING, expiry, now);
        draw(c, icon, WorldMarks.Kind.PING, age, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private static int groundY(Minecraft mc, int x, int z, int fallback) {
        if (!mc.level.hasChunk(x >> 4, z >> 4)) return fallback;
        return mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
    }

    private static void draw(
            Ctx c, ResourceLocation icon, WorldMarks.Kind kind, float age, double x, double y, double z) {
        if (!WorldMarks.inWorld(kind)) return;
        double dx = x - c.cam.x, dy = y - c.cam.y, dz = z - c.cam.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float a = WorldMarks.alpha(kind, dist, age);
        if (a <= 0.02F) return;

        PoseStack ps = c.pose;
        ps.pushPose();
        ps.translate(dx, dy, dz);
        ps.mulPose(c.mc.getEntityRenderDispatcher().cameraOrientation());
        // постоянный экранный размер: масштаб растёт с дистанцией, с прицелом (меньше FOV) — уменьшается
        float s = (float) (dist * SCALE_PER_BLOCK * RenderedFov.get() / 70.0);
        ps.scale(-s, -s, s);
        Matrix4f m = ps.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderTexture(0, icon);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int ai = (int) (a * 255F);
        buf.vertex(m, -HALF, -HALF, 0F).uv(0F, 0F).color(255, 255, 255, ai).endVertex();
        buf.vertex(m, -HALF, HALF, 0F).uv(0F, 1F).color(255, 255, 255, ai).endVertex();
        buf.vertex(m, HALF, HALF, 0F).uv(1F, 1F).color(255, 255, 255, ai).endVertex();
        buf.vertex(m, HALF, -HALF, 0F).uv(1F, 0F).color(255, 255, 255, ai).endVertex();
        Tesselator.getInstance().end();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();

        if (WorldMarks.rangefinder(kind)) {
            // дальномер крупнее значка, без подложки (владелец 03.12: плашка лишняя); читается на траве и на
            // небе за счёт тёмного контура в 1 px — четыре сдвинутые тёмные копии под белым текстом
            ps.pushPose();
            ps.scale(TEXT_SCALE, TEXT_SCALE, TEXT_SCALE);
            // единица — из lang («м»/«m»/«км»), как дальномер приказа на карте
            String d = com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer.scaleLabel((int) Math.round(dist))
                    .getString();
            float tx = -c.font.width(d) / 2F, ty = (HALF + 2F) / TEXT_SCALE;
            int alpha = Math.max(4, ai);
            int outline = (alpha << 24) | 0x0A0C0E;
            Matrix4f tm = ps.last().pose();
            for (int k = 0; k < 4; k++) {
                float ox = k == 0 ? -1 : k == 1 ? 1 : 0, oy = k == 2 ? -1 : k == 3 ? 1 : 0;
                c.font.drawInBatch(
                        d, tx + ox, ty + oy, outline, false, tm, c.buffers, Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
            }
            c.font.drawInBatch(
                    d,
                    tx,
                    ty,
                    (alpha << 24) | 0xFFFFFF,
                    false,
                    tm,
                    c.buffers,
                    Font.DisplayMode.SEE_THROUGH,
                    0,
                    0xF000F0);
            ps.popPose();
        }
        ps.popPose();
    }
}
