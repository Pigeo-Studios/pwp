package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.gui.devtest.HudV2Fixtures;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Регистрация этапа 1 HUD «как Squad» на шине мода: клавиша скрытия списка отряда и экраны галереи {@code /pwpui}
 * ({@code warfare.hud.v2.*}). Отдельный класс — чтобы не трогать {@code ClientModEvents}/{@code ModKeyBindings}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class HudV2ModEvents {
    private HudV2ModEvents() {}

    @SubscribeEvent
    public static void onKeys(RegisterKeyMappingsEvent e) {
        e.register(HudV2Events.SQUAD_LIST_KEY);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        if (com.pwp.coreclient.gui.devtest.UiGallery.enabled()) e.enqueueWork(HudV2Fixtures::registerAll);
    }
}
