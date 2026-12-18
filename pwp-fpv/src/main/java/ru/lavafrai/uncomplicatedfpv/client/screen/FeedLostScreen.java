package ru.lavafrai.uncomplicatedfpv.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.overlay.DroneDigitalNoiseRenderer;
import ru.lavafrai.uncomplicatedfpv.client.overlay.DroneNoiseRenderer;
import ru.lavafrai.uncomplicatedfpv.client.overlay.FeedLossEffect;

/**
 * PWP: связь с дроном потеряна (дрон взорвался, сбит, ушёл за дальность). Как в реальных очках/пульте: последний кадр
 * с камеры вместе с OSD застывает и висит, по нему идут помехи, по центру — «СВЯЗЬ ПОТЕРЯНА». Оператор сам «снимает
 * очки» — кнопкой «Выйти», Esc, пробелом или Enter (через 20 с экран закрывается сам, чтобы не держать игрока).
 *
 * <p>FPV (аналог): первые доли секунды кадр чистый, дальше — полосы «снега» поверх застывшего кадра. Mavic (цифра):
 * кадр рассыпается блоками кодека и темнеет, сверху — окно DJI «Связь с дроном потеряна».</p>
 */
@OnlyIn(Dist.CLIENT)
public final class FeedLostScreen extends Screen {
    private static final long CLEAN_FREEZE_NANOS = 150_000_000L;
    private static final long AUTO_CLOSE_NANOS = 20_000_000_000L;
    private static final int TEXT_COLOR = 0xFFF4F4F0;
    private static final int OUTLINE_COLOR = 0xE0000000;

    private final FeedLossEffect.Style style;
    private final boolean destroyed;
    private final long openedNanos = System.nanoTime();

    public FeedLostScreen(@NotNull FeedLossEffect.Style style, boolean destroyed) {
        super(Component.translatable("hud.uncomplicatedfpv.feed_lost.title"));
        this.style = style;
        this.destroyed = destroyed;
    }

    @Override
    protected void init() {
        int buttonWidth = 120;
        int y = style == FeedLossEffect.Style.DIGITAL ? this.height / 2 + 18 : (int) (this.height * 0.7F);
        addRenderableWidget(
                Button.builder(Component.translatable("hud.uncomplicatedfpv.feed_lost.exit"), b -> onClose())
                        .bounds(this.width / 2 - buttonWidth / 2, y, buttonWidth, 20)
                        .build());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (System.nanoTime() - openedNanos > AUTO_CLOSE_NANOS) onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_SPACE
                || keyCode == InputConstants.KEY_RETURN
                || keyCode == InputConstants.KEY_NUMPADENTER) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long elapsed = System.nanoTime() - openedNanos;
        if (!FeedLossEffect.drawFrozenFrame(graphics)) {
            graphics.fill(0, 0, this.width, this.height, 0xFF050505);
        }
        float seconds = elapsed / 1.0E9F;
        if (style == FeedLossEffect.Style.ANALOG) renderAnalog(graphics, elapsed, seconds);
        else renderDigital(graphics, seconds);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /** Застывший кадр FPV: сначала чистый, потом полосы снега и мигающая надпись. */
    private void renderAnalog(GuiGraphics graphics, long elapsed, float seconds) {
        if (elapsed >= CLEAN_FREEZE_NANOS) {
            // Помехи «дышат»: то сильнее, то слабее, как DVR на обрыве
            float breath = 0.55F + 0.25F * Mth.sin(seconds * 2.3F) + 0.2F * Mth.sin(seconds * 7.1F);
            DroneNoiseRenderer.INSTANCE.render(
                    graphics, this.width, this.height, 0.45F, 0.15F, Mth.clamp(breath, 0.2F, 1.0F));
            graphics.fill(0, 0, this.width, this.height, 0x38000000);
        }
        boolean blinkOn = ((int) (seconds * 2.0F) & 1) == 0 || seconds < 0.6F;
        if (blinkOn)
            drawBigText(
                    graphics,
                    Component.translatable("hud.uncomplicatedfpv.feed_lost.title")
                            .getString());
        String hint = Component.translatable(
                        destroyed
                                ? "hud.uncomplicatedfpv.feed_lost.last_frame"
                                : "hud.uncomplicatedfpv.feed_lost.no_signal")
                .getString();
        outlinedCentered(graphics, hint, this.width / 2, (int) (this.height * 0.36F) + 34);
    }

    /** Mavic: кадр рассыпается блоками и темнеет, сверху — окно «Связь с дроном потеряна». */
    private void renderDigital(GuiGraphics graphics, float seconds) {
        float t = Mth.clamp(seconds / 0.8F, 0.0F, 1.0F);
        DroneDigitalNoiseRenderer.INSTANCE.render(graphics, this.width, this.height, 0.3F + 0.4F * t, 0.25F * t);
        graphics.fill(0, 0, this.width, this.height, ((int) (0x70 * t) << 24) | 0x101214);
        String title =
                Component.translatable("hud.uncomplicatedfpv.feed_lost.mavic").getString();
        int w = Math.max(this.font.width(title) + 40, 180);
        int x0 = this.width / 2 - w / 2;
        int y0 = this.height / 2 - 30;
        graphics.fill(x0, y0, x0 + w, y0 + 74, 0xE0202326);
        graphics.fill(x0, y0, x0 + w, y0 + 2, 0xFFE5A323);
        graphics.drawCenteredString(this.font, title, this.width / 2, y0 + 14, 0xFFFFFFFF);
        graphics.drawCenteredString(
                this.font,
                Component.translatable("hud.uncomplicatedfpv.feed_lost.mavic_hint"),
                this.width / 2,
                y0 + 30,
                0xFFB8BCC2);
    }

    private void drawBigText(GuiGraphics graphics, String text) {
        RenderSystem.enableBlend();
        PoseStack pose = graphics.pose();
        pose.pushPose();
        float scale = 2.4F;
        pose.scale(scale, scale, 1.0F);
        int x = Math.round(this.width / scale / 2.0F - this.font.width(text) / 2.0F);
        int y = Math.round(this.height / scale * 0.36F);
        outlined(graphics, text, x, y);
        pose.popPose();
    }

    private void outlinedCentered(GuiGraphics graphics, String text, int cx, int y) {
        outlined(graphics, text, cx - this.font.width(text) / 2, y);
    }

    private void outlined(GuiGraphics graphics, String text, int x, int y) {
        graphics.drawString(this.font, text, x - 1, y, OUTLINE_COLOR, false);
        graphics.drawString(this.font, text, x + 1, y, OUTLINE_COLOR, false);
        graphics.drawString(this.font, text, x, y - 1, OUTLINE_COLOR, false);
        graphics.drawString(this.font, text, x, y + 1, OUTLINE_COLOR, false);
        graphics.drawString(this.font, text, x, y, TEXT_COLOR, false);
    }
}
