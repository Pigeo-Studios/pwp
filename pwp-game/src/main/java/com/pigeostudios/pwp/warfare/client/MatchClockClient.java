package com.pigeostudios.pwp.warfare.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Сброс времени боя ({@code ClientData.matchStartTime}, правило {@code MatchClock}) при выходе с сервера и входе на
 * новый: метка прошлого матча не переезжает в лобби и в следующий матч — сервер пришлёт своё время первым синком.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class MatchClockClient {
    private MatchClockClient() {}

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        ClientData.matchStartTime = 0L;
        ClientData.PAUSE_CLOCK.reset();
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn e) {
        ClientData.matchStartTime = 0L;
        ClientData.PAUSE_CLOCK.reset();
    }
}
