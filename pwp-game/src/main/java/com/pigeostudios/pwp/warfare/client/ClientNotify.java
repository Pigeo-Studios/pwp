package com.pigeostudios.pwp.warfare.client;

import com.pwp.coreclient.ui.UIToast;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/**
 * Уведомления матча на клиенте — тонкая обёртка над единой системой {@link UIToast} (бывшая лента
 * {@code NotificationFeed} удалена). Сервер шлёт ключ lang в {@code PacketNotification}.
 */
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Bus.FORGE)
public final class ClientNotify {
    public static final byte SEVERITY_INFO = 0;
    public static final byte SEVERITY_DANGER = 1;

    private ClientNotify() {}

    /** Показать ключ lang; та же строка уже висит — продлевается (настройка «Длительность уведомлений»). */
    public static void push(String textKey, byte severity) {
        long ms = Math.round(WarfareUiSettings.NOTIFY_SECONDS.get() * 1000F);
        UIToast.show(
                textKey,
                net.minecraft.network.chat.Component.translatable(textKey),
                severity == SEVERITY_DANGER ? UIToast.Kind.ERROR : UIToast.Kind.INFO,
                ms);
    }

    /** Клиентская отмена выстрела TaCZ в мейн-зоне (только свой игрок; сервер отменяет сам). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onGunShootClient(GunShootEvent event) {
        if (!ClientSafetyState.inMainZone) return;
        if (event.getShooter() != Minecraft.getInstance().player) return;
        event.setCanceled(true);
        push("safety.mainzone.blocked", SEVERITY_DANGER);
    }
}
