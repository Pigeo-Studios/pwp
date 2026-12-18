package ru.lavafrai.uncomplicatedfpv.client.screen;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Button.OnPress;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.network.LaunchShahedPacket;
import ru.lavafrai.uncomplicatedfpv.network.ModNetworking;

@OnlyIn(Dist.CLIENT)
public final class RadioScreen extends Screen {
    @NotNull
    public static final RadioScreen.Companion Companion = new RadioScreen.Companion();

    private final int shahedEntityId;
    private final int initialX;
    private final int initialY;
    private final int initialZ;
    private final int droneX;
    private final int droneY;
    private final int droneZ;
    private EditBox xField;
    private EditBox yField;
    private EditBox zField;
    private EditBox speedField;
    private EditBox altitudeField;
    private Button evasiveButton;
    private boolean evasiveMode;
    private static final int GUI_WIDTH = 240;
    private static final int GUI_HEIGHT = 250;
    private static final int COL_BACKGROUND = -183496688;
    private static final int COL_BORDER = -12566464;
    private static final int COL_TEXT_HEADER = -1;
    private static final int COL_TEXT_LABEL = -5592406;
    private static final int COL_TEXT_VALUE = -11141291;
    private static final int COL_ACCENT = -13421773;
    private static final int COL_ACCENT_HOVER = -11513776;

    public RadioScreen(
            int shahedEntityId, int initialX, int initialY, int initialZ, int droneX, int droneY, int droneZ) {
        super(Component.translatable("screen.uncomplicatedfpv.radio"));
        this.shahedEntityId = shahedEntityId;
        this.initialX = initialX;
        this.initialY = initialY;
        this.initialZ = initialZ;
        this.droneX = droneX;
        this.droneY = droneY;
        this.droneZ = droneZ;
    }

    @Override
    protected void init() {
        super.init();
        int guiLeft = (this.width - 240) / 2;
        int guiTop = (this.height - 250) / 2;
        int centerX = guiLeft + 120;
        int startY = guiTop + 50;
        int fieldWidth = 60;
        int fieldHeight = 16;
        int spacing = 10;
        this.xField = this.coordinateField(
                centerX - fieldWidth - spacing - fieldWidth / 2,
                startY,
                "screen.uncomplicatedfpv.radio.x",
                this.initialX);
        this.yField = this.coordinateField(
                centerX - fieldWidth / 2, startY, "screen.uncomplicatedfpv.radio.y", this.initialY);
        this.zField = this.coordinateField(
                centerX + fieldWidth / 2 + spacing, startY, "screen.uncomplicatedfpv.radio.z", this.initialZ);
        int btnY = startY + 22;
        int btnWidth = 55;
        int btnGap = 8;
        int btnStartX = centerX - (btnWidth * 3 + btnGap * 2) / 2;
        MutableComponent var10008 = Component.translatable("screen.uncomplicatedfpv.radio.player");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                btnStartX, btnY, btnWidth, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$0(this, a0)));
        int var10004 = btnStartX + btnWidth + btnGap;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.look");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, btnY, btnWidth, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$1(this, a0)));
        var10004 = btnStartX + (btnWidth + btnGap) * 2;
        Object[] labelW = new Object[] {64};
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.y_preset", labelW);
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, btnY, btnWidth, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$2(this, a0)));
        int paramY = btnY + 32;
        int labelWx = 80;
        int inputW = 40;
        int altStartX = guiLeft + 10;
        int var10002 = altStartX + labelWx;
        MutableComponent var10006 = Component.translatable("screen.uncomplicatedfpv.radio.alt");
        this.altitudeField = this.numericField(
                var10002,
                paramY,
                inputW,
                fieldHeight,
                var10006,
                String.valueOf(this.defaultAltitude()),
                this::isValidInt);
        int controlX = altStartX + labelWx + inputW + 5;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.decrease_large");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                controlX, paramY, 18, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$3(this, a0)));
        var10004 = controlX + 20;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.decrease");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, paramY, 18, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$4(this, a0)));
        var10004 = controlX + 40;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.increase");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, paramY, 18, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$5(this, a0)));
        var10004 = controlX + 60;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.increase_large");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, paramY, 18, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$6(this, a0)));
        int speedY = paramY + 30;
        var10002 = altStartX + labelWx;
        var10006 = Component.translatable("screen.uncomplicatedfpv.radio.spd");
        this.speedField = this.numericField(
                var10002,
                speedY,
                inputW,
                fieldHeight,
                var10006,
                String.valueOf(this.defaultSpeed()),
                this::isValidFloat);
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.decrease");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                controlX, speedY, 39, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$7(this, a0)));
        var10004 = controlX + 41;
        var10008 = Component.translatable("screen.uncomplicatedfpv.radio.adjust.increase");
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, speedY, 39, fieldHeight, var10008, a0 -> RadioScreen.init$lambda$8(this, a0)));
        int actionY = speedY + 35;
        this.evasiveButton = new RadioScreen.MinimalButton(
                guiLeft + 20, actionY, 200, 18, this.evasiveButtonText(), a0 -> RadioScreen.init$lambda$9(this, a0));
        Button var10001 = this.evasiveButton;
        if (this.evasiveButton == null) {
            uninitialized("evasiveButton");
            var10001 = null;
        }

        this.addRenderableWidget(var10001);
        var10004 = guiLeft + 20;
        int var10005 = guiTop + 250 - 30;
        var10008 =
                Component.translatable("screen.uncomplicatedfpv.radio.launch").withStyle(ChatFormatting.BOLD);
        this.addRenderableWidget(new RadioScreen.MinimalButton(
                var10004, var10005, 200, 20, var10008, a0 -> RadioScreen.init$lambda$10(this, a0)));
    }

    private final EditBox coordinateField(int x, int y, String labelKey, int value) {
        MutableComponent var10005 = Component.translatable(labelKey);
        return this.numericField(x, y, 60, 16, var10005, String.valueOf(value), this::isValidCoordinate);
    }

    private final EditBox numericField(
            int x, int y, int w, int h, Component label, String value, java.util.function.Predicate<String> filter) {
        EditBox var8 = new EditBox(this.font, x, y, w, h, label);
        var8.setMaxLength(10);
        var8.setValue(value);
        var8.setFilter(filter);
        var8.setTextColor(-11141291);
        var8.setBordered(true);
        this.addRenderableWidget(var8);
        return var8;
    }

    private final void adjustAltitude(int delta) {
        EditBox var10000 = this.altitudeField;
        if (this.altitudeField == null) {
            uninitialized("altitudeField");
            var10000 = null;
        }

        String var3 = var10000.getValue();
        Integer var4 = intOrNull(var3);
        int current = var4 != null ? var4 : this.defaultAltitude();
        var10000 = this.altitudeField;
        if (this.altitudeField == null) {
            uninitialized("altitudeField");
            var10000 = null;
        }

        int var10001 = current + delta;
        DoubleValue var10002 = ServerConfig.SHAHED136_MIN_ALTITUDE;
        int var6 = (int) var10002.get().doubleValue();
        DoubleValue var10003 = ServerConfig.SHAHED136_MAX_ALTITUDE;
        var10000.setValue(
                String.valueOf(Mth.clamp(var10001, var6, (int) var10003.get().doubleValue())));
    }

    private final void adjustSpeed(int delta) {
        EditBox var10000 = this.speedField;
        if (this.speedField == null) {
            uninitialized("speedField");
            var10000 = null;
        }

        String var3 = var10000.getValue();
        Float var4 = floatOrNull(var3);
        float current = var4 != null ? var4 : this.defaultSpeed();
        var10000 = this.speedField;
        if (this.speedField == null) {
            uninitialized("speedField");
            var10000 = null;
        }

        float var10001 = current + delta;
        DoubleValue var10002 = ServerConfig.SHAHED136_MIN_SPEED_KMH;
        float var6 = (float) var10002.get().doubleValue();
        DoubleValue var10003 = ServerConfig.SHAHED136_MAX_SPEED_KMH;
        var10000.setValue(String.valueOf(
                (int) Mth.clamp(var10001, var6, (float) var10003.get().doubleValue())));
    }

    private final void useLookPosition() {
        HitResult hit = this.minecraft != null && this.minecraft.player != null
                ? this.minecraft.player.pick(500.0, 0.0F, false)
                : null;
        if ((hit != null ? hit.getType() : null) == Type.BLOCK) {
            BlockPos pos = ((BlockHitResult) hit).getBlockPos();
            EditBox var10000 = this.xField;
            if (this.xField == null) {
                uninitialized("xField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf(pos.getX()));
            var10000 = this.yField;
            if (this.yField == null) {
                uninitialized("yField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf(pos.getY()));
            var10000 = this.zField;
            if (this.zField == null) {
                uninitialized("zField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf(pos.getZ()));
        }
    }

    private final void useCurrentPosition() {
        if (this.minecraft != null && this.minecraft.player != null) {
            LocalPlayer it = this.minecraft.player;
            EditBox var10000 = this.xField;
            if (this.xField == null) {
                uninitialized("xField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf((int) it.getX()));
            var10000 = this.yField;
            if (this.yField == null) {
                uninitialized("yField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf((int) it.getY()));
            var10000 = this.zField;
            if (this.zField == null) {
                uninitialized("zField");
                var10000 = null;
            }

            var10000.setValue(String.valueOf((int) it.getZ()));
        }
    }

    private final Component evasiveButtonText() {
        Component var1;
        if (this.evasiveMode) {
            MutableComponent var10000 = Component.translatable("screen.uncomplicatedfpv.radio.maneuver_on")
                    .withStyle(ChatFormatting.GREEN);
            var1 = var10000;
        } else {
            MutableComponent var2 = Component.translatable("screen.uncomplicatedfpv.radio.maneuver_off")
                    .withStyle(ChatFormatting.RED);
            var1 = var2;
        }

        return var1;
    }

    private final void toggleEvasive() {
        this.evasiveMode = !this.evasiveMode;
        Button var10000 = this.evasiveButton;
        if (this.evasiveButton == null) {
            uninitialized("evasiveButton");
            var10000 = null;
        }

        var10000.setMessage(this.evasiveButtonText());
    }

    private final void onLaunch() {
        EditBox var10001 = this.xField;
        if (this.xField == null) {
            uninitialized("xField");
            var10001 = null;
        }

        String var8 = var10001.getValue();
        int x = this.parseCoordinate(var8);
        var10001 = this.yField;
        if (this.yField == null) {
            uninitialized("yField");
            var10001 = null;
        }

        String var10 = var10001.getValue();
        int y = this.parseCoordinate(var10);
        var10001 = this.zField;
        if (this.zField == null) {
            uninitialized("zField");
            var10001 = null;
        }

        String var12 = var10001.getValue();
        int z = this.parseCoordinate(var12);
        double var10000 = this.calculateDistance();
        DoubleValue var13 = ServerConfig.SHAHED136_MAX_DISTANCE;
        if (!(var10000 > var13.get().doubleValue()) && !this.isSpeedInvalid() && !this.isAltitudeInvalid()) {
            var10001 = this.speedField;
            if (this.speedField == null) {
                uninitialized("speedField");
                var10001 = null;
            }

            String var15 = var10001.getValue();
            float var6 = this.parseFloat(var15, 180.0F);
            DoubleValue var16 = ServerConfig.SHAHED136_MIN_SPEED_KMH;
            float var17 = (float) var16.get().doubleValue();
            DoubleValue var10002 = ServerConfig.SHAHED136_MAX_SPEED_KMH;
            float speedKmh = Mth.clamp(var6, var17, (float) var10002.get().doubleValue());
            var10001 = this.altitudeField;
            if (this.altitudeField == null) {
                uninitialized("altitudeField");
                var10001 = null;
            }

            String var19 = var10001.getValue();
            float var7 = this.parseFloat(var19, 80.0F);
            DoubleValue var20 = ServerConfig.SHAHED136_MIN_ALTITUDE;
            float var21 = (float) var20.get().doubleValue();
            var10002 = ServerConfig.SHAHED136_MAX_ALTITUDE;
            float altitude = Mth.clamp(var7, var21, (float) var10002.get().doubleValue());
            ModNetworking.sendToServer(
                    new LaunchShahedPacket(this.shahedEntityId, x, y, z, speedKmh / 72.0F, altitude, this.evasiveMode));
            this.onClose();
        }
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int guiLeft = (this.width - 240) / 2;
        int guiTop = (this.height - 250) / 2;
        graphics.fill(guiLeft, guiTop, guiLeft + 240, guiTop + 250, -183496688);
        graphics.renderOutline(guiLeft, guiTop, 240, 250, -12566464);
        graphics.fill(guiLeft, guiTop, guiLeft + 240, guiTop + 24, -15395563);
        graphics.fill(guiLeft, guiTop + 24, guiLeft + 240, guiTop + 25, -12566464);
        graphics.drawCenteredString(
                this.font,
                Component.translatable("screen.uncomplicatedfpv.radio.header"),
                this.width / 2,
                guiTop + 8,
                -1);
        MutableComponent var10002 = Component.translatable("screen.uncomplicatedfpv.radio.x");
        Component var9 = var10002;
        EditBox var10003 = this.xField;
        if (this.xField == null) {
            uninitialized("xField");
            var10003 = null;
        }

        int var14 = var10003.getX();
        EditBox var10004 = this.xField;
        if (this.xField == null) {
            uninitialized("xField");
            var10004 = null;
        }

        int var15 = var14 + var10004.getWidth() / 2;
        var10004 = this.xField;
        if (this.xField == null) {
            uninitialized("xField");
            var10004 = null;
        }

        this.drawLabelCentered(graphics, var9, var15, var10004.getY() - 10);
        var10002 = Component.translatable("screen.uncomplicatedfpv.radio.y");
        Component var11 = var10002;
        var10003 = this.yField;
        if (this.yField == null) {
            uninitialized("yField");
            var10003 = null;
        }

        int var17 = var10003.getX();
        var10004 = this.yField;
        if (this.yField == null) {
            uninitialized("yField");
            var10004 = null;
        }

        int var18 = var17 + var10004.getWidth() / 2;
        var10004 = this.yField;
        if (this.yField == null) {
            uninitialized("yField");
            var10004 = null;
        }

        this.drawLabelCentered(graphics, var11, var18, var10004.getY() - 10);
        var10002 = Component.translatable("screen.uncomplicatedfpv.radio.z");
        Component var13 = var10002;
        var10003 = this.zField;
        if (this.zField == null) {
            uninitialized("zField");
            var10003 = null;
        }

        int var20 = var10003.getX();
        var10004 = this.zField;
        if (this.zField == null) {
            uninitialized("zField");
            var10004 = null;
        }

        int var21 = var20 + var10004.getWidth() / 2;
        var10004 = this.zField;
        if (this.zField == null) {
            uninitialized("zField");
            var10004 = null;
        }

        this.drawLabelCentered(graphics, var13, var21, var10004.getY() - 10);
        int paramY = guiTop + 50 + 22 + 32;
        int speedY = paramY + 30;
        graphics.drawString(
                this.font,
                Component.translatable("screen.uncomplicatedfpv.radio.alt"),
                guiLeft + 10,
                paramY + 4,
                -5592406,
                false);
        graphics.drawString(
                this.font,
                Component.translatable("screen.uncomplicatedfpv.radio.spd"),
                guiLeft + 10,
                speedY + 4,
                -5592406,
                false);
        this.drawStatus(graphics, guiTop + 250 - 60);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private final void drawStatus(GuiGraphics graphics, int y) {
        double distance = this.calculateDistance();
        DoubleValue var10000 = ServerConfig.SHAHED136_MAX_DISTANCE;
        Double maxDistance = var10000.get();
        Component var21;
        if (distance > maxDistance) {
            Object[] var8 = new Object[] {(int) maxDistance.doubleValue()};
            MutableComponent var20 = Component.translatable("screen.uncomplicatedfpv.radio.warning.too_far", var8);
            var21 = var20;
        } else if (this.isSpeedInvalid()) {
            Object[] var13 = new Object[2];
            DoubleValue var10003 = ServerConfig.SHAHED136_MIN_SPEED_KMH;
            var13[0] = (int) var10003.get().doubleValue();
            var10003 = ServerConfig.SHAHED136_MAX_SPEED_KMH;
            var13[1] = (int) var10003.get().doubleValue();
            MutableComponent var22 =
                    Component.translatable("screen.uncomplicatedfpv.radio.warning.invalid_speed", var13);
            var21 = var22;
        } else if (this.isAltitudeInvalid()) {
            Object[] var14 = new Object[2];
            DoubleValue var26 = ServerConfig.SHAHED136_MIN_ALTITUDE;
            var14[0] = (int) var26.get().doubleValue();
            var26 = ServerConfig.SHAHED136_MAX_ALTITUDE;
            var14[1] = (int) var26.get().doubleValue();
            MutableComponent var23 = Component.translatable("screen.uncomplicatedfpv.radio.warning.invalid_alt", var14);
            var21 = var23;
        } else {
            Object[] var15 = new Object[2];
            Object[] var9 = new Object[1];
            Locale var10 = Locale.ROOT;
            String var11 = "%.1f";
            Object[] var12 = new Object[] {distance};
            String var10006 = String.format(var10, var11, Arrays.copyOf(var12, var12.length));
            var9[0] = var10006;
            var15[0] = Component.translatable("screen.uncomplicatedfpv.radio.dist", var9);
            var9 = new Object[1];
            var10 = Locale.ROOT;
            var11 = "%.2f";
            var12 = new Object[] {this.calculateETA()};
            var10006 = String.format(var10, var11, Arrays.copyOf(var12, var12.length));
            var9[0] = var10006;
            var15[1] = Component.translatable("screen.uncomplicatedfpv.radio.eta", var9);
            MutableComponent var24 = Component.translatable("screen.uncomplicatedfpv.radio.status", var15);
            var21 = var24;
        }

        Component text = var21;
        int color =
                !(distance > maxDistance) && !this.isSpeedInvalid() && !this.isAltitudeInvalid() ? -5592406 : -43691;
        graphics.drawCenteredString(this.font, text, this.width / 2, y, color);
    }

    private final double calculateDistance() {
        EditBox var10001 = this.xField;
        if (this.xField == null) {
            uninitialized("xField");
            var10001 = null;
        }

        String var4 = var10001.getValue();
        int dx = this.parseCoordinate(var4) - this.droneX;
        var10001 = this.yField;
        if (this.yField == null) {
            uninitialized("yField");
            var10001 = null;
        }

        String var6 = var10001.getValue();
        int dy = this.parseCoordinate(var6) - this.droneY;
        var10001 = this.zField;
        if (this.zField == null) {
            uninitialized("zField");
            var10001 = null;
        }

        String var8 = var10001.getValue();
        int dz = this.parseCoordinate(var8) - this.droneZ;
        // PWP: в double — в int квадраты переполнялись (цель за ~46 тыс. блоков → NaN, проверка дальности проходила)
        return Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz);
    }

    private final double calculateETA() {
        EditBox var10001 = this.speedField;
        if (this.speedField == null) {
            uninitialized("speedField");
            var10001 = null;
        }

        String var2 = var10001.getValue();
        float speedBlocksPerSec = this.parseFloat(var2, 180.0F) / 72.0F * 20.0F;
        return speedBlocksPerSec <= 0.0F ? 0.0 : this.calculateDistance() / speedBlocksPerSec;
    }

    private final boolean isSpeedInvalid() {
        EditBox var10001 = this.speedField;
        if (this.speedField == null) {
            uninitialized("speedField");
            var10001 = null;
        }

        String var4 = var10001.getValue();
        float value = this.parseFloat(var4, 0.0F);
        double var10000 = value;
        DoubleValue var5 = ServerConfig.SHAHED136_MIN_SPEED_KMH;
        if (!(var10000 < var5.get().doubleValue())) {
            var10000 = value;
            DoubleValue var6 = ServerConfig.SHAHED136_MAX_SPEED_KMH;
            if (!(var10000 > var6.get().doubleValue())) {
                return false;
            }
        }

        return true;
    }

    private final boolean isAltitudeInvalid() {
        EditBox var10001 = this.altitudeField;
        if (this.altitudeField == null) {
            uninitialized("altitudeField");
            var10001 = null;
        }

        String var4 = var10001.getValue();
        float value = this.parseFloat(var4, 0.0F);
        double var10000 = value;
        DoubleValue var5 = ServerConfig.SHAHED136_MIN_ALTITUDE;
        if (!(var10000 < var5.get().doubleValue())) {
            var10000 = value;
            DoubleValue var6 = ServerConfig.SHAHED136_MAX_ALTITUDE;
            if (!(var10000 > var6.get().doubleValue())) {
                return false;
            }
        }

        return true;
    }

    private final int parseCoordinate(String value) {
        return value.length() != 0 && !Objects.equals(value, "-") ? Integer.parseInt(value) : 0;
    }

    private final float parseFloat(String value, float var2) {
        Float var10000 = floatOrNull(value);
        return var10000 != null ? var10000 : var2;
    }

    private final boolean isValidCoordinate(String text) {
        return text.length() == 0 || Objects.equals(text, "-") || intOrNull(text) != null;
    }

    private final boolean isValidInt(String text) {
        return this.isValidCoordinate(text);
    }

    private final boolean isValidFloat(String text) {
        return text.length() == 0 || Objects.equals(text, ".") || floatOrNull(text) != null;
    }

    private final int defaultAltitude() {
        DoubleValue var10001 = ServerConfig.SHAHED136_MIN_ALTITUDE;
        Object var1 = var10001.get();
        double var2 = ((Number) var1).doubleValue();
        DoubleValue var10002 = ServerConfig.SHAHED136_MAX_ALTITUDE;
        Object var3 = var10002.get();
        return (int) Mth.clamp(80.0, var2, ((Number) var3).doubleValue());
    }

    private final int defaultSpeed() {
        DoubleValue var10001 = ServerConfig.SHAHED136_MIN_SPEED_KMH;
        Object var1 = var10001.get();
        double var2 = ((Number) var1).doubleValue();
        DoubleValue var10002 = ServerConfig.SHAHED136_MAX_SPEED_KMH;
        Object var3 = var10002.get();
        return (int) Mth.clamp(180.0, var2, ((Number) var3).doubleValue());
    }

    private final void drawLabelCentered(GuiGraphics graphics, Component text, int x, int y) {
        graphics.drawCenteredString(this.font, text, x, y, -5592406);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final void init$lambda$0(RadioScreen this$0, Button it) {
        this$0.useCurrentPosition();
    }

    private static final void init$lambda$1(RadioScreen this$0, Button it) {
        this$0.useLookPosition();
    }

    private static final void init$lambda$2(RadioScreen this$0, Button it) {
        EditBox var10000 = this$0.yField;
        if (this$0.yField == null) {
            uninitialized("yField");
            var10000 = null;
        }

        var10000.setValue("64");
    }

    private static final void init$lambda$3(RadioScreen this$0, Button it) {
        this$0.adjustAltitude(-50);
    }

    private static final void init$lambda$4(RadioScreen this$0, Button it) {
        this$0.adjustAltitude(-10);
    }

    private static final void init$lambda$5(RadioScreen this$0, Button it) {
        this$0.adjustAltitude(10);
    }

    private static final void init$lambda$6(RadioScreen this$0, Button it) {
        this$0.adjustAltitude(50);
    }

    private static final void init$lambda$7(RadioScreen this$0, Button it) {
        this$0.adjustSpeed(-5);
    }

    private static final void init$lambda$8(RadioScreen this$0, Button it) {
        this$0.adjustSpeed(5);
    }

    private static final void init$lambda$9(RadioScreen this$0, Button it) {
        this$0.toggleEvasive();
    }

    private static final void init$lambda$10(RadioScreen this$0, Button it) {
        this$0.onLaunch();
    }

    public static final class Companion {
        private Companion() {}
    }

    private final class MinimalButton extends Button {
        public MinimalButton(
                int x, int y, int width, int height, @NotNull Component message, @NotNull OnPress onPress) {
            super(x, y, width, height, message, onPress, Button.DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int bgColor = this.active ? (this.isHoveredOrFocused() ? -11513776 : -13421773) : -14671840;
            int textColor = this.active ? -2039584 : -11184811;
            graphics.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, bgColor);
            graphics.renderOutline(this.getX(), this.getY(), this.width, this.height, -12566464);
            graphics.drawCenteredString(
                    RadioScreen.this.font,
                    this.getMessage(),
                    this.getX() + this.width / 2,
                    this.getY() + (this.height - 8) / 2,
                    textColor);
        }
    }

    /** Поле ещё не создано ({@code init} не прошёл) — ошибка программы. */
    private static void uninitialized(String name) {
        throw new IllegalStateException("RadioScreen: поле " + name + " не создано");
    }

    @Nullable
    private static Float floatOrNull(String value) {
        try {
            return Float.parseFloat(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Integer intOrNull(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
