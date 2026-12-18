package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.FpvDroneEntity;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;

/**
 * PWP: обрыв картинки, когда дрон под управлением погиб (подрыв, сбили) или потерял связь.
 *
 * <p>Раньше при обрыве сервер в тот же тик отвязывал монитор — OSD пропадал, камера мгновенно прыгала в глаза
 * оператора, а экран «СИГНАЛ ПОТЕРЯН» и сигнал тревоги почти никогда не успевали показаться. Теперь, как в очках
 * FPV: последний кадр замирает на долю секунды, дальше — аналоговый «снег» с шипением, который гаснет, будто снимаешь
 * очки. Mavic (цифровой канал) — застывший кадр с цифровыми артефактами и тёмная шторка.</p>
 *
 * <p>Кадр полёта копируется в отдельный буфер каждый кадр после OSD (одна копия буфера кадра на GPU), только пока
 * игрок управляет дроном мода.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class FeedLossEffect implements IGuiOverlay {
    @NotNull
    public static final FeedLossEffect INSTANCE = new FeedLossEffect();

    /** Вид картинки: аналоговые очки FPV или цифровой канал DJI. */
    public enum Style {
        ANALOG,
        DIGITAL
    }

    /** Сколько тиков после конца управления ждать, не пришла ли причина (удаление сущности/обрыв) следующим пакетом. */
    private static final int PENDING_TICKS = 6;

    private static final long ANALOG_FREEZE_NANOS = 140_000_000L;
    private static final long ANALOG_TOTAL_NANOS = 1_700_000_000L;
    private static final long DIGITAL_FREEZE_NANOS = 750_000_000L;
    private static final long DIGITAL_TOTAL_NANOS = 1_400_000_000L;

    /** Дрон, которым игрок управлял в прошлый кадр (слабая ссылка — не держать мир). */
    @NotNull
    private static WeakReference<AddonDroneEntity> watched = new WeakReference<>(null);

    @Nullable
    private static Style watchedStyle;

    private static int pendingTicks;

    @Nullable
    private static Style activeStyle;

    private static long startedNanos;
    private static boolean frozenFrameValid;

    @Nullable
    private static TextureTarget lastFrame;

    private FeedLossEffect() {}

    /** Зовёт OSD дрона каждый кадр после своей отрисовки: запомнить дрон и кадр (на случай обрыва). */
    public static void capture(@NotNull GuiGraphics graphics, @NotNull AddonDroneEntity drone) {
        watched = new WeakReference<>(drone);
        watchedStyle = drone instanceof FpvDroneEntity ? Style.ANALOG : Style.DIGITAL;
        pendingTicks = 0;
        activeStyle = null; // новая картинка — прежний обрыв закончился
        graphics.flush();
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        TextureTarget copy = frameCopy(main);
        blit(main.frameBufferId, copy.frameBufferId, main.width, main.height);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
        frozenFrameValid = true;
    }

    /** Конец тика клиента: управление кончилось — было ли это обрывом (дрон погиб или без связи)? */
    public static void onClientTick(@NotNull TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        AddonDroneEntity drone = watched.get();
        if (drone == null || watchedStyle == null) return;
        if (mc.level == null || drone.level() != mc.level) {
            forget();
            return;
        }
        DroneOverlayContext context = DroneOverlayContext.Companion.current(mc);
        if (context != null && context.getDrone() == drone) {
            pendingTicks = 0;
            return;
        }
        if (drone.isRemoved() || drone.isSignalLost()) {
            start(mc, drone.isRemoved());
            forget();
            return;
        }
        // Монитор отвязан раньше, чем пришло удаление/обрыв: ждём несколько тиков, иначе — оператор вышел сам.
        if (++pendingTicks > PENDING_TICKS) forget();
    }

    private static void forget() {
        watched = new WeakReference<>(null);
        watchedStyle = null;
        pendingTicks = 0;
    }

    private static void start(Minecraft mc, boolean destroyed) {
        Style style = watchedStyle;
        startedNanos = System.nanoTime();
        // Как в реале: последний кадр с камеры застывает и висит, пока оператор сам не «снимет очки» (кнопка «Выйти»).
        // Открыт другой экран (чат, инвентарь) — не перебиваем его, а показываем короткий обрыв поверх.
        if (mc.screen == null && frozenFrameValid) {
            activeStyle = null;
            mc.setScreen(new ru.lavafrai.uncomplicatedfpv.client.screen.FeedLostScreen(style, destroyed));
        } else {
            activeStyle = style;
        }
        RandomSource random = RandomSource.create();
        if (style == Style.ANALOG) {
            play(mc, ModSounds.FPV_FEED_STATIC.get(), 0.9F, 0.95F + random.nextFloat() * 0.1F, random);
            if (!destroyed) play(mc, ModSounds.FPV_SIGNAL_LOST.get(), 0.9F, 1.0F, random);
        } else {
            play(mc, ModSounds.MAVIC_SIGNAL_CRITICAL.get(), 0.8F, 1.0F, random);
        }
    }

    private static void play(Minecraft mc, SoundEvent sound, float volume, float pitch, RandomSource random) {
        mc.getSoundManager()
                .play(new SimpleSoundInstance(
                        sound.getLocation(),
                        SoundSource.PLAYERS,
                        volume,
                        pitch,
                        random,
                        false,
                        0,
                        SoundInstance.Attenuation.NONE,
                        0.0,
                        0.0,
                        0.0,
                        true));
    }

    @Override
    public void render(
            @NotNull ForgeGui gui,
            @NotNull GuiGraphics graphics,
            float partialTick,
            int screenWidth,
            int screenHeight) {
        Style style = activeStyle;
        if (style == null || screenWidth <= 0 || screenHeight <= 0) return;
        long elapsed = System.nanoTime() - startedNanos;
        long total = style == Style.ANALOG ? ANALOG_TOTAL_NANOS : DIGITAL_TOTAL_NANOS;
        if (elapsed >= total) {
            activeStyle = null;
            return;
        }
        if (style == Style.ANALOG) renderAnalog(graphics, screenWidth, screenHeight, elapsed);
        else renderDigital(graphics, screenWidth, screenHeight, elapsed);
    }

    /** FPV: кадр замер → «снег» на весь экран → снег редеет, как будто снимаешь очки. */
    private static void renderAnalog(GuiGraphics graphics, int width, int height, long elapsed) {
        boolean frozen = elapsed < ANALOG_FREEZE_NANOS && drawFrozenFrame(graphics);
        float seconds = elapsed / 1.0E9F;
        float total = ANALOG_TOTAL_NANOS / 1.0E9F;
        if (frozen) {
            // На застывшем кадре снег проступает полосами
            float t = elapsed / (float) ANALOG_FREEZE_NANOS;
            DroneNoiseRenderer.INSTANCE.render(graphics, width, height, 0.6F + 0.4F * t, t * 0.6F, 1.0F);
            return;
        }
        float fade = 1.0F - smoothstep(0.55F, total, seconds);
        graphics.fill(0, 0, width, height, argb(fade * 0.92F, 0x07, 0x07, 0x07));
        DroneNoiseRenderer.INSTANCE.render(graphics, width, height, 1.0F, 1.0F, fade);
        if (seconds < 1.1F && ((int) (seconds * 5.0F) & 1) == 0) {
            FpvTelemetryHudRenderer.INSTANCE.renderSignalLost(graphics, width, height);
        }
    }

    /** Mavic: кадр застывает и рассыпается цифровыми блоками, затем тёмная шторка гаснет. */
    private static void renderDigital(GuiGraphics graphics, int width, int height, long elapsed) {
        float seconds = elapsed / 1.0E9F;
        if (elapsed < DIGITAL_FREEZE_NANOS && drawFrozenFrame(graphics)) {
            float t = elapsed / (float) DIGITAL_FREEZE_NANOS;
            DroneDigitalNoiseRenderer.INSTANCE.render(graphics, width, height, 0.35F + 0.65F * t, t * t);
            graphics.fill(0, 0, width, height, argb(t * 0.55F, 0x10, 0x12, 0x14));
            FpvTelemetryHudRenderer.INSTANCE.renderSignalLost(graphics, width, height);
            return;
        }
        float freeze = DIGITAL_FREEZE_NANOS / 1.0E9F;
        float fade = 1.0F - smoothstep(freeze, DIGITAL_TOTAL_NANOS / 1.0E9F, seconds);
        graphics.fill(0, 0, width, height, argb(fade * 0.85F, 0x10, 0x12, 0x14));
    }

    /** Застывший кадр поверх экрана (прямой копией буфера: альфа кадра не мешает). {@code false} — кадра нет. */
    public static boolean drawFrozenFrame(@NotNull GuiGraphics graphics) {
        TextureTarget copy = lastFrame;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (!frozenFrameValid || copy == null || copy.width != main.width || copy.height != main.height) return false;
        graphics.flush();
        blit(copy.frameBufferId, main.frameBufferId, main.width, main.height);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        return true;
    }

    private static TextureTarget frameCopy(RenderTarget main) {
        TextureTarget current = lastFrame;
        if (current != null && current.width == main.width && current.height == main.height) return current;
        if (current != null) current.destroyBuffers();
        TextureTarget created = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        created.setFilterMode(GL11.GL_NEAREST);
        lastFrame = created;
        frozenFrameValid = false;
        return created;
    }

    private static void blit(int readFbo, int drawFbo, int width, int height) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
        GlStateManager._glBlitFrameBuffer(
                0, 0, width, height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static float smoothstep(float from, float to, float value) {
        float t = Mth.clamp((value - from) / Math.max(to - from, 1.0E-4F), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static int argb(float alpha, int r, int g, int b) {
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
