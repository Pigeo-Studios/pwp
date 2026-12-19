package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Locale;
import java.util.Random;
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
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.flight.BatteryModel;
import ru.lavafrai.uncomplicatedfpv.entity.flight.OsdFormat;

/**
 * OSD FPV-дрона в духе настоящих очков (Betaflight + ELRS): белые глифы с чёрной обводкой прямо на видео, без
 * подложек; по углам — связь (LQ, dBm), батарея (общее и на банку), газ, ток, расход в мА·ч, полётный таймер; сбоку —
 * скорость и высота с вариометром; снизу — стрелка и дистанция «домой» (к оператору) и координаты; сверху — режим и
 * лента компаса; в центре — перекрестие, авиагоризонт и боковые шкалы. «ARMED» при взлёте, мигающие предупреждения.
 * На слабом сигнале строки дрожат, как аналоговое видео.
 *
 * <p>Строки OSD — как в прошивке полётного контроллера (латиница, без перевода): это часть картинки с камеры, не
 * интерфейс игры. Тексты собираются раз в тик ({@link Lines}), горизонт и шкалы — покадрово по интерполяции.</p>
 */
public final class FpvTelemetryHudRenderer {
    @NotNull
    public static final FpvTelemetryHudRenderer INSTANCE = new FpvTelemetryHudRenderer();

    private static final int FRAME_TEXTURE_WIDTH = 1920;
    private static final int FRAME_TEXTURE_HEIGHT = 1080;

    /** Белый OSD (MAX7456/AT7456 — белый с чёрной каймой). */
    private static final int OSD_COLOR = 0xFFF4F4F0;

    private static final int OUTLINE_COLOR = 0xE0000000;

    /** Сигнал ниже — строки начинают дрожать. */
    private static final double JITTER_QUALITY = 0.45;

    /** Сколько тиков после взлёта горит «ARMED». */
    private static final int ARMED_TICKS = 30;

    private static final Lines LINES = new Lines();
    private static final Random JITTER = new Random();

    /** Сдвиг строк этого кадра (дрожание аналогового видео). */
    private static double jitterAmount;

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
        double quality = context.getSignalQuality();
        LINES.refresh(context, drone, partialTick, quality);
        jitterAmount = Mth.clamp((JITTER_QUALITY - quality) / JITTER_QUALITY, 0.0, 1.0);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        SafeArea area = safeArea(screenWidth, screenHeight);
        int cx = screenWidth / 2;
        int cy = screenHeight / 2;
        drawCorners(graphics, font, area);
        drawCompass(graphics, font, cx, area.top + 12, drone.getYaw(partialTick));
        drawHorizon(graphics, cx, cy, drone, partialTick);
        drawSidebars(graphics, cx, cy);
        drawCrosshair(graphics, cx, cy);
        drawWarnings(graphics, font, cx, cy - 28, drone.level().getGameTime());
        RenderSystem.disableBlend();
    }

    public void renderSignalLost(@NotNull GuiGraphics graphics, int screenWidth, int screenHeight) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Font font = Minecraft.getInstance().font;
        String text =
                Component.translatable("hud.uncomplicatedfpv.fpv.signal_lost").getString();
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.scale(2.4F, 2.4F, 1.0F);
        int x = Math.round(screenWidth / 2.4F / 2.0F - font.width(text) / 2.0F);
        int y = Math.round(screenHeight / 2.4F * 0.36F);
        outlined(graphics, font, text, x, y, OSD_COLOR);
        pose.popPose();
        RenderSystem.disableBlend();
    }

    // ---- раскладка ----

    private static void drawCorners(GuiGraphics graphics, Font font, SafeArea a) {
        int lineH = 10;
        // Верх: связь слева, режим по центру, батарея справа
        osd(graphics, font, LINES.lq, a.left, a.top);
        osd(graphics, font, LINES.rssi, a.left, a.top + lineH);
        osdCentered(graphics, font, LINES.mode, a.centerX, a.top);
        osdRight(graphics, font, LINES.volts, a.right, a.top);
        osdRight(graphics, font, LINES.cell, a.right, a.top + lineH);
        // Середина: скорость слева, высота и варио справа
        osd(graphics, font, LINES.speed, a.left, a.centerY - 4);
        osdRight(graphics, font, LINES.altitude, a.right, a.centerY - 4);
        osdRight(graphics, font, LINES.vario, a.right, a.centerY + 6);
        // Низ: газ/ток/расход слева, дом и координаты по центру, таймер справа
        osd(graphics, font, LINES.throttle, a.left, a.bottom - 2 * lineH);
        osd(graphics, font, LINES.amps, a.left, a.bottom - lineH);
        osd(graphics, font, LINES.mah, a.left, a.bottom);
        osdCentered(graphics, font, LINES.home, a.centerX, a.bottom - lineH);
        osdCentered(graphics, font, LINES.coords, a.centerX, a.bottom);
        osdRight(graphics, font, LINES.flyTime, a.right, a.bottom);
    }

    /** Лента компаса: деления каждые 15°, подписи сторон света, курс числом под кареткой. */
    private static void drawCompass(GuiGraphics graphics, Font font, int cx, int y, float yaw) {
        double heading = Mth.positiveModulo(yaw + 180.0F, 360.0F);
        int halfWidth = 54;
        double pxPerDeg = 1.2;
        int first = (int) Math.floor((heading - halfWidth / pxPerDeg) / 15.0) * 15;
        int last = (int) Math.ceil((heading + halfWidth / pxPerDeg) / 15.0) * 15;
        for (int deg = first; deg <= last; deg += 15) {
            int x = cx + (int) Math.round((deg - heading) * pxPerDeg);
            if (Math.abs(x - cx) > halfWidth) continue;
            String label = OsdFormat.compassLabel(deg);
            if (label != null) {
                osdCentered(graphics, font, label, x, y + 2);
            } else {
                outlinedRect(graphics, x, y + 5, x + 1, y + (deg % 45 == 0 ? 9 : 7));
            }
        }
        outlinedRect(graphics, cx, y + 11, cx + 1, y + 14);
        osdCentered(graphics, font, LINES.heading, cx, y + 16);
    }

    /** Авиагоризонт: пунктир, наклонённый по крену и сдвинутый по тангажу (как AHI в Betaflight). */
    private static void drawHorizon(GuiGraphics graphics, int cx, int cy, AddonDroneEntity drone, float partialTick) {
        PoseStack pose = graphics.pose();
        float roll = drone.getRoll(partialTick);
        int pitchOffset = Math.round(Mth.clamp(-drone.getBodyPitch(partialTick) * 1.4F, -48.0F, 48.0F));
        pose.pushPose();
        pose.translate(cx, cy + pitchOffset, 0.0);
        pose.mulPose(Axis.ZP.rotationDegrees(-roll));
        for (int i = -4; i <= 4; i++) {
            if (i == 0) continue; // середина — под перекрестием
            int x = i * 12;
            outlinedRect(graphics, x - 4, 0, x + 4, 1);
        }
        pose.popPose();
    }

    /** Боковые шкалы по обе стороны от центра: деления, средняя длиннее. */
    private static void drawSidebars(GuiGraphics graphics, int cx, int cy) {
        for (int side = -1; side <= 1; side += 2) {
            int x = cx + side * 74;
            for (int i = -3; i <= 3; i++) {
                int y = cy + i * 12;
                int len = i == 0 ? 6 : 3;
                int x0 = side < 0 ? x - len : x;
                outlinedRect(graphics, x0, y, x0 + len, y + 1);
            }
        }
    }

    /** Перекрестие «-+-». */
    private static void drawCrosshair(GuiGraphics graphics, int cx, int cy) {
        outlinedRect(graphics, cx - 9, cy, cx - 3, cy + 1);
        outlinedRect(graphics, cx + 3, cy, cx + 9, cy + 1);
        outlinedRect(graphics, cx, cy - 3, cx + 1, cy + 4);
        outlinedRect(graphics, cx - 3, cy, cx + 4, cy + 1);
    }

    /** Центр: «ARMED» после взлёта, дальше — главное предупреждение, мигает 2 раза в секунду. */
    private static void drawWarnings(GuiGraphics graphics, Font font, int cx, int y, long gameTime) {
        if (LINES.armedTicks < ARMED_TICKS) {
            osdCentered(graphics, font, "ARMED", cx, y);
            return;
        }
        if (LINES.warning == null || (gameTime / 5) % 2 == 0) return;
        osdCentered(graphics, font, LINES.warning, cx, y);
    }

    // ---- рисование глифов ----

    private static void osd(GuiGraphics graphics, Font font, String text, int x, int y) {
        outlined(graphics, font, text, x + jitter(), y, OSD_COLOR);
    }

    private static void osdRight(GuiGraphics graphics, Font font, String text, int right, int y) {
        osd(graphics, font, text, right - font.width(text), y);
    }

    private static void osdCentered(GuiGraphics graphics, Font font, String text, int cx, int y) {
        osd(graphics, font, text, cx - font.width(text) / 2, y);
    }

    /** Строка с чёрной каймой в 1 пиксель (как шрифт OSD-чипа). */
    private static void outlined(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        graphics.drawString(font, text, x - 1, y, OUTLINE_COLOR, false);
        graphics.drawString(font, text, x + 1, y, OUTLINE_COLOR, false);
        graphics.drawString(font, text, x, y - 1, OUTLINE_COLOR, false);
        graphics.drawString(font, text, x, y + 1, OUTLINE_COLOR, false);
        graphics.drawString(font, text, x, y, color, false);
    }

    private static void outlinedRect(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        graphics.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, OUTLINE_COLOR);
        graphics.fill(x0, y0, x1, y1, OSD_COLOR);
    }

    /** Сдвиг строки по горизонтали на слабом сигнале: чем хуже связь, тем чаще и сильнее. */
    private static int jitter() {
        if (jitterAmount <= 0.0 || JITTER.nextDouble() > jitterAmount * 0.6) return 0;
        int max = 1 + (int) Math.round(jitterAmount * 3.0);
        return JITTER.nextInt(max * 2 + 1) - max;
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

    /** Строки OSD, пересобираемые раз в тик (или при смене дрона). */
    private static final class Lines {
        private long tick = Long.MIN_VALUE;
        private int droneId = -1;
        private long armedAt;

        double usedAh;
        double ampsNow;
        long armedTicks;
        String lq = "";
        String rssi = "";
        String mode = "ACRO";
        String volts = "";
        String cell = "";
        String speed = "";
        String altitude = "";
        String vario = "";
        String throttle = "";
        String amps = "";
        String mah = "";
        String home = "";
        String coords = "";
        String flyTime = "";
        String heading = "";
        String warning;

        void refresh(DroneOverlayContext context, AddonDroneEntity drone, float partialTick, double quality) {
            long now = drone.level().getGameTime();
            if (now == tick && drone.getId() == droneId) return;
            // Расход за полёт копится по тикам; новый дрон — новый «взлёт» (ARMED, таймер и мА·ч с нуля)
            if (drone.getId() != droneId) {
                usedAh = 0.0;
                armedAt = now;
            } else if (tick != Long.MIN_VALUE) {
                long dt = Math.max(0L, Math.min(now - tick, 20L));
                usedAh += BatteryModel.ampHoursPerTick(ampsNow) * dt;
            }
            tick = now;
            droneId = drone.getId();
            armedTicks = now - armedAt;

            int lqValue = OsdFormat.linkQuality(quality);
            lq = String.format(Locale.ROOT, "LQ %3d", lqValue);
            rssi = OsdFormat.rssiDbm(quality) + "dBm" + (drone.isViaRelay() ? " RLY" : "");

            float power = SbwVehicleCompat.getPower(drone);
            double throttleValue = BatteryModel.throttle(power);
            int maxEnergy = SbwVehicleCompat.getMaxEnergy(drone);
            double energy = maxEnergy > 0 ? (double) SbwVehicleCompat.getEnergy(drone) / maxEnergy : 1.0;
            double v = BatteryModel.volts(energy, throttleValue);
            volts = String.format(Locale.ROOT, "%.1fV", v);
            cell = String.format(Locale.ROOT, "%.2fV", v / 4.0);
            ampsNow = BatteryModel.amps(power, drone.getDeltaMovement().length());
            throttle = String.format(Locale.ROOT, "THR %3d", Math.round(throttleValue * 100.0));
            amps = String.format(Locale.ROOT, "%.1fA", ampsNow);
            mah = String.format(Locale.ROOT, "%dmAh", Math.round(usedAh * 1000.0));

            speed = Math.round(drone.getDeltaMovement().length() * 72.0) + "KMH";
            altitude = String.format(Locale.ROOT, "%.1fM", radioAltitudeMeters(drone));
            double climb = drone.getDeltaMovement().y * 20.0;
            vario = (climb > 0.2 ? "↑" : (climb < -0.2 ? "↓" : " "))
                    + String.format(Locale.ROOT, "%.1f", Math.abs(climb));

            float yaw = drone.getYaw(partialTick);
            heading = String.format(Locale.ROOT, "%03d", OsdFormat.heading(yaw));
            Vec3 operator = context.getPlayer().getEyePosition();
            double dx = operator.x - drone.getX();
            double dz = operator.z - drone.getZ();
            home = "⌂" + OsdFormat.homeArrow(yaw, dx, dz) + " " + Math.round(context.getDistanceFromOperator()) + "M";
            coords = String.format(Locale.ROOT, "X%d Z%d", Mth.floor(drone.getX()), Mth.floor(drone.getZ()));
            flyTime = "FLY " + OsdFormat.timer(armedTicks);

            boolean lowBattery = maxEnergy > 0 && energy < BatteryModel.LOW_FRACTION;
            if (energy < 0.08 && maxEnergy > 0) warning = "LAND NOW";
            else if (lqValue < 40) warning = "LQ CRITICAL";
            else if (lowBattery) warning = "LOW BATTERY";
            else if (lqValue < 70) warning = "RSSI LOW";
            else warning = null;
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
