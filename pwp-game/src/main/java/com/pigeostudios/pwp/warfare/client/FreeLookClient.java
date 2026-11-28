package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.look.FreeLook;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Свободный обзор (Alt, как в Squad): пока зажата клавиша {@link ModKeyBindings#FREE_LOOK_KEY}, поворот мыши уходит в
 * смещение камеры ({@code EntityTurnMixin} отменяет поворот игрока), ствол и тело остаются на месте; отпустил — камера
 * плавно возвращается ({@link FreeLook#release}). Смещение применяется к углам камеры каждый кадр. Только клиент —
 * сервер видит обычный взгляд игрока (стрельба и тело не меняются).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class FreeLookClient {
    private FreeLookClient() {}

    private static FreeLook.Offset offset = FreeLook.Offset.ZERO;
    private static long lastFrameNanos = System.nanoTime();

    /** Клавиша зажата и обзор возможен (в игре, без открытого экрана, не наблюдатель). */
    public static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null
                && mc.screen == null
                && !mc.player.isSpectator()
                && ModKeyBindings.FREE_LOOK_KEY.isDown();
    }

    /**
     * Из {@code EntityTurnMixin}: поворот мыши своего игрока при активном обзоре — в смещение камеры.
     *
     * @return true — поворот поглощён, игрока не поворачивать
     */
    public static boolean consumeTurn(Entity entity, double yRot, double xRot) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || !active()) return false;
        offset = FreeLook.turn(offset, (float) yRot * 0.15F, (float) xRot * 0.15F, mc.player.getXRot());
        return true;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        long now = System.nanoTime();
        float ticks = Math.min(20F, (now - lastFrameNanos) / 50_000_000F);
        lastFrameNanos = now;
        if (!active()) offset = FreeLook.release(offset, ticks);
        if (offset.isZero()) return;
        event.setYaw(event.getYaw() + offset.yaw());
        event.setPitch(Math.max(-90F, Math.min(90F, event.getPitch() + offset.pitch())));
    }
}
