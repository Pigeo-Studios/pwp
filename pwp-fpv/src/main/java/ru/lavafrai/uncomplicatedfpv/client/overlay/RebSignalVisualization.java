package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import ru.lavafrai.uncomplicatedfpv.entity.RebEntity;
import ru.lavafrai.uncomplicatedfpv.entity.RebMiniEntity;
import ru.lavafrai.uncomplicatedfpv.entity.RebSignalInterference;

public final class RebSignalVisualization {
    @NotNull
    public static final RebSignalVisualization INSTANCE = new RebSignalVisualization();

    private static boolean enabled;

    private RebSignalVisualization() {}

    public final void registerCommands(@NotNull RegisterClientCommandsEvent event) {
        CommandDispatcher var10001 = event.getDispatcher();
        this.register(var10001);
    }

    private final void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("rebviz")
                .requires(RebSignalVisualization::register$lambda$0)
                .executes(RebSignalVisualization::register$lambda$1)
                .then(Commands.literal("on").executes(RebSignalVisualization::register$lambda$2))
                .then(Commands.literal("off").executes(RebSignalVisualization::register$lambda$3)));
    }

    private final void setEnabled(boolean value) {
        enabled = value;
        LocalPlayer var10000 = Minecraft.getInstance().player;
        if (var10000 != null) {
            Object[] var2 = new Object[] {
                Component.translatable(
                        enabled
                                ? "command.uncomplicatedfpv.rebviz.state.on"
                                : "command.uncomplicatedfpv.rebviz.state.off")
            };
            var10000.displayClientMessage(
                    Component.translatable("command.uncomplicatedfpv.rebviz.status", var2), false);
        }
    }

    public final void onRenderLevelStage(@NotNull RenderLevelStageEvent event) {
        if (enabled && Objects.equals(event.getStage(), Stage.AFTER_TRANSLUCENT_BLOCKS)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                ClientLevel level = mc.level;
                Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
                PoseStack pose = event.getPoseStack();
                pose.pushPose();
                pose.translate(-camera.x, -camera.y, -camera.z);
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                RenderSystem.disableDepthTest();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.lineWidth(2.0F);
                Tesselator tesselator = Tesselator.getInstance();
                BufferBuilder buffer = tesselator.getBuilder();
                buffer.begin(Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);

                for (Entity entity : level.entitiesForRendering()) {
                    if (entity instanceof RebEntity) {
                        if (!((RebEntity) entity).isRemoved() && ((RebEntity) entity).isEnabled()) {
                            this.drawRebVolume(pose, buffer, entity, RebSignalInterference.INSTANCE.largeHalfSize());
                        }
                    } else if (entity instanceof RebMiniEntity) {
                        if (!((RebMiniEntity) entity).isRemoved() && ((RebMiniEntity) entity).isEnabled()) {
                            this.drawRebVolume(pose, buffer, entity, RebSignalInterference.INSTANCE.miniHalfSize());
                        }
                    } else if (entity instanceof Player
                            && !((Player) entity).isRemoved()
                            && RebSignalInterference.INSTANCE.hasActiveWarbornRebBackpack((Player) entity)) {
                        this.drawRebVolume(pose, buffer, entity, RebSignalInterference.INSTANCE.backpackHalfSize());
                    }
                }

                tesselator.end();
                RenderSystem.lineWidth(1.0F);
                RenderSystem.disableBlend();
                RenderSystem.enableDepthTest();
                pose.popPose();
            }
        }
    }

    private final void drawRebVolume(PoseStack pose, BufferBuilder buffer, Entity entity, double halfSize) {
        double centerX = entity.getX();
        double centerY = entity.getY();
        double centerZ = entity.getZ();
        double maxDistance = RebSignalInterference.INSTANCE.maxInfluenceDistance(halfSize);
        double falloffStep = (maxDistance - halfSize) / 3.0;
        Double[] var17 = new Double[] {halfSize, halfSize + falloffStep, halfSize + falloffStep * 2.0, maxDistance};
        List shellDistances = List.of(var17);
        Iterator var23 = shellDistances.iterator();

        while (var23.hasNext()) {
            double distance = ((Number) var23.next()).doubleValue();
            double factor = RebSignalInterference.INSTANCE.factorAtDistance(distance, halfSize);
            if (!(factor <= 0.0) || !(distance > halfSize)) {
                RebSignalVisualization.Color color = this.colorForFactor(factor);
                this.drawCube(
                        pose,
                        buffer,
                        centerX - distance,
                        centerY - distance,
                        centerZ - distance,
                        centerX + distance,
                        centerY + distance,
                        centerZ + distance,
                        color.getRed(),
                        color.getGreen(),
                        color.getBlue(),
                        color.getAlpha());
            }
        }
    }

    private final void drawCube(
            PoseStack pose,
            BufferBuilder buffer,
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            int red,
            int green,
            int blue,
            int alpha) {
        this.line(pose, buffer, minX, minY, minZ, maxX, minY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, minY, minZ, maxX, minY, maxZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, minY, maxZ, minX, minY, maxZ, red, green, blue, alpha);
        this.line(pose, buffer, minX, minY, maxZ, minX, minY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, minX, maxY, minZ, maxX, maxY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, maxY, minZ, maxX, maxY, maxZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, maxY, maxZ, minX, maxY, maxZ, red, green, blue, alpha);
        this.line(pose, buffer, minX, maxY, maxZ, minX, maxY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, minX, minY, minZ, minX, maxY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, minY, minZ, maxX, maxY, minZ, red, green, blue, alpha);
        this.line(pose, buffer, maxX, minY, maxZ, maxX, maxY, maxZ, red, green, blue, alpha);
        this.line(pose, buffer, minX, minY, maxZ, minX, maxY, maxZ, red, green, blue, alpha);
    }

    private final void line(
            PoseStack pose,
            BufferBuilder buffer,
            double x1,
            double y1,
            double z1,
            double x2,
            double y2,
            double z2,
            int red,
            int green,
            int blue,
            int alpha) {
        Matrix4f matrix = pose.last().pose();
        buffer.vertex(matrix, (float) x1, (float) y1, (float) z1)
                .color(red, green, blue, alpha)
                .endVertex();
        buffer.vertex(matrix, (float) x2, (float) y2, (float) z2)
                .color(red, green, blue, alpha)
                .endVertex();
    }

    private final RebSignalVisualization.Color colorForFactor(double factor) {
        double clamped = Mth.clamp(factor, 0.0, 1.0);
        int red = Mth.clamp((int) Math.round(255.0 * clamped + 40.0 * (1.0 - clamped)), 0, 255);
        int green = clamped >= 0.65
                ? Mth.clamp((int) Math.round(220.0 * (1.0 - clamped)), 0, 255)
                : Mth.clamp((int) Math.round(255.0 * (0.35 + clamped)), 0, 255);
        int blue = Mth.clamp((int) Math.round(40.0 * (1.0 - clamped)), 0, 255);
        int alpha = Mth.clamp((int) Math.round(90.0 + clamped * 150.0), 70, 240);
        return new RebSignalVisualization.Color(red, green, blue, alpha);
    }

    private static final boolean register$lambda$0(CommandSourceStack source) {
        return source.hasPermission(2);
    }

    private static final int register$lambda$1(CommandContext it) {
        INSTANCE.setEnabled(!enabled);
        return 1;
    }

    private static final int register$lambda$2(CommandContext it) {
        INSTANCE.setEnabled(true);
        return 1;
    }

    private static final int register$lambda$3(CommandContext it) {
        INSTANCE.setEnabled(false);
        return 1;
    }

    private static final class Color {
        private final int red;
        private final int green;
        private final int blue;
        private final int alpha;

        public Color(int red, int green, int blue, int alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
        }

        public final int getRed() {
            return this.red;
        }

        public final int getGreen() {
            return this.green;
        }

        public final int getBlue() {
            return this.blue;
        }

        public final int getAlpha() {
            return this.alpha;
        }

        public final int component1() {
            return this.red;
        }

        public final int component2() {
            return this.green;
        }

        public final int component3() {
            return this.blue;
        }

        public final int component4() {
            return this.alpha;
        }

        @NotNull
        public final RebSignalVisualization.Color copy(int red, int green, int blue, int alpha) {
            return new RebSignalVisualization.Color(red, green, blue, alpha);
        }

        @NotNull
        @Override
        public String toString() {
            return "Color(red=" + this.red + ", green=" + this.green + ", blue=" + this.blue + ", alpha=" + this.alpha
                    + ")";
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(this.red);
            result = result * 31 + Integer.hashCode(this.green);
            result = result * 31 + Integer.hashCode(this.blue);
            return result * 31 + Integer.hashCode(this.alpha);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof RebSignalVisualization.Color var2)) {
                return false;
            } else if (this.red != var2.red) {
                return false;
            } else if (this.green != var2.green) {
                return false;
            } else {
                return this.blue != var2.blue ? false : this.alpha == var2.alpha;
            }
        }
    }
}
