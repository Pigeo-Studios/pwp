package com.pwp.coreclient.ui;

import com.mojang.blaze3d.platform.Window;
import com.pwp.coreclient.settings.CoreUiSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * «Размер экранов PWP» ({@link CoreUiSettings#SCREEN_SCALE}): пока открыт экран PWP, окно рисует GUI в дробном масштабе
 * «обычный масштаб × ползунок» — экрану достаётся больше места, подписи перестают обрезаться, а «Масштаб интерфейса»
 * Minecraft (HUD, ванильные меню) не меняется. Мышь попадает сама: её координаты Minecraft считает от того же масштаба
 * окна. Закрыли экран или открыли не-PWP — масштаб возвращается.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpcore", value = Dist.CLIENT)
public final class ScreenScale {
    private ScreenScale() {}

    /** Экран PWP: классы модов PWP (core, lobby, warfare). */
    static boolean isPwp(Screen s) {
        if (s == null) return false;
        String n = s.getClass().getName();
        return n.startsWith("com.pwp.") || n.startsWith("com.pigeostudios.");
    }

    private static double baseScale(Minecraft mc) {
        return mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
    }

    /** Масштаб окна под экран {@code s}: дробный для PWP при ползунке &lt; 100%, иначе обычный. */
    private static double wanted(Minecraft mc, Screen s) {
        double base = baseScale(mc);
        float k = CoreUiSettings.SCREEN_SCALE.get();
        if (!isPwp(s) || k >= 0.999F) return base;
        return Math.max(1.0, base * k);
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        Window w = mc.getWindow();
        double target = wanted(mc, e.getScreen());
        if (Math.abs(w.getGuiScale() - target) < 1e-6) return;
        w.setGuiScale(target);
        // размеры экрана уже записаны из прежнего масштаба — перезаписать до init() экрана
        e.getScreen().width = w.getGuiScaledWidth();
        e.getScreen().height = w.getGuiScaledHeight();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null || mc.options == null) return;
        // экран закрыт (HUD) или сменился без init — вернуть обычный масштаб
        if (isPwp(mc.screen)) return;
        double base = baseScale(mc);
        if (Math.abs(mc.getWindow().getGuiScale() - base) > 1e-6) mc.getWindow().setGuiScale(base);
    }

    /** Ползунок сдвинули при открытом экране — пересобрать экран в новом масштабе. */
    public static void reapply() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null && isPwp(mc.screen)) mc.execute(mc::resizeDisplay);
    }
}
