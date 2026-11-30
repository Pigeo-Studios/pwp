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

    /** Масштаб окна до нашей правки (NaN — окно в своём масштабе, мы ничего не меняли). */
    private static double natural = Double.NaN;

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        Window w = mc.getWindow();
        float k = CoreUiSettings.SCREEN_SCALE.get();
        boolean shrink = isPwp(e.getScreen()) && k < 0.999F;
        double target;
        if (shrink) {
            if (Double.isNaN(natural)) natural = w.getGuiScale();
            target = Math.max(1.0, natural * k);
        } else {
            if (Double.isNaN(natural)) return; // ползунок 100% или не наш экран — масштаб окна не трогаем
            target = natural;
            natural = Double.NaN;
        }
        if (Math.abs(w.getGuiScale() - target) < 1e-6) return;
        w.setGuiScale(target);
        // размеры экрана уже записаны из прежнего масштаба — перезаписать до init() экрана
        e.getScreen().width = w.getGuiScaledWidth();
        e.getScreen().height = w.getGuiScaledHeight();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || Double.isNaN(natural)) return;
        Minecraft mc = Minecraft.getInstance();
        if (isPwp(mc.screen)) return;
        // экран PWP закрыт (HUD) — вернуть масштаб окна, какой был
        mc.getWindow().setGuiScale(natural);
        natural = Double.NaN;
    }

    /**
     * Забыть запомненный масштаб окна: «Масштаб интерфейса» Minecraft сменили при открытом экране PWP (автосъёмка
     * стенда) — следующий {@code resizeDisplay} возьмёт новый обычный масштаб, а не прежний.
     */
    public static void forget() {
        natural = Double.NaN;
    }

    /** Ползунок сдвинули при открытом экране — пересобрать экран в новом масштабе. */
    public static void reapply() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null || !isPwp(mc.screen)) return;
        mc.execute(() -> {
            // resizeDisplay вернёт окну обычный масштаб и пересоберёт экран — наш onInit применит новый ползунок
            natural = Double.NaN;
            mc.resizeDisplay();
        });
    }
}
