package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.DroneSignalRules;
import ru.lavafrai.uncomplicatedfpv.entity.flight.BatteryModel;

/**
 * OSD FPV-дрона: телеметрия сверху, перекрестие, авиагоризонт, шкалы тангажа/крена, координаты.
 *
 * <p>PWP: тексты собираются раз в тик (значения и так меняются с тиком сущности), а не каждый кадр: оригинал на каждом
 * кадре пускал луч вниз до 384 блоков (радиовысота), переводил ~15 строк и компилировал шаблон времени. Горизонт и
 * шкалы рисуются покадрово по интерполяции — картинка плавная.</p>
 */
public final class FpvTelemetryHudRenderer {
    @NotNull
    public static final FpvTelemetryHudRenderer INSTANCE = new FpvTelemetryHudRenderer();

    private static final int FRAME_TEXTURE_WIDTH = 1920;
    private static final int FRAME_TEXTURE_HEIGHT = 1080;
    private static final int HUD_COLOR = -1507359;
    private static final int DIM_COLOR = -6553713;
    private static final int PANEL_COLOR = 1979711488;
    private static final int WARNING_COLOR = -49859;

    /** Кэш текстов OSD на один тик. */
    private static final Lines LINES = new Lines();

    private FpvTelemetryHudRenderer() {}

    public void render(
            @NotNull GuiGraphics graphics,
            int screenWidth,
            int screenHeight,
            @NotNull DroneOverlayContext context,
            float partialTick) {
        if (screenWidth <= 0 || screenHeight <= 0) return;
        AddonDroneEntity drone = context.getDrone();
        Font font = Minecraft.getInstance().font;
        LINES.refresh(context, drone, partialTick, font);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        SafeArea area = safeArea(screenWidth, screenHeight);
        drawTopTelemetry(graphics, font, area, context);
        drawCenterReticle(graphics, screenWidth / 2, screenHeight / 2);
        drawHorizon(graphics, screenWidth / 2, screenHeight / 2, drone, partialTick);
        drawSideScales(graphics, font, area);
        drawBottomTelemetry(graphics, font, area);
        drawLowBattery(graphics, font, area, drone);
        RenderSystem.disableBlend();
    }

    public void renderSignalLost(@NotNull GuiGraphics graphics, int screenWidth, int screenHeight) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Font font = Minecraft.getInstance().font;
        String text = text("hud.uncomplicatedfpv.fpv.signal_lost");
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.scale(2.4F, 2.4F, 1.0F);
        int x = Math.round(screenWidth / 2.4F / 2.0F - font.width(text) / 2.0F);
        int y = Math.round(screenHeight / 2.4F * 0.36F);
        graphics.fill(x - 5, y - 4, x + font.width(text) + 5, y + 13, -1610612736);
        graphics.drawString(font, text, x, y, WARNING_COLOR, false);
        pose.popPose();
        RenderSystem.disableBlend();
    }

    private void drawTopTelemetry(GuiGraphics graphics, Font font, SafeArea area, DroneOverlayContext context) {
        int centerX = area.centerX;
        int top = area.top;
        // Сигнал — покадрово (плавное значение), остальное — из кэша тика
        int signal = DroneSignalRules.INSTANCE.signalPercent(context.getSignalQuality());
        String signalLine = LINES.signalLine(signal);
        int leftX = Math.max(centerX - 245, area.left);
        int centerBlockX = centerX - LINES.centerWidth / 2;
        int rightWidth = Math.max(LINES.rightWidth, font.width(signalLine));
        int rightX = Math.max(Math.min(centerX + 128, area.right - rightWidth - 4), centerX + 74);
        drawTextBlock(graphics, font, LINES.left, LINES.leftWidth, leftX, top, null, null);
        drawTextBlock(graphics, font, LINES.center, LINES.centerWidth, centerBlockX, top, null, null);
        drawTextBlock(
                graphics,
                font,
                LINES.right,
                rightWidth,
                rightX,
                top,
                signalLine,
                signal <= 20 ? WARNING_COLOR : HUD_COLOR);
    }

    /** Мигающее «НИЗКИЙ ЗАРЯД» под верхней телеметрией (2 раза в секунду). */
    private static void drawLowBattery(GuiGraphics graphics, Font font, SafeArea area, AddonDroneEntity drone) {
        if (!LINES.lowBattery || (drone.level().getGameTime() / 5) % 2 == 0) return;
        String t = LINES.lowBatteryText;
        int x = area.centerX - font.width(t) / 2;
        int y = area.top + 40;
        graphics.fill(x - 3, y - 2, x + font.width(t) + 3, y + 10, PANEL_COLOR);
        graphics.drawString(font, t, x, y, WARNING_COLOR, false);
    }

    private static void drawCenterReticle(GuiGraphics graphics, int cx, int cy) {
        graphics.fill(cx - 12, cy, cx - 7, cy + 1, HUD_COLOR);
        graphics.fill(cx + 7, cy, cx + 12, cy + 1, HUD_COLOR);
        graphics.fill(cx, cy - 12, cx + 1, cy - 7, HUD_COLOR);
        graphics.fill(cx, cy + 7, cx + 1, cy + 12, HUD_COLOR);
        graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, HUD_COLOR);
    }

    private static void drawHorizon(GuiGraphics graphics, int cx, int cy, AddonDroneEntity drone, float partialTick) {
        PoseStack pose = graphics.pose();
        float roll = drone.getRoll(partialTick);
        int pitchOffset = Math.round(Mth.clamp(-drone.getBodyPitch(partialTick) * 1.4F, -42.0F, 42.0F));
        pose.pushPose();
        pose.translate(cx, cy + 30 + pitchOffset, 0.0);
        pose.mulPose(Axis.ZP.rotationDegrees(-roll));
        int half = 145 / 2;
        graphics.fill(-half, -1, half, 1, HUD_COLOR);
        graphics.fill(-half, -5, -half + 18, -3, HUD_COLOR);
        graphics.fill(half - 18, -5, half, -3, HUD_COLOR);
        graphics.fill(-22, 8, 22, 10, DIM_COLOR);
        graphics.fill(-58, 5, -24, 7, DIM_COLOR);
        graphics.fill(24, 5, 58, 7, DIM_COLOR);
        pose.popPose();
    }

    private static void drawSideScales(GuiGraphics graphics, Font font, SafeArea area) {
        int cy = area.centerY;
        int leftX = Math.max(area.centerX - 188, area.left + 42);
        int rightX = Math.min(area.centerX + 188, area.right - 42);
        int topY = Math.max(cy - 88, area.top + 58);
        int bottomY = Math.min(cy + 88, area.bottom - 44);
        drawDottedVertical(graphics, leftX, topY, bottomY);
        drawDottedVertical(graphics, rightX, topY, bottomY);
        graphics.drawString(font, LINES.pitch, leftX - 36, cy - 4, HUD_COLOR, false);
        graphics.drawString(font, LINES.roll, rightX + 6, cy - 4, HUD_COLOR, false);
        graphics.drawString(font, LINES.scaleMarker, leftX + 44, cy - 7, HUD_COLOR, false);
        graphics.drawString(font, LINES.scaleMarker, rightX - 46, cy - 7, HUD_COLOR, false);
    }

    private static void drawBottomTelemetry(GuiGraphics graphics, Font font, SafeArea area) {
        drawTextBlock(
                graphics,
                font,
                LINES.bottom,
                LINES.bottomWidth,
                area.centerX - LINES.bottomWidth / 2,
                area.bottom - 14,
                null,
                null);
    }

    /** Блок строк на полупрозрачной подложке; {@code extra} — дополнительная последняя строка своим цветом. */
    private static void drawTextBlock(
            GuiGraphics graphics,
            Font font,
            List<String> lines,
            int width,
            int x,
            int y,
            @Nullable String extra,
            @Nullable Integer extraColor) {
        int count = lines.size() + (extra != null ? 1 : 0);
        if (count == 0) return;
        graphics.fill(x - 3, y - 2, x + width + 4, y + (count - 1) * 10 + 12, PANEL_COLOR);
        for (int i = 0; i < lines.size(); i++) graphics.drawString(font, lines.get(i), x, y + i * 10, HUD_COLOR, false);
        if (extra != null) {
            graphics.drawString(
                    font, extra, x, y + lines.size() * 10, extraColor != null ? extraColor : HUD_COLOR, false);
        }
    }

    private static void drawDottedVertical(GuiGraphics graphics, int x, int y1, int y2) {
        for (int y = y1; y <= y2; y += 6) graphics.fill(x, y, x + 2, y + 2, y / 6 % 4 == 0 ? DIM_COLOR : HUD_COLOR);
    }

    private static String text(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static SafeArea safeArea(int screenWidth, int screenHeight) {
        double scale =
                Math.max((double) screenWidth / FRAME_TEXTURE_WIDTH, (double) screenHeight / FRAME_TEXTURE_HEIGHT);
        int frameWidth = (int) Math.round(FRAME_TEXTURE_WIDTH * scale);
        int frameHeight = (int) Math.round(FRAME_TEXTURE_HEIGHT * scale);
        int frameX = (screenWidth - frameWidth) / 2;
        int frameY = (screenHeight - frameHeight) / 2;
        int inset = Math.max(52, Math.round(frameWidth * 0.13F));
        return new SafeArea(
                Mth.clamp(frameX + inset, 0, screenWidth),
                Mth.clamp(frameY + Math.max(42, Math.round(frameHeight * 0.075F)) + 8, 0, screenHeight),
                Mth.clamp(frameX + frameWidth - inset, 0, screenWidth),
                Mth.clamp(frameY + frameHeight - (Math.max(44, Math.round(frameHeight * 0.1F)) + 6), 0, screenHeight),
                screenWidth / 2,
                screenHeight / 2);
    }

    private record SafeArea(int left, int top, int right, int bottom, int centerX, int centerY) {}

    /** Тексты OSD, пересобираемые раз в тик (или при смене дрона/языка). */
    private static final class Lines {
        private long tick = Long.MIN_VALUE;
        private int droneId = -1;
        private String language = "";
        private DateTimeFormatter timeFormat;
        private String timeFormatPattern = "";
        private int lastSignal = -1;
        private String lastSignalLine = "";
        private String filledBar = "";
        private String emptyBar = "";

        List<String> left = List.of();
        List<String> center = List.of();
        List<String> right = List.of();
        double usedAh;
        double amps;
        boolean lowBattery;
        String lowBatteryText = "";
        List<String> bottom = List.of();
        int leftWidth;
        int centerWidth;
        int rightWidth;
        int bottomWidth;
        String pitch = "";
        String roll = "";
        String scaleMarker = "";

        void refresh(DroneOverlayContext context, AddonDroneEntity drone, float partialTick, Font font) {
            Minecraft mc = Minecraft.getInstance();
            long now = drone.level().getGameTime();
            String lang = mc.options.languageCode;
            if (now == tick && drone.getId() == droneId && lang.equals(language)) return;
            boolean languageChanged = !lang.equals(language);
            // Расход за полёт копится по тикам (сброс при смене дрона)
            if (drone.getId() != droneId) {
                usedAh = 0.0;
            } else if (tick != Long.MIN_VALUE) {
                long dt = Math.max(0L, Math.min(now - tick, 20L));
                usedAh += BatteryModel.ampHoursPerTick(amps) * dt;
            }
            tick = now;
            droneId = drone.getId();
            language = lang;
            if (languageChanged) {
                scaleMarker = text("hud.uncomplicatedfpv.fpv.scale_marker");
                filledBar = text("hud.uncomplicatedfpv.fpv.signal_bar_filled");
                emptyBar = text("hud.uncomplicatedfpv.fpv.signal_bar_empty");
                lastSignal = -1;
            }
            String pattern = text("hud.uncomplicatedfpv.fpv.time_format");
            if (timeFormat == null || !pattern.equals(timeFormatPattern)) {
                timeFormatPattern = pattern;
                try {
                    timeFormat = DateTimeFormatter.ofPattern(pattern);
                } catch (IllegalArgumentException e) {
                    timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss");
                }
            }

            int speedKmh = (int) Math.round(drone.getDeltaMovement().length() * 72.0);
            int altitude = (int) Math.round(radioAltitudeMeters(drone));
            int azimuth = Mth.positiveModulo(Math.round(drone.getYaw(partialTick) + 180.0F), 360);
            left = List.of(
                    text("hud.uncomplicatedfpv.fpv.distance", (int) Math.round(context.getDistanceFromOperator())),
                    text("hud.uncomplicatedfpv.fpv.speed", speedKmh));
            center = List.of(
                    text("hud.uncomplicatedfpv.fpv.altitude", altitude),
                    text("hud.uncomplicatedfpv.fpv.heading", String.format(Locale.ROOT, "%03d", azimuth)),
                    text("hud.uncomplicatedfpv.fpv.time", LocalTime.now().format(timeFormat)));
            float power = SbwVehicleCompat.getPower(drone);
            int maxEnergy = SbwVehicleCompat.getMaxEnergy(drone);
            double energy = maxEnergy > 0 ? (double) SbwVehicleCompat.getEnergy(drone) / maxEnergy : 1.0;
            amps = BatteryModel.amps(power, drone.getDeltaMovement().length());
            lowBattery = maxEnergy > 0 && energy < BatteryModel.LOW_FRACTION;
            right = List.of(
                    text(
                            "hud.uncomplicatedfpv.fpv.battery_value",
                            fmt1(BatteryModel.volts(energy, BatteryModel.throttle(power)))),
                    text("hud.uncomplicatedfpv.fpv.capacity_value", String.format(Locale.ROOT, "%.2f", usedAh)),
                    text("hud.uncomplicatedfpv.fpv.current_value", fmt1(amps)));
            lowBatteryText = text("hud.uncomplicatedfpv.fpv.battery_low");
            bottom = List.of(text(
                    "hud.uncomplicatedfpv.fpv.coordinates",
                    signedCoordinate(drone.getX()),
                    signedCoordinate(drone.getZ())));
            pitch = text("hud.uncomplicatedfpv.fpv.pitch", Math.round(drone.getBodyPitch(partialTick)));
            roll = text("hud.uncomplicatedfpv.fpv.roll", Math.round(drone.getRoll(partialTick)));
            leftWidth = width(font, left);
            centerWidth = width(font, center);
            rightWidth = width(font, right);
            bottomWidth = width(font, bottom);
        }

        String signalLine(int signal) {
            if (signal == lastSignal) return lastSignalLine;
            int filled = Mth.clamp(signal / 14, 0, 7);
            StringBuilder bars = new StringBuilder();
            for (int i = 0; i < 7; i++) bars.append(i < filled ? filledBar : emptyBar);
            lastSignal = signal;
            lastSignalLine = text("hud.uncomplicatedfpv.fpv.signal", bars.toString(), signal);
            return lastSignalLine;
        }

        private static String fmt1(double v) {
            return String.format(Locale.ROOT, "%.1f", v);
        }

        private static int width(Font font, List<String> lines) {
            int w = 0;
            for (String line : lines) w = Math.max(w, font.width(line));
            return w;
        }

        private static String signedCoordinate(double value) {
            String key = value >= 0.0
                    ? "hud.uncomplicatedfpv.fpv.coordinate.positive"
                    : "hud.uncomplicatedfpv.fpv.coordinate.negative";
            return text(key, String.format(Locale.US, "%.4f", Math.abs(value)));
        }

        private static double radioAltitudeMeters(AddonDroneEntity drone) {
            Level level = drone.level();
            Vec3 start = drone.position();
            BlockHitResult hit = level.clip(new ClipContext(
                    start,
                    new Vec3(start.x, level.getMinBuildHeight(), start.z),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    drone));
            return hit.getType() == HitResult.Type.MISS
                    ? Math.max(start.y - level.getMinBuildHeight(), 0.0)
                    : Math.max(start.y - hit.getLocation().y, 0.0);
        }
    }
}
