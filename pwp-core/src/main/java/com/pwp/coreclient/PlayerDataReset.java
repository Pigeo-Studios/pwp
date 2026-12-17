package com.pwp.coreclient;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Кэш профилей {@link PlayerData} живёт до смены сервера: матч → лобби — новый заход, профиль (матчи, победы, XP)
 * запрашивается заново, а не берётся из прошлого захода. На выходе — и остальные клиентские кэши «Сообщества» и
 * чата (друзья, клан, чужие профили, теги статуса, история чата меню K): другой аккаунт или сервер не видит
 * прошлого, экраны и чат запросят своё заново.
 */
@Mod.EventBusSubscriber(modid = "pwpcore", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerDataReset {
    private PlayerDataReset() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn e) {
        PlayerData.clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
        PlayerData.clear();
        com.pwp.coreclient.social.ClientFriends.reset();
        com.pwp.coreclient.social.ClientClan.reset();
        com.pwp.coreclient.social.ClientProfiles.clear();
        com.pwp.coreclient.social.ClientStatus.clear();
        com.pwp.coreclient.chat.ClientChat.clearHistory();
    }
}
