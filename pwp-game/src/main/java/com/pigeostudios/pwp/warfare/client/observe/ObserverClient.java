package com.pigeostudios.pwp.warfare.client.observe;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.hud.RenderedFov;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.observe.ObserverPackets;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.hud.Hud;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Режим наблюдения модератора: линии к игрокам, рамки сквозь стены, направление взгляда, пути пуль, подписи и плашка
 * о том, за кем идёт камера. Включается сам, когда модератор в спектаторе (выключатель — в окне наблюдения), данные
 * присылает сервер и только модератору-наблюдателю. Клавиши: окно наблюдения, следующий и предыдущий игрок.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class ObserverClient {
    private static final Logger LOG = LoggerFactory.getLogger(ObserverClient.class);

    private ObserverClient() {}

    public static final KeyMapping MENU_KEY = key("observer_menu", GLFW.GLFW_KEY_O);
    public static final KeyMapping NEXT_KEY = key("observer_next", GLFW.GLFW_KEY_RIGHT);
    public static final KeyMapping PREV_KEY = key("observer_prev", GLFW.GLFW_KEY_LEFT);

    private static KeyMapping key(String id, int code) {
        return new KeyMapping(
                "key.pwpwarfare." + id,
                KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM,
                code,
                "key.categories.pwpwarfare");
    }

    /** Что показывать. Живёт до выхода из игры. */
    public static boolean enabled = true;

    public static boolean tracers = true;
    public static boolean boxes = true;
    public static boolean labels = true;
    public static boolean aimLines = true;
    public static boolean shots = true;
    /** "" — все, иначе "Blue"/"Red". */
    public static String teamFilter = "";

    private static final long STALE_MS = 1500L;
    private static final long SHOT_MS = 8000L;
    private static final int SHOTS_MAX = 600;
    private static final double AIM_LENGTH = 30.0;
    private static final int BLUE = 0xFF4FA3FF;
    private static final int RED = 0xFFFF5C5C;
    private static final int GREY = 0xFFD0D4DA;
    private static final int ORANGE = 0xFFFFA233;
    private static final int AIM = 0x99FFE066;

    private record Trail(ObserverPackets.Shot shot, long at) {}

    private static List<ObserverPackets.Entry> players = List.of();
    private static long snapshotAt;
    private static final Deque<Trail> TRAILS = new ArrayDeque<>();
    private static boolean subscribed;

    public static void snapshot(ObserverPackets.Snapshot s) {
        players = s.players();
        snapshotAt = System.currentTimeMillis();
    }

    public static void shot(ObserverPackets.Shot s) {
        TRAILS.addLast(new Trail(s, System.currentTimeMillis()));
        while (TRAILS.size() > SHOTS_MAX) TRAILS.removeFirst();
    }

    /** Кадр сервера (для окна наблюдения). */
    public static List<ObserverPackets.Entry> players() {
        return System.currentTimeMillis() - snapshotAt > STALE_MS ? List.of() : players;
    }

    /** Модератор в спектаторе (или креативе) — единственное состояние, в котором сервер шлёт данные. */
    public static boolean observing() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isSpectator() && AdminPanel.hasAccess();
    }

    private static boolean active() {
        return enabled && observing();
    }

    public static void watch(String name) {
        PacketHandler.INSTANCE.sendToServer(new ObserverPackets.Watch(name));
    }

    /** Ник игрока, чьими глазами смотрит камера; "" — свободная камера. */
    public static String watched() {
        Entity cam = Minecraft.getInstance().getCameraEntity();
        return cam instanceof Player p && p != Minecraft.getInstance().player
                ? p.getGameProfile().getName()
                : "";
    }

    private static void step(int dir) {
        List<String> names = new ArrayList<>();
        for (ObserverPackets.Entry e : players()) if (visible(e)) names.add(e.name());
        if (names.isEmpty()) return;
        names.sort(String.CASE_INSENSITIVE_ORDER);
        int i = names.indexOf(watched());
        watch(names.get(i < 0 ? (dir > 0 ? 0 : names.size() - 1) : Math.floorMod(i + dir, names.size())));
    }

    static boolean visible(ObserverPackets.Entry e) {
        return teamFilter.isEmpty() || teamFilter.equalsIgnoreCase(e.team());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) {
            subscribed = false;
            players = List.of();
            TRAILS.clear();
            return;
        }
        boolean want = active();
        if (want != subscribed) {
            subscribed = want;
            PacketHandler.INSTANCE.sendToServer(new ObserverPackets.Subscribe(want));
            if (!want) {
                players = List.of();
                TRAILS.clear();
            }
        }
        while (MENU_KEY.consumeClick()) {
            if (AdminPanel.hasAccess() && mc.screen == null) mc.setScreen(new ObserverScreen(null));
        }
        while (NEXT_KEY.consumeClick()) if (observing()) step(1);
        while (PREV_KEY.consumeClick()) if (observing()) step(-1);
        long now = System.currentTimeMillis();
        while (!TRAILS.isEmpty() && now - TRAILS.peekFirst().at() > SHOT_MS) TRAILS.removeFirst();
    }

    // ---------------------------------------------------------------- мир

    /** Поворот камеры этого кадра (как в {@code WorldMarkersHud}). */
    private static final Matrix4f VIEW = new Matrix4f();

    private static boolean viewReady;
    private static final MultiBufferSource.BufferSource TEXT = MultiBufferSource.immediate(new BufferBuilder(1536));

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            VIEW.set(e.getPoseStack().last().pose());
            viewReady = true;
            return;
        }
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || !viewReady) return;
        viewReady = false;
        Minecraft mc = Minecraft.getInstance();
        if (!active() || mc.level == null || mc.options.hideGui) return;
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            draw(mc, e);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** Игрок этого кадра: плавная позиция сущности, если клиент её знает, иначе из кадра сервера. */
    private record Target(ObserverPackets.Entry e, Vec3 feet, double height, Vec3 eyes, Vec3 look) {}

    private static Target target(Minecraft mc, ObserverPackets.Entry e, float partial) {
        Entity ent = mc.level.getEntity(e.entityId());
        if (ent instanceof Player p && p.getUUID().equals(e.uuid())) {
            Vec3 feet = p.getPosition(partial);
            return new Target(
                    e,
                    feet,
                    p.getBbHeight(),
                    feet.add(0, p.getEyeHeight(), 0),
                    Vec3.directionFromRotation(p.getViewXRot(partial), p.getViewYRot(partial)));
        }
        Vec3 feet = new Vec3(e.x(), e.y(), e.z());
        return new Target(e, feet, 1.8, feet.add(0, 1.62, 0), Vec3.directionFromRotation(e.pitch(), e.yaw()));
    }

    private static int color(ObserverPackets.Entry e) {
        if (e.is(ObserverPackets.DOWNED)) return ORANGE;
        if (e.team().equalsIgnoreCase("Blue")) return BLUE;
        if (e.team().equalsIgnoreCase("Red")) return RED;
        return GREY;
    }

    private static void draw(Minecraft mc, RenderLevelStageEvent event) {
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        Vec3 forward = new Vec3(event.getCamera().getLookVector());
        Vec3 up = new Vec3(event.getCamera().getUpVector());
        // начало линий — чуть ниже прицела, перед самой камерой
        Vec3 origin = forward.scale(1.0).subtract(up.scale(0.35));

        Entity camera = mc.getCameraEntity();
        List<Target> targets = new ArrayList<>();
        for (ObserverPackets.Entry e : players()) {
            if (!visible(e) || (camera != null && camera.getUUID().equals(e.uuid()))) continue;
            targets.add(target(mc, e, partial));
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.lineWidth(1.5F);
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f m = VIEW;
        for (Target t : targets) {
            int c = color(t.e());
            Vec3 feet = t.feet().subtract(cam);
            if (tracers) line(buf, m, origin, feet.add(0, t.height() * 0.5, 0), c);
            if (boxes) box(buf, m, feet, 0.3, t.height(), c);
            if (aimLines) {
                Vec3 eyes = t.eyes().subtract(cam);
                line(buf, m, eyes, eyes.add(t.look().scale(AIM_LENGTH)), AIM);
            }
        }
        if (shots) {
            long now = System.currentTimeMillis();
            for (Trail trail : TRAILS) {
                ObserverPackets.Shot s = trail.shot();
                float age = (now - trail.at()) / (float) SHOT_MS;
                int alpha = (int) (255 * Math.max(0.15F, 1F - age));
                // мимо — белым, попал в игрока — красным, в голову — пурпурным
                int rgb = s.headshot() ? 0xFF40FF : s.hitPlayer() ? 0xFF3030 : 0xE8E8E8;
                Vec3 a = new Vec3(s.x0(), s.y0(), s.z0()).subtract(cam);
                Vec3 b = new Vec3(s.x1(), s.y1(), s.z1()).subtract(cam);
                line(buf, m, a, b, (alpha << 24) | rgb);
                if (s.hitPlayer()) box(buf, m, b.subtract(0, 0.12, 0), 0.12, 0.24, (alpha << 24) | rgb);
            }
        }
        Tesselator.getInstance().end();
        RenderSystem.lineWidth(1F);

        if (labels) {
            for (Target t : targets) label(mc, event, t, cam);
            TEXT.endBatch();
        }
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    private static void line(BufferBuilder buf, Matrix4f m, Vec3 a, Vec3 b, int argb) {
        int al = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, bl = argb & 255;
        buf.vertex(m, (float) a.x, (float) a.y, (float) a.z).color(r, g, bl, al).endVertex();
        buf.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(r, g, bl, al).endVertex();
    }

    private static void box(BufferBuilder buf, Matrix4f m, Vec3 base, double half, double height, int argb) {
        double[][] c = {{-half, -half}, {half, -half}, {half, half}, {-half, half}};
        for (int i = 0; i < 4; i++) {
            double[] a = c[i], b = c[(i + 1) % 4];
            line(buf, m, base.add(a[0], 0, a[1]), base.add(b[0], 0, b[1]), argb);
            line(buf, m, base.add(a[0], height, a[1]), base.add(b[0], height, b[1]), argb);
            line(buf, m, base.add(a[0], 0, a[1]), base.add(a[0], height, a[1]), argb);
        }
    }

    private static Component held(ObserverPackets.Entry e) {
        if (e.held().isEmpty()) return Component.empty();
        try {
            Component c = Component.Serializer.fromJson(e.held());
            return c == null ? Component.empty() : c;
        } catch (RuntimeException ex) {
            LOG.debug("Наблюдение: битое имя предмета", ex);
            return Component.empty();
        }
    }

    private static void label(Minecraft mc, RenderLevelStageEvent event, Target t, Vec3 cam) {
        ObserverPackets.Entry e = t.e();
        Vec3 at = t.feet().add(0, t.height() + 0.35, 0).subtract(cam);
        double dist = at.length();
        Font font = PWPTheme.Fonts.display();
        Component name = Component.literal(
                (e.is(ObserverPackets.SUSPICIOUS) ? "⚠ " : "") + e.name() + "  " + Math.round(dist) + "m");
        Component state = Component.literal(Math.round(e.health()) + " HP  ").append(held(e));

        PoseStack ps = new PoseStack();
        ps.last().pose().set(VIEW);
        ps.translate(at.x, at.y, at.z);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float s = (float) (Math.max(4.0, dist) * 0.0022 * RenderedFov.get() / 70.0);
        ps.scale(-s, -s, s);
        Matrix4f m = ps.last().pose();
        text(font, m, name, -font.lineHeight * 2 - 1, color(e));
        // вдали — только ник и дистанция, чтобы подписи не слипались в кашу
        if (dist < 80) text(font, m, state, -font.lineHeight, 0xFFFFFFFF);
    }

    private static void text(Font font, Matrix4f m, Component text, int y, int color) {
        font.drawInBatch(
                text,
                -font.width(text) / 2F,
                y,
                color,
                false,
                m,
                TEXT,
                Font.DisplayMode.SEE_THROUGH,
                0x80000000,
                0xF000F0);
    }

    // ---------------------------------------------------------------- плашка

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post event) {
        if (!observing() || !WHud.hudVisible() || Minecraft.getInstance().screen != null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(
                "pwpwarfare.observer.hud.title",
                watched().isEmpty()
                        ? Component.translatable("pwpwarfare.observer.free_camera")
                        : Component.literal(watched())));
        String name = watched();
        for (ObserverPackets.Entry e : players()) {
            if (!e.name().equals(name)) continue;
            lines.add(Component.translatable(
                    "pwpwarfare.observer.hud.health", Math.round(e.health()), Math.round(e.maxHealth())));
            if (!e.kit().isEmpty()) {
                lines.add(Component.translatableWithFallback(
                        "gui.pwpwarfare.kit." + e.kit().toLowerCase(java.util.Locale.ROOT), e.kit()));
            }
            if (!e.held().isEmpty()) lines.add(held(e));
            ShotLine stats = ShotLine.of(e);
            lines.add(Component.translatable("pwpwarfare.observer.hud.shots", stats.shots(), stats.hits()));
            lines.add(Component.translatable("pwpwarfare.observer.hud.accuracy", stats.accuracy(), stats.head()));
            if (e.is(ObserverPackets.SUSPICIOUS)) {
                lines.add(Component.translatable("pwpwarfare.observer.hud.suspicious"));
            }
        }
        if (!enabled) lines.add(Component.translatable("pwpwarfare.observer.hud.off"));
        lines.add(Component.translatable(
                "pwpwarfare.observer.hud.keys", KeyNames.of(MENU_KEY), KeyNames.of(PREV_KEY), KeyNames.of(NEXT_KEY)));
        plate(event.getGuiGraphics(), lines);
    }

    private record ShotLine(int shots, int hits, int accuracy, int head) {
        static ShotLine of(ObserverPackets.Entry e) {
            return new ShotLine(
                    e.shots(),
                    e.hits(),
                    e.shots() == 0 ? 0 : Math.min(100, e.hits() * 100 / e.shots()),
                    e.hits() == 0 ? 0 : Math.min(100, e.headshots() * 100 / e.hits()));
        }
    }

    private static void plate(GuiGraphics g, List<Component> lines) {
        Font font = PWPTheme.Fonts.display();
        HudZones.Stack stack = Hud.zones().right();
        Rect col = stack.area();
        int inner = Math.max(1, col.w() - 8);
        List<net.minecraft.util.FormattedCharSequence> wrapped = new ArrayList<>();
        for (Component c : lines) wrapped.addAll(UIDraw.wrap(font, c, inner, 0));
        int h = wrapped.size() * (font.lineHeight + 1) + 6;
        int y = stack.next(h);
        if (y == HudZones.Stack.NONE) return;
        g.fill(col.x(), y, col.right(), y + h, 0xA0101418);
        g.fill(col.x(), y, col.x() + 2, y + h, PWPTheme.Text.ACCENT);
        int ty = y + 4;
        for (var line : wrapped) {
            g.drawString(font, line, col.x() + 6, ty, PWPTheme.Text.BODY, false);
            ty += font.lineHeight + 1;
        }
    }

    @Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        private Keys() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(MENU_KEY);
            event.register(NEXT_KEY);
            event.register(PREV_KEY);
        }
    }
}
