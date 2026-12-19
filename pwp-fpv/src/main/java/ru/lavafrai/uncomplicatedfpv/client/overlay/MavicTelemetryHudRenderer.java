package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.DroneSignalRules;

public final class MavicTelemetryHudRenderer {
    @NotNull
    public static final MavicTelemetryHudRenderer INSTANCE = new MavicTelemetryHudRenderer();

    private static final int TEXT_COLOR = -1511952;
    private static final int DIM_TEXT_COLOR = -6641490;
    private static final int PANEL_COLOR = -1710812906;
    private static final int PANEL_SOFT_COLOR = 1711739158;
    private static final int BORDER_COLOR = 1428568900;
    private static final int GREEN = -16726422;
    private static final int ORANGE = -29654;
    private static final int RED = -44729;
    private static final long DROP_HINT_DURATION_MS = 2200L;
    private static final int DROP_HINT_PANEL_WIDTH = 118;
    private static final int DROP_HINT_PANEL_HEIGHT = 156;
    private static final int DROP_HINT_ICON_SIZE = 48;
    private static final int DROP_HINT_ICON_TEXTURE_SIZE = 96;
    private static final long DROP_HINT_FADE_MS = 160L;
    private static long dropHintUntilMs;

    @NotNull
    private static MavicTelemetryHudRenderer.DropHintState dropHintState = MavicTelemetryHudRenderer.DropHintState.OFF;

    private MavicTelemetryHudRenderer() {}

    public final void showDropHint() {
        long now = System.currentTimeMillis();
        dropHintState = dropHintState.next();
        dropHintUntilMs = now + 2200L;
    }

    public final void render(
            @NotNull GuiGraphics graphics, int screenWidth, int screenHeight, @NotNull DroneOverlayContext context) {
        if (screenWidth > 0 && screenHeight > 0) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            Font font = Minecraft.getInstance().font;
            AddonDroneEntity drone = context.getDrone();
            MavicTelemetryHudRenderer.SafeArea safe = this.safeArea(screenWidth, screenHeight);
            this.drawTopBar(graphics, font, safe, context);
            this.drawZoomShelf(graphics, font, safe);
            this.drawDropHint(graphics, font, screenWidth, screenHeight);
            this.drawBottomTelemetry(graphics, font, safe, drone, context);
            this.drawHomeIndicator(graphics, font, safe, context);
            this.drawWarningBanner(graphics, font, safe, context);
            RenderSystem.disableBlend();
        }
    }

    private final void drawTopBar(
            GuiGraphics graphics, Font font, MavicTelemetryHudRenderer.SafeArea safe, DroneOverlayContext context) {
        int topHeight = 26;
        graphics.fill(safe.getLeft(), safe.getTop(), safe.getRight(), safe.getTop() + topHeight, -1710812906);
        graphics.fill(
                safe.getLeft(), safe.getTop() + topHeight, safe.getRight(), safe.getTop() + topHeight + 1, 1428568900);
        String flightState = this.text(
                context.getDrone().onGround()
                        ? "hud.uncomplicatedfpv.mavic.state.on_ground"
                        : "hud.uncomplicatedfpv.mavic.state.in_flight");
        int textY = safe.getTop() + (topHeight - font.lineHeight) / 2 + 2;
        int modeCellLeft = safe.getLeft() + 8;
        int modeCellRight = safe.getLeft() + 118;
        int stateCellLeft = modeCellRight + 1;
        int stateCellRight = stateCellLeft + 156;
        this.drawCenteredCellText(
                graphics,
                font,
                this.text("hud.uncomplicatedfpv.mavic.mode"),
                modeCellLeft,
                modeCellRight,
                textY,
                -1511952);
        graphics.fill(modeCellRight, safe.getTop() + 5, modeCellRight + 1, safe.getTop() + 21, 1428568900);
        this.drawCenteredCellText(graphics, font, flightState, stateCellLeft, stateCellRight, textY, -1511952);
        int rightY = safe.getTop() + 4;
        int dotsX = safe.getRight() - 30;
        int statusCenterY = safe.getTop() + topHeight / 2;
        this.drawStatusDots(graphics, dotsX, statusCenterY);
        int signal = this.signalPercent(context);
        int signalX = dotsX - 44;
        this.drawSignalIcon(graphics, signalX, statusCenterY - 8, signal);
        // PWP: связь через ретранслятор своей команды — «RLY» вместо «RC»
        String link = context.getDrone().isViaRelay()
                ? this.text("hud.uncomplicatedfpv.mavic.relay")
                : this.text("hud.uncomplicatedfpv.mavic.radio_control");
        int linkX = Math.min(signalX - 17, signalX - 4 - font.width(link));
        graphics.drawString(font, link, linkX, textY, -6641490, false);
        // PWP: как в DJI Fly — реальный заряд и оставшееся время полёта (было: заряд всегда 67 % и настенные часы)
        BATTERY.update(context.getDrone());
        String time = BATTERY.remainingText();
        int timeX = Math.min(signalX - 20, linkX - 4) - font.width(time);
        graphics.drawString(font, time, timeX, textY, BATTERY.percent <= 20 ? RED : TEXT_COLOR, false);
        int batteryX = timeX - 20;
        this.drawBatteryCircle(graphics, font, batteryX, statusCenterY, BATTERY.percent);
    }

    private final void drawBottomTelemetry(
            GuiGraphics graphics,
            Font font,
            MavicTelemetryHudRenderer.SafeArea safe,
            AddonDroneEntity drone,
            DroneOverlayContext context) {
        int bottomHeight = 31;
        int y = safe.getBottom() - bottomHeight;
        graphics.fill(safe.getLeft(), y, safe.getRight(), safe.getBottom(), 1711739158);
        graphics.fill(safe.getLeft(), y - 1, safe.getRight(), y, 1428568900);
        Vec3 motion = drone.getDeltaMovement();
        double speedMs = Math.sqrt(motion.x * motion.x + motion.z * motion.z) * 20.0;
        double verticalMs = motion.y * 20.0;
        double radioAltitude = this.radioAltitudeMeters(drone);
        double distance = context.getDistanceFromOperator();
        this.drawMetric(
                graphics,
                font,
                this.text("hud.uncomplicatedfpv.mavic.hspeed", this.format1(speedMs)),
                this.text("hud.uncomplicatedfpv.unit.meters_per_second"),
                safe.getLeft() + 18,
                y + 4);
        this.drawMetric(
                graphics,
                font,
                this.text("hud.uncomplicatedfpv.mavic.vspeed", this.format1(verticalMs)),
                this.text("hud.uncomplicatedfpv.unit.meters_per_second"),
                safe.getLeft() + 94,
                y + 4);
        Object[] centerText = new Object[] {this.format1(radioAltitude)};
        this.drawMetric(
                graphics,
                font,
                this.text("hud.uncomplicatedfpv.mavic.altitude", centerText),
                this.text("hud.uncomplicatedfpv.unit.meters"),
                safe.getLeft() + 18,
                y + 17);
        centerText = new Object[] {(int) Math.round(distance)};
        this.drawMetric(
                graphics,
                font,
                this.text("hud.uncomplicatedfpv.mavic.distance", centerText),
                this.text("hud.uncomplicatedfpv.unit.meters"),
                safe.getLeft() + 94,
                y + 17);
        String centerTextx = this.text("hud.uncomplicatedfpv.mavic.video_mode");
        graphics.drawString(font, centerTextx, safe.getCenterX() - font.width(centerTextx) / 2, y + 5, -1511952, false);
        String subText = this.text("hud.uncomplicatedfpv.mavic.camera_exposure");
        graphics.drawString(font, subText, safe.getCenterX() - font.width(subText) / 2, y + 18, -6641490, false);
    }

    /**
     * PWP: индикатор положения DJI — круг «нос вверх»: в центре дрон, «H» — где оператор (точка взлёта) и как далеко
     * (край круга — 200 м и дальше), «N» — север.
     */
    private void drawHomeIndicator(GuiGraphics graphics, Font font, SafeArea safe, DroneOverlayContext context) {
        int radius = 22;
        int cx = safe.getRight() - radius - 10;
        int cy = safe.getBottom() - 31 - radius - 10;
        graphics.fill(cx - radius - 3, cy - radius - 3, cx + radius + 4, cy + radius + 4, PANEL_SOFT_COLOR);
        for (int i = 0; i < 64; i++) {
            double a = Math.PI * 2.0 * i / 64.0;
            int x = cx + (int) Math.round(Math.cos(a) * radius);
            int y = cy + (int) Math.round(Math.sin(a) * radius);
            graphics.fill(x, y, x + 1, y + 1, i % 16 == 0 ? TEXT_COLOR : DIM_TEXT_COLOR);
        }
        AddonDroneEntity drone = context.getDrone();
        float yaw = drone.getYaw(1.0F);
        // Север: в координатах Minecraft это −Z (yaw 180)
        double north = Math.toRadians(ru.lavafrai.uncomplicatedfpv.entity.flight.OsdFormat.wrapDegrees(180.0 - yaw));
        int nx = cx + (int) Math.round(Math.sin(north) * (radius - 1));
        int ny = cy - (int) Math.round(Math.cos(north) * (radius - 1));
        graphics.drawString(font, "N", nx - font.width("N") / 2, ny - 4, ORANGE, false);
        // Дом — оператор (его глаза: позиция оператора клиенту не приходит)
        Vec3 operator = context.getPlayer().getEyePosition();
        double dx = operator.x - drone.getX();
        double dz = operator.z - drone.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double rel = Math.toRadians(ru.lavafrai.uncomplicatedfpv.entity.flight.OsdFormat.wrapDegrees(
                Math.toDegrees(Math.atan2(-dx, dz)) - yaw));
        double r = Math.min(radius - 4, dist / 200.0 * (radius - 4));
        int hx = cx + (int) Math.round(Math.sin(rel) * r);
        int hy = cy - (int) Math.round(Math.cos(rel) * r);
        graphics.fill(hx - 4, hy - 5, hx + 4, hy + 4, GREEN);
        graphics.drawString(font, "H", hx - font.width("H") / 2 + 1, hy - 4, 0xFF0B1A0B, false);
        // Дрон — стрелка носом вверх
        for (int i = 0; i < 5; i++) graphics.fill(cx - i, cy - 4 + i * 2, cx + i + 1, cy - 2 + i * 2, TEXT_COLOR);
    }

    /** PWP: плашка-предупреждение DJI под верхней строкой: слабый сигнал, низкий заряд. */
    private void drawWarningBanner(GuiGraphics graphics, Font font, SafeArea safe, DroneOverlayContext context) {
        int signal = this.signalPercent(context);
        String key;
        int color;
        if (signal <= 20) {
            key = "hud.uncomplicatedfpv.mavic.warn.signal_critical";
            color = 0xD8C62828;
        } else if (BATTERY.percent <= 20) {
            key = "hud.uncomplicatedfpv.mavic.warn.battery_low";
            color = 0xD8C62828;
        } else if (signal <= 45) {
            key = "hud.uncomplicatedfpv.mavic.warn.signal_weak";
            color = 0xD8D9822B;
        } else {
            return;
        }
        String text = this.text(key);
        int w = font.width(text) + 16;
        int x = safe.getCenterX() - w / 2;
        int y = safe.getTop() + 32;
        graphics.fill(x, y, x + w, y + 14, color);
        graphics.drawString(font, text, x + 8, y + 3, 0xFFFFFFFF, false);
    }

    private static final BatteryState BATTERY = new BatteryState();

    /** Заряд и оставшееся время полёта по скорости разряда (сглаженной), как «время до посадки» в DJI Fly. */
    private static final class BatteryState {
        int droneId = -1;
        long lastTick = Long.MIN_VALUE;
        double lastEnergy = -1.0;
        double drainPerSecond;
        double fraction = 1.0;
        int percent = 100;

        void update(AddonDroneEntity drone) {
            long now = drone.level().getGameTime();
            if (drone.getId() == droneId && now == lastTick) return;
            int max = ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat.getMaxEnergy(drone);
            double energy = ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat.getEnergy(drone);
            fraction = max > 0 ? Mth.clamp(energy / max, 0.0, 1.0) : 1.0;
            percent = (int) Math.round(fraction * 100.0);
            if (drone.getId() != droneId || lastEnergy < 0.0) {
                drainPerSecond = 0.0;
            } else if (now > lastTick) {
                double rate = (lastEnergy - energy) / ((now - lastTick) / 20.0);
                if (rate >= 0.0) drainPerSecond += (rate - drainPerSecond) * 0.05;
            }
            droneId = drone.getId();
            lastTick = now;
            lastEnergy = energy;
        }

        String remainingText() {
            if (drainPerSecond <= 1.0E-6) return "--:--";
            long seconds = Math.min(5999L, Math.round(lastEnergy / drainPerSecond));
            return String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L);
        }
    }

    private final void drawMetric(GuiGraphics graphics, Font font, String value, String unit, int x, int y) {
        graphics.drawString(font, value, x, y, -1511952, false);
        graphics.drawString(font, unit, x + font.width(value) + 3, y, -6641490, false);
    }

    private final void drawDropHint(GuiGraphics graphics, Font font, int screenWidth, int screenHeight) {
        long now = System.currentTimeMillis();
        if (now < dropHintUntilMs) {
            float alpha = this.dropHintAlpha(now);
            int panelWidth = Math.max(Math.min(118, (int) Math.round(screenWidth * 0.42F)), 92);
            int panelHeight = Math.max(Math.min(156, (int) Math.round(screenHeight * 0.42F)), 124);
            int left = (screenWidth - panelWidth) / 2;
            int top = (screenHeight - panelHeight) / 2;
            int right = left + panelWidth;
            int bottom = top + panelHeight;
            MavicTelemetryHudRenderer.DropHintState state = dropHintState;
            graphics.fill(left, top, right, bottom, this.withAlpha(-1710812906, alpha));
            graphics.fill(left, top, right, top + 1, this.withAlpha(1428568900, alpha));
            graphics.fill(left, bottom - 1, right, bottom, this.withAlpha(1428568900, alpha));
            graphics.fill(left, top, left + 1, bottom, this.withAlpha(1428568900, alpha));
            graphics.fill(right - 1, top, right, bottom, this.withAlpha(1428568900, alpha));
            int iconSize = Math.min(48, panelWidth - 30);
            int iconX = left + (panelWidth - iconSize) / 2;
            int iconY = top + 18;
            graphics.setColor(1.0F, 1.0F, 1.0F, 0.92F * alpha);
            graphics.blit(state.getIcon(), iconX, iconY, iconSize, iconSize, 0.0F, 0.0F, 96, 96, 96, 96);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            int titleY = top + 80;
            this.drawCenteredCellText(
                    graphics,
                    font,
                    this.text("hud.uncomplicatedfpv.mavic.bottom_light.top"),
                    left,
                    right,
                    titleY,
                    this.withAlpha(-6641490, alpha));
            this.drawCenteredCellText(
                    graphics,
                    font,
                    this.text("hud.uncomplicatedfpv.mavic.bottom_light.bottom"),
                    left,
                    right,
                    titleY + 13,
                    this.withAlpha(-1511952, alpha));
            this.drawCenteredCellText(
                    graphics,
                    font,
                    this.text(state.getTranslationKey()),
                    left,
                    right,
                    bottom - 25,
                    this.withAlpha(state.getColor(), alpha));
        }
    }

    private final float dropHintAlpha(long now) {
        long fadeDuration = Math.min(160L, 1100L);
        float fadeOut = Mth.clamp((float) (dropHintUntilMs - now) / (float) fadeDuration, 0.0F, 1.0F);
        return fadeOut * fadeOut * (3.0F - 2.0F * fadeOut);
    }

    private final int withAlpha(int color, float alpha) {
        int sourceAlpha = color >>> 24;
        int targetAlpha = Mth.clamp((int) Math.round(sourceAlpha * alpha), 0, 255);
        return color & 16777215 | targetAlpha << 24;
    }

    private final void drawZoomShelf(GuiGraphics graphics, Font font, MavicTelemetryHudRenderer.SafeArea safe) {
        int lineX = safe.getLeft() + 24;
        int topY = Math.max(safe.getCenterY() - 72, safe.getTop() + 44);
        int bottomY = Math.min(safe.getCenterY() + 72, safe.getBottom() - 52);
        if (bottomY - topY >= 58) {
            double zoom = Mth.clamp(ClientEventHandler.droneFovLerp, 1.0, 6.0);
            double progress = Mth.clamp((zoom - 1.0) / 5.0, 0.0, 1.0);
            int markerY = (int) Math.round(bottomY - (bottomY - topY) * progress);
            graphics.drawString(font, this.zoomLabel(6.0), lineX - 26, topY - 5, -1511952, false);
            graphics.drawString(font, this.zoomLabel(1.0), lineX - 26, bottomY - 5, -1511952, false);
            graphics.fill(lineX - 1, topY, lineX + 1, bottomY + 1, -1511952);
            graphics.fill(lineX - 7, topY, lineX + 8, topY + 1, -1511952);
            graphics.fill(lineX - 7, bottomY, lineX + 8, bottomY + 1, -1511952);
            graphics.fill(lineX - 5, (topY + bottomY) / 2, lineX + 6, (topY + bottomY) / 2 + 1, -1511952);
            graphics.fill(lineX + 3, markerY, lineX + 14, markerY + 1, -1511952);
            this.drawLeftChevron(graphics, lineX + 18, markerY);
            String label = this.zoomLabel(zoom);
            graphics.drawString(font, label, lineX + 25, markerY - 4, -1511952, false);
        }
    }

    private final void drawLeftChevron(GuiGraphics graphics, int tipX, int centerY) {
        for (int i = 0; i < 6; i++) {
            graphics.fill(tipX - i, centerY - i, tipX - i + 1, centerY - i + 1, -1511952);
            graphics.fill(tipX - i, centerY + i, tipX - i + 1, centerY + i + 1, -1511952);
        }
    }

    private final void drawCenteredCellText(
            GuiGraphics graphics, Font font, String text, int cellLeft, int cellRight, int y, int color) {
        graphics.drawString(font, text, cellLeft + (cellRight - cellLeft - font.width(text)) / 2, y, color, false);
    }

    private final void drawStatusDots(GuiGraphics graphics, int x, int y) {
        for (int i = 0; i < 3; i++) {
            graphics.fill(x + i * 5, y, x + i * 5 + 2, y + 2, -6641490);
        }
    }

    private final void drawSignalIcon(GuiGraphics graphics, int x, int y, int signal) {
        int filledBars = Mth.clamp((signal + 19) / 20, 0, 5);

        for (int bar = 0; bar < 5; bar++) {
            int height = 3 + bar * 2;
            int color = bar < filledBars ? this.signalColor(signal) : 1716805219;
            graphics.fill(x + bar * 4, y + 12 - height, x + bar * 4 + 2, y + 12, color);
        }
    }

    private final void drawBatteryCircle(GuiGraphics graphics, Font font, int centerX, int centerY, int percent) {
        int clamped = Mth.clamp(percent, 0, 100);
        int segments = 96;
        int filled = (int) Math.round(segments * clamped / 100.0);
        double ringRadius = 10.0;

        for (int i = 0; i < segments; i++) {
            double angle = Math.toRadians(-90.0 + i * 360.0 / segments);
            int segmentPercent = i * 100 / segments;
            int segmentColor = i < filled ? this.batteryRingColor(segmentPercent) : 1714962499;
            int x = centerX + (int) Math.round(Math.cos(angle) * ringRadius);
            int y = centerY + (int) Math.round(Math.sin(angle) * ringRadius);
            graphics.fill(x - 1, y - 1, x + 1, y + 1, segmentColor);
        }

        String text = String.valueOf(clamped);
        PoseStack pose = graphics.pose();
        float textScale = 0.8F;
        pose.pushPose();
        pose.translate((double) centerX, (double) centerY, 0.0);
        pose.scale(textScale, textScale, 1.0F);
        graphics.drawString(font, text, -font.width(text) / 2, -font.lineHeight / 2, this.batteryColor(clamped), false);
        pose.popPose();
    }

    private final int batteryRingColor(int percent) {
        return percent < 10 ? -44729 : (percent < 20 ? -29654 : -16726422);
    }

    private final int signalPercent(DroneOverlayContext context) {
        return DroneSignalRules.INSTANCE.signalPercent(context.getSignalQuality());
    }

    private final int batteryColor(int percent) {
        return percent <= 20 ? -44729 : (percent <= 50 ? -29654 : -16726422);
    }

    private final int signalColor(int signal) {
        return signal <= 20 ? -44729 : (signal <= 45 ? -29654 : -1511952);
    }

    private final double radioAltitudeMeters(AddonDroneEntity drone) {
        Level level = drone.level();
        Vec3 start = drone.position();
        Vec3 end = new Vec3(start.x, level.getMinBuildHeight(), start.z);
        BlockHitResult hit = level.clip(new ClipContext(start, end, Block.COLLIDER, Fluid.NONE, drone));
        return hit.getType() == Type.MISS
                ? Math.max(start.y - level.getMinBuildHeight(), 0.0)
                : Math.max(start.y - hit.getLocation().y, 0.0);
    }

    private final String format1(double value) {
        Locale var3 = Locale.US;
        String var4 = "%.1f";
        Object[] var5 = new Object[] {value};
        String var10000 = String.format(var3, var4, Arrays.copyOf(var5, var5.length));
        return var10000;
    }

    private final String zoomLabel(double value) {
        int rounded = (int) Math.round(value);
        String var10000;
        if (Math.abs(value - rounded) < 0.05) {
            var10000 = String.valueOf(rounded);
        } else {
            Locale var6 = Locale.US;
            String var7 = "%.1f";
            Object[] var8 = new Object[] {value};
            var10000 = String.format(var6, var7, Arrays.copyOf(var8, var8.length));
        }

        String formatted = var10000;
        Object[] var5 = new Object[] {formatted};
        return this.text("hud.uncomplicatedfpv.mavic.zoom", var5);
    }

    private final String text(String key, Object... args) {
        String var10000 =
                Component.translatable(key, Arrays.copyOf(args, args.length)).getString();
        return var10000;
    }

    private final MavicTelemetryHudRenderer.SafeArea safeArea(int screenWidth, int screenHeight) {
        int horizontalInset = Math.max(8, (int) Math.round(screenWidth * 0.016F));
        int verticalInset = Math.max(4, (int) Math.round(screenHeight * 0.012F));
        return new MavicTelemetryHudRenderer.SafeArea(
                horizontalInset,
                verticalInset,
                screenWidth - horizontalInset,
                screenHeight - verticalInset,
                screenWidth / 2,
                screenHeight / 2);
    }

    private static enum DropHintState {
        OFF("textures/overlay/light_off.png", "hud.uncomplicatedfpv.mavic.bottom_light.off", -6641490),
        ON("textures/overlay/light_on.png", "hud.uncomplicatedfpv.mavic.bottom_light.on", -16726422);

        @NotNull
        private final String iconPath;

        @NotNull
        private final String translationKey;

        private final int color;

        private DropHintState(String iconPath, String translationKey, int color) {
            this.iconPath = iconPath;
            this.translationKey = translationKey;
            this.color = color;
        }

        @NotNull
        public final String getTranslationKey() {
            return this.translationKey;
        }

        public final int getColor() {
            return this.color;
        }

        @NotNull
        public final ResourceLocation getIcon() {
            return UncomplicatedFpv.Companion.id(this.iconPath);
        }

        @NotNull
        public final MavicTelemetryHudRenderer.DropHintState next() {
            return switch (this) {
                case OFF -> ON;
                case ON -> OFF;
                default -> throw new IllegalStateException();
            };
        }
    }

    private static final class SafeArea {
        private final int left;
        private final int top;
        private final int right;
        private final int bottom;
        private final int centerX;
        private final int centerY;

        public SafeArea(int left, int top, int right, int bottom, int centerX, int centerY) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.centerX = centerX;
            this.centerY = centerY;
        }

        public final int getLeft() {
            return this.left;
        }

        public final int getTop() {
            return this.top;
        }

        public final int getRight() {
            return this.right;
        }

        public final int getBottom() {
            return this.bottom;
        }

        public final int getCenterX() {
            return this.centerX;
        }

        public final int getCenterY() {
            return this.centerY;
        }

        public final int component1() {
            return this.left;
        }

        public final int component2() {
            return this.top;
        }

        public final int component3() {
            return this.right;
        }

        public final int component4() {
            return this.bottom;
        }

        public final int component5() {
            return this.centerX;
        }

        public final int component6() {
            return this.centerY;
        }

        @NotNull
        public final MavicTelemetryHudRenderer.SafeArea copy(
                int left, int top, int right, int bottom, int centerX, int centerY) {
            return new MavicTelemetryHudRenderer.SafeArea(left, top, right, bottom, centerX, centerY);
        }

        @NotNull
        @Override
        public String toString() {
            return "SafeArea(left="
                    + this.left
                    + ", top="
                    + this.top
                    + ", right="
                    + this.right
                    + ", bottom="
                    + this.bottom
                    + ", centerX="
                    + this.centerX
                    + ", centerY="
                    + this.centerY
                    + ")";
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(this.left);
            result = result * 31 + Integer.hashCode(this.top);
            result = result * 31 + Integer.hashCode(this.right);
            result = result * 31 + Integer.hashCode(this.bottom);
            result = result * 31 + Integer.hashCode(this.centerX);
            return result * 31 + Integer.hashCode(this.centerY);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof MavicTelemetryHudRenderer.SafeArea var2)) {
                return false;
            } else if (this.left != var2.left) {
                return false;
            } else if (this.top != var2.top) {
                return false;
            } else if (this.right != var2.right) {
                return false;
            } else if (this.bottom != var2.bottom) {
                return false;
            } else {
                return this.centerX != var2.centerX ? false : this.centerY == var2.centerY;
            }
        }
    }
}
