package com.pwp.coreclient.hub;

import com.mojang.blaze3d.platform.InputConstants;
import com.pwp.coreclient.gui.screens.PWPHubScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Клавиша «Меню PWP» — открыть хаб без паузы. По умолчанию не назначена (свободных клавиш нет, одна клавиша — одно
 * действие): игрок назначает сам в «Управлении» (категория PWP, {@code controls/whitelist.json}). Назначена — пауза
 * показывает её на кнопке «Меню PWP».
 */
@OnlyIn(Dist.CLIENT)
public final class HubKey {
    public static final KeyMapping KEY = new KeyMapping(
            "key.pwp_core.hub", KeyConflictContext.IN_GAME, InputConstants.UNKNOWN, "key.categories.pwp");

    private HubKey() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(HubKey::onRegisterKeys);
        MinecraftForge.EVENT_BUS.addListener(HubKey::onClientTick);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent e) {
        e.register(KEY);
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        while (KEY.consumeClick()) {
            Minecraft mc = Minecraft.getInstance();
            // только из игры (не поверх другого экрана); Esc в хабе — назад в игру
            if (mc.screen == null && mc.player != null) mc.setScreen(new PWPHubScreen(null));
        }
    }
}
