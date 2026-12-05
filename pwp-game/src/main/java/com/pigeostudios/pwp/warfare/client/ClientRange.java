package com.pigeostudios.pwp.warfare.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.server.RangePackets;
import com.pigeostudios.pwp.warfare.training.RangeCourse;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.hud.HudZones;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Стрельбище» на клиенте (docs/VEHICLE_GUIDE.md): трасса команды и заезд водителя — только то, что прислал сервер
 * ({@link RangePackets}). Плашка «Трасса 3/8 · 0:42.3 · лучшее 1:10.5» — в стеке верх-центра HUD, ворота — в мире
 * ({@code WorldMarkersHud}). Личный рекорд по виду машины — в {@code config/pwp_range_best.json} (мир матча удаляется
 * после боя, таблицы рекордов нет).
 */
@OnlyIn(Dist.CLIENT)
public final class ClientRange {
    private static final Logger LOG = LoggerFactory.getLogger(ClientRange.class);
    private static final String FILE = "pwp_range_best.json";
    /** Итог заезда висит столько тиков. */
    private static final int RESULT_TICKS = 20 * 8;
    /** Ближе этого к огневому рубежу метка и подсказка гаснут: приехал. */
    private static final double FIRE_NEAR = 15;

    private static final List<RangeCourse.Gate> COURSE = new ArrayList<>();
    private static String category = "";
    private static RangeCourse.Event event = RangeCourse.Event.NONE;
    private static int gate;
    private static int total;
    private static long elapsedAtPacket;
    private static long packetTick;
    private static boolean timing;
    private static RangeCourse.Gate next;
    private static long resultTicks;
    private static long resultUntil;
    private static boolean resultBest;
    private static long previousBest;
    /** Огневой рубеж команды (сервер шлёт всем в своей машине); нет — null. */
    private static RangeCourse.Gate fire;

    private ClientRange() {}

    public static void onCourse(RangePackets.Course p) {
        COURSE.clear();
        for (int i = 0; i < p.xs().length; i++) COURSE.add(new RangeCourse.Gate(p.xs()[i], p.zs()[i], p.rs()[i]));
        category = p.category();
        fire = Float.isFinite(p.fireX()) && Float.isFinite(p.fireZ())
                ? new RangeCourse.Gate(p.fireX(), p.fireZ(), FIRE_NEAR)
                : null;
        if (COURSE.isEmpty()) {
            timing = false;
            next = null;
            event = RangeCourse.Event.NONE;
        }
    }

    public static void onRun(RangePackets.Run p) {
        RangeCourse.Event[] all = RangeCourse.Event.values();
        event = p.event() >= 0 && p.event() < all.length ? all[p.event()] : RangeCourse.Event.NONE;
        gate = p.gate();
        total = p.total();
        if (!p.category().isEmpty()) category = p.category();
        elapsedAtPacket = p.elapsed();
        packetTick = now();
        next = new RangeCourse.Gate(p.nx(), p.nz(), p.nr());
        switch (event) {
            case STARTED, GATE -> timing = true;
            case ARMED -> timing = false;
            case FINISHED -> {
                timing = false;
                next = null;
                String key = key();
                previousBest = loadBest(key);
                resultTicks = p.elapsed();
                resultBest = RangeCourse.isBest(previousBest, resultTicks);
                if (resultBest) saveBest(key, resultTicks);
                resultUntil = now() + RESULT_TICKS;
            }
            case ABORTED -> {
                timing = false;
                next = null;
            }
            default -> {}
        }
    }

    private static long now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    /** Ключ рекорда: карта не важна (трасса своя у каждой), важен вид машины: колёсная / гусеничная / авиация. */
    private static String key() {
        return VehicleGuide.kindOf(category).raceClass();
    }

    /** Ворота, которые надо показать в мире: следующие на заезде, стартовые — пока за рулём и не на трассе. */
    public static RangeCourse.Gate markerGate() {
        Minecraft mc = Minecraft.getInstance();
        if (COURSE.isEmpty() || mc.player == null || mc.player.getVehicle() == null) return null;
        if (next != null && (timing || event == RangeCourse.Event.ARMED)) return next;
        return COURSE.get(0);
    }

    /**
     * Огневой рубеж в мире: всем в машине, пока не на заезде и не приехали (ближе {@link #FIRE_NEAR}) — мишени
     * расставлены по видимости от него.
     */
    public static RangeCourse.Gate fireMarker() {
        Minecraft mc = Minecraft.getInstance();
        if (fire == null || timing || mc.player == null || mc.player.getVehicle() == null) return null;
        return fire.contains(mc.player.getX(), mc.player.getZ()) ? null : fire;
    }

    /** Плашки в стеке верх-центра (после виджета точки и баннера). */
    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !WHud.hudVisible()) return;
        var font = PWPTheme.Fonts.display();
        var stack = WHud.zones().top();
        long t = now();
        if (t < resultUntil) {
            Component label = Component.translatable(
                    resultBest ? "gui.pwpwarfare.range.finish_best" : "gui.pwpwarfare.range.finish");
            String value = RangeCourse.format(resultTicks);
            WHud.stackPlate(
                    g,
                    font,
                    stack,
                    WarfareIcon.FLAG,
                    label,
                    value,
                    resultBest ? WTheme.HUD_POSITIVE : WTheme.HUD_VALUE,
                    -1F,
                    WTheme.HUD_POSITIVE,
                    1F);
            if (!resultBest && previousBest > 0) {
                WHud.hintPlate(
                        g,
                        font,
                        stack,
                        WarfareIcon.CLOCK,
                        Component.translatable("gui.pwpwarfare.range.best", RangeCourse.format(previousBest)),
                        WTheme.HUD_VALUE,
                        1F);
            }
            return;
        }
        if (mc.player.getVehicle() == null) return;
        RangeCourse.Gate fireAt = fireMarker();
        if (COURSE.isEmpty()) {
            // экипаж (и водитель без трассы): только куда ехать стрелять
            if (fireAt != null) fireHint(g, font, stack, mc, fireAt);
            return;
        }
        // трасса — только водителю (сервер шлёт её при посадке за руль)
        long best = loadBestCached();
        if (timing && next != null) {
            long elapsed = elapsedAtPacket + Math.max(0, t - packetTick);
            Component label = Component.translatable("gui.pwpwarfare.range.run", runGate(), total - 1);
            WHud.stackPlate(
                    g,
                    font,
                    stack,
                    WarfareIcon.FLAG,
                    label,
                    RangeCourse.format(elapsed),
                    WTheme.HUD_VALUE,
                    total > 1 ? Math.min(1F, (float) runGate() / (total - 1)) : -1F,
                    PWPTheme.Colors.ACCENT,
                    1F);
            int dist = (int) Math.round(next.distance(mc.player.getX(), mc.player.getZ()));
            Component hint = best > 0
                    ? Component.translatable("gui.pwpwarfare.range.next_best", dist, RangeCourse.format(best))
                    : Component.translatable("gui.pwpwarfare.range.next", dist);
            WHud.hintPlate(g, font, stack, WarfareIcon.MARKER, hint, PWPTheme.Colors.ACCENT, 1F);
            return;
        }
        RangeCourse.Gate start = COURSE.get(0);
        if (event == RangeCourse.Event.ARMED && start.contains(mc.player.getX(), mc.player.getZ())) {
            WHud.hintPlate(
                    g,
                    font,
                    stack,
                    WarfareIcon.FLAG,
                    Component.translatable("gui.pwpwarfare.range.armed"),
                    WTheme.HUD_POSITIVE,
                    1F);
            return;
        }
        int dist = (int) Math.round(start.distance(mc.player.getX(), mc.player.getZ()));
        Component hint = best > 0
                ? Component.translatable("gui.pwpwarfare.range.to_start_best", dist, RangeCourse.format(best))
                : Component.translatable("gui.pwpwarfare.range.to_start", dist);
        WHud.hintPlate(g, font, stack, WarfareIcon.FLAG, hint, PWPTheme.Colors.ACCENT, 1F);
        if (fireAt != null) fireHint(g, font, stack, mc, fireAt);
    }

    private static void fireHint(
            GuiGraphics g,
            net.minecraft.client.gui.Font font,
            HudZones.Stack stack,
            Minecraft mc,
            RangeCourse.Gate at) {
        int dist = (int) Math.round(at.distance(mc.player.getX(), mc.player.getZ()));
        WHud.hintPlate(
                g,
                font,
                stack,
                WarfareIcon.MARKER,
                Component.translatable("gui.pwpwarfare.range.to_fire", dist),
                PWPTheme.Colors.ACCENT,
                1F);
    }

    /** Пройдено отсечек (для полосы прогресса). */
    private static int runGate() {
        return event == RangeCourse.Event.GATE ? gate : Math.max(0, gate - 1);
    }

    // ───────────────────────────── личный рекорд ─────────────────────────────

    private static String cachedKey;
    private static long cachedBest;

    private static long loadBestCached() {
        String k = key();
        if (!k.equals(cachedKey)) {
            cachedKey = k;
            cachedBest = loadBest(k);
        }
        return cachedBest;
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static JsonObject readAll() {
        Path f = file();
        if (!Files.isRegularFile(f)) return new JsonObject();
        try {
            JsonElement root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
            if (root.isJsonObject()) return root.getAsJsonObject();
        } catch (IOException | RuntimeException ex) {
            LOG.warn("Стрельбище: не прочитан {} — рекордов нет", f, ex);
        }
        return new JsonObject();
    }

    static long loadBest(String key) {
        JsonElement e = readAll().get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
        } catch (NumberFormatException ex) {
            LOG.warn("Стрельбище: рекорд «{}» не число", key, ex);
            return 0;
        }
    }

    static void saveBest(String key, long ticks) {
        JsonObject all = readAll();
        all.addProperty(key, ticks);
        cachedKey = null;
        try {
            Files.writeString(file(), all.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOG.warn("Стрельбище: не записан {}", file(), ex);
        }
    }
}
