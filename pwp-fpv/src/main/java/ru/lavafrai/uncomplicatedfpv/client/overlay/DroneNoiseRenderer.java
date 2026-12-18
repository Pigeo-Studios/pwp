package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;

/**
 * Аналоговые помехи FPV: процедурная текстура 64×64 (зерно, срывы строк, бегущая полоса), обновляется раз в 1–2 тика.
 *
 * <p>PWP: экран заливается одним квадом с повтором текстуры (GL_REPEAT). Оригинал рисовал плитку отдельным blit —
 * сотни вызовов отрисовки за кадр при мелком интерфейсе.</p>
 */
public final class DroneNoiseRenderer {
    @NotNull
    public static final DroneNoiseRenderer INSTANCE = new DroneNoiseRenderer();

    private static final int TEXTURE_SIZE = 64;
    private static final Random RANDOM = new Random();
    private static final int[] ROW_OFFSETS = new int[TEXTURE_SIZE];

    @Nullable
    private static NativeImage nativeImage;

    @Nullable
    private static DynamicTexture dynamicTexture;

    @Nullable
    private static ResourceLocation textureLocation;

    private static long lastUpdateTick = Long.MIN_VALUE;
    private static int lastIntensityBucket = -1;

    private DroneNoiseRenderer() {}

    public void render(
            @NotNull GuiGraphics graphics,
            int screenWidth,
            int screenHeight,
            float intensity,
            float blackoutIntensity) {
        render(graphics, screenWidth, screenHeight, intensity, blackoutIntensity, 1.0F);
    }

    /** То же с общим множителем прозрачности ({@code alphaScale} 0..1) — для угасания снега после обрыва. */
    public void render(
            @NotNull GuiGraphics graphics,
            int screenWidth,
            int screenHeight,
            float intensity,
            float blackoutIntensity,
            float alphaScale) {
        if (intensity <= 0.0F && blackoutIntensity <= 0.0F) return;
        if (alphaScale <= 0.0F) return;
        long gameTime = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getGameTime()
                : 0L;
        ResourceLocation texture = textureLocation();
        updateNoiseTexture(gameTime, intensity, blackoutIntensity);

        int tile = ServerConfig.intOr(ServerConfig.FPV_NOISE_TILE_SIZE, 64);
        double scale = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_SCALE, 1.0);
        double changeSpeed = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_CHANGE_SPEED, 0.5);
        double animationSpeed = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_ANIMATION_SPEED, 50.0);
        int scaledTile = Math.max(16, (int) (tile / scale));
        int tickOffset = (int) (gameTime * changeSpeed + animationSpeed) % scaledTile;
        float alpha =
                Mth.clamp(0.12F + intensity * 0.34F + Mth.clamp(blackoutIntensity, 0.0F, 1.0F) * 0.68F, 0.0F, 0.995F)
                        * Mth.clamp(alphaScale, 0.0F, 1.0F);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.bindTexture(dynamicTexture != null ? dynamicTexture.getId() : 0);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        graphics.setColor(1.0F, 1.0F, 1.0F, alpha);
        // Один квад на весь экран: UV за пределами 0..1 повторяют текстуру, смещение — сдвиг UV.
        float u = (float) -tickOffset * TEXTURE_SIZE / scaledTile;
        float v = (float) tickOffset * TEXTURE_SIZE / scaledTile;
        int uWidth = (int) Math.ceil((double) screenWidth * TEXTURE_SIZE / scaledTile);
        int vHeight = (int) Math.ceil((double) screenHeight * TEXTURE_SIZE / scaledTile);
        graphics.blit(texture, 0, 0, screenWidth, screenHeight, u, v, uWidth, vHeight, TEXTURE_SIZE, TEXTURE_SIZE);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    private static ResourceLocation textureLocation() {
        if (textureLocation != null) return textureLocation;
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, TEXTURE_SIZE, TEXTURE_SIZE, false);
        DynamicTexture texture = new DynamicTexture(image);
        nativeImage = image;
        dynamicTexture = texture;
        textureLocation =
                Minecraft.getInstance().getTextureManager().register("uncomplicatedfpv_analog_noise", texture);
        return textureLocation;
    }

    private static void updateNoiseTexture(long gameTime, float intensity, float blackoutIntensity) {
        float terminal = Mth.clamp(blackoutIntensity, 0.0F, 1.0F);
        int bucket = Math.round(intensity * 24.0F + terminal * 32.0F);
        long interval = terminal > 0.0F || intensity > 0.72F ? 1L : 2L;
        if (gameTime - lastUpdateTick < interval && bucket == lastIntensityBucket) return;
        NativeImage image = nativeImage;
        if (image == null) return;

        float clamped = Mth.clamp(intensity, 0.0F, 1.0F);
        float severe = clamped * clamped;
        int bandCenter = (int) (gameTime * 2L % TEXTURE_SIZE);
        double tearChance = 0.04 + severe * 0.22 + terminal * 0.42;
        double sparkChance = 0.002 + severe * 0.018 + terminal * 0.055;
        int grain = terminal > 0.35F || clamped > 0.82F ? 3 : 2;

        for (int y = 0; y < TEXTURE_SIZE; y++) {
            ROW_OFFSETS[y] = RANDOM.nextDouble() < tearChance
                    ? randomOffset(severe + terminal)
                    : Math.round(ROW_OFFSETS[y] * (0.72F - terminal * 0.22F));
        }
        for (int y = 0; y < TEXTURE_SIZE; y += grain) {
            double rowPhase = y + gameTime * 0.35;
            double scanline = 0.62 + RANDOM.nextDouble() * 0.33;
            double fineScanline = y % 2 == 0 ? 0.9 : 0.64 + clamped * 0.14;
            int bandDistance = Math.abs(y - bandCenter);
            double rollingBand = bandDistance < 12 ? (1.0 - bandDistance / 12.0) * (severe + terminal) : 0.0;
            boolean rowFlash = RANDOM.nextDouble() < sparkChance * (3.0 + terminal * 8.0);
            boolean dropout = RANDOM.nextDouble() < terminal * 0.16;
            float rowNoise = (float) Math.sin(rowPhase * 0.31) * (18.0F + terminal * 42.0F) * clamped;
            int alpha =
                    Mth.clamp((int) Math.round(95.0 + clamped * 98.0 + terminal * 72.0 + rollingBand * 45.0), 80, 255);
            for (int x = 0; x < TEXTURE_SIZE; x += grain) {
                double value = 24.0
                        + (dropout ? RANDOM.nextDouble() * 0.18 : RANDOM.nextDouble()) * (145.0 + terminal * 80.0)
                        + RANDOM.nextDouble() * (55.0 + terminal * 95.0) * clamped
                        + rowNoise
                        + rollingBand * 145.0
                        + (RANDOM.nextDouble() < sparkChance ? 205.0 + RANDOM.nextDouble() * 50.0 : 0.0)
                        + (rowFlash && RANDOM.nextDouble() < 0.78 ? 175.0 + RANDOM.nextDouble() * 80.0 : 0.0);
                int v = Mth.clamp((int) Math.round(value * scanline * fineScanline), 0, 255);
                fillGrainBlock(image, wrap(x + ROW_OFFSETS[y]), y, grain, v, alpha);
            }
        }
        if (dynamicTexture != null) dynamicTexture.upload();
        lastUpdateTick = gameTime;
        lastIntensityBucket = bucket;
    }

    private static int randomOffset(float severity) {
        int max = Math.round(3.0F + severity * 26.0F);
        return RANDOM.nextInt(max * 2 + 1) - max;
    }

    private static void fillGrainBlock(NativeImage image, int startX, int startY, int size, int value, int alpha) {
        int color = alpha << 24 | value << 16 | value << 8 | value;
        for (int dy = 0; dy < size && startY + dy < TEXTURE_SIZE; dy++) {
            for (int dx = 0; dx < size; dx++) image.setPixelRGBA(wrap(startX + dx), startY + dy, color);
        }
    }

    private static int wrap(int value) {
        return (value % TEXTURE_SIZE + TEXTURE_SIZE) % TEXTURE_SIZE;
    }
}
