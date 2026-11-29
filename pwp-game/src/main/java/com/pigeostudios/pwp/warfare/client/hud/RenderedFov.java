package com.pigeostudios.pwp.warfare.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Вертикальный FOV, с которым нарисован последний кадр мира: бег, зелья, прицел TaCZ/PointBlank меняют его поверх
 * настройки. HUD-метки проецируются с ним ({@link com.pwp.coreclient.ui.hud.ScreenProjection}), иначе «едут» за
 * камерой. LOWEST — после всех модов, меняющих FOV.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class RenderedFov {
    private RenderedFov() {}

    private static double fov = Double.NaN;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFov(ViewportEvent.ComputeFov e) {
        if (e.usedConfiguredFov()) fov = e.getFOV();
    }

    /** FOV кадра; до первого кадра — настройка. */
    public static double get() {
        return Double.isNaN(fov) ? Minecraft.getInstance().options.fov().get() : fov;
    }
}
