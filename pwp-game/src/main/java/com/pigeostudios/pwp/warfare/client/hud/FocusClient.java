package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.movement.Focus;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * «Фокус» (задержка дыхания) на клиенте: правило — {@link Focus}. Раскачку режет {@link AimSwayClient} через
 * {@link #swayFactor()}, приближение — множитель FOV кадра (до {@link RenderedFov}, чтобы проекция меток совпала).
 */
public final class FocusClient {
    private FocusClient() {}

    private static float breath = 1F;
    private static boolean active;
    private static float prevZoom = 1F, zoom = 1F;

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(FocusClient::onTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, FocusClient::onFov);
    }

    /** Множитель раскачки от усталости и ранения (под огнём — без поблажки). */
    public static float swayFactor() {
        return Focus.swayFactor(active, SuppressionClient.swayAmp() > 0F);
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            breath = 1F;
            active = false;
            prevZoom = zoom = 1F;
            return;
        }
        if (mc.isPaused()) return;
        boolean wants = mc.screen == null
                && p.isAlive()
                && !p.isSpectator()
                && ModKeyBindings.FOCUS_KEY.isDown()
                && IClientPlayerGunOperator.fromLocalPlayer(p).isAim();
        active = Focus.active(wants, active, breath);
        breath = Focus.tick(breath, active);
        prevZoom = zoom;
        // плавно: резкий скачок FOV читается как рывок камеры
        zoom += ((active ? Focus.ZOOM : 1F) - zoom) * 0.35F;
        if (Math.abs(zoom - 1F) < 0.002F && !active) zoom = 1F;
    }

    private static void onFov(ViewportEvent.ComputeFov e) {
        if (zoom == 1F && prevZoom == 1F) return;
        e.setFOV(e.getFOV() * Mth.lerp((float) e.getPartialTick(), prevZoom, zoom));
    }
}
