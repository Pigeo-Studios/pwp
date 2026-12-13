package com.pwp.coreclient.ui;

import com.pwp.coreclient.settings.CoreUiSettings;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Звуки UI-кита — мягкие и глухие ({@code tools/generate_ui_sounds.py}, {@code assets/pwp_core_client/sounds.json};
 * решение владельца 05.12: приятные даже когда просто водишь мышкой). Ванильный «каменный» щелчок в виджетах кита
 * не играть — только {@link #click()}.
 *
 * <p>Наведение: виджет зовёт {@link #hoverEdge} каждый кадр со своим состоянием — звук только на входе мыши, не чаще
 * {@link #HOVER_GAP_MS}, и не в первые {@link #QUIET_AFTER_OPEN_MS} после смены экрана (иначе кнопка под курсором
 * «щёлкает» сама при открытии). Высота слегка гуляет, чтобы серия не звучала пулемётом.
 */
@OnlyIn(Dist.CLIENT)
public final class UISound {
    private static final SoundEvent HOVER = event("ui.hover");
    private static final SoundEvent CLICK = event("ui.click");
    private static final SoundEvent OPEN = event("ui.open");

    static final long HOVER_GAP_MS = 45;
    static final long QUIET_AFTER_OPEN_MS = 180;

    private static long lastHover;
    private static Screen lastScreen;
    private static long screenSince;

    private UISound() {}

    private static SoundEvent event(String id) {
        return SoundEvent.createVariableRangeEvent(new ResourceLocation("pwp_core_client", id));
    }

    /** Нажатие кнопки, переключателя, строки. */
    public static void click() {
        play(CLICK, jitter(1F, 0.05F), 0.55F);
    }

    /** «Назад»/закрытие — тот же клик ниже тоном. */
    public static void back() {
        play(CLICK, jitter(0.82F, 0.03F), 0.45F);
    }

    /** Меня упомянули в чате ({@code @ник}): тихий высокий отзвук открытия, без нового звука. */
    public static void mention() {
        play(OPEN, jitter(1.45F, 0.03F), 0.3F);
    }

    /** Открытие большого меню («Меню PWP»). */
    public static void open() {
        play(OPEN, jitter(1F, 0.03F), 0.6F);
    }

    /** Наведение (с антидребезгом); обычно — через {@link #hoverEdge}. */
    public static void hover() {
        if (!CoreUiSettings.HOVER_SOUND.get()) return;
        long now = Util.getMillis();
        Screen s = Minecraft.getInstance().screen;
        if (s != lastScreen) {
            lastScreen = s;
            screenSince = now;
        }
        if (now - screenSince < QUIET_AFTER_OPEN_MS || now - lastHover < HOVER_GAP_MS) return;
        lastHover = now;
        play(HOVER, jitter(1F, 0.06F), 0.32F);
    }

    /**
     * Звук на переходе «мышь вошла». Вернуть новое состояние: {@code hoverSound = UISound.hoverEdge(hoverSound, h)}.
     */
    public static boolean hoverEdge(boolean was, boolean now) {
        if (now && !was) hover();
        return now;
    }

    /** Сбросить «тишину после открытия» — экран зовёт в {@code init}, если хочет звук наведения сразу. */
    public static void screenOpened() {
        lastScreen = Minecraft.getInstance().screen;
        screenSince = Util.getMillis();
    }

    private static float jitter(float base, float spread) {
        return base + (ThreadLocalRandom.current().nextFloat() * 2F - 1F) * spread;
    }

    private static void play(SoundEvent ev, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ev, pitch, volume));
    }
}
