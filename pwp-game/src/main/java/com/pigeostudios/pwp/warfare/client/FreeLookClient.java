package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.look.FreeLook;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Свободный обзор (Alt, как в Squad): пока зажата клавиша {@link ModKeyBindings#FREE_LOOK_KEY}, поворот мыши крутит
 * только камеру (абсолютный взгляд {@link FreeLook.View} ({@code EntityTurnMixin} отменяет поворот игрока), ствол и тело остаются на месте; отпустил — камера
 * плавно возвращается ({@link FreeLook#release}). Смещение применяется к углам камеры каждый кадр. Только клиент —
 * сервер видит обычный взгляд игрока (стрельба и тело не меняются).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class FreeLookClient {
    private FreeLookClient() {}

    private static FreeLook.Offset offset = FreeLook.Offset.ZERO;
    /** Абсолютный взгляд камеры, пока клавиша зажата; null — обзор не начат. */
    private static FreeLook.View view;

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
     * Из {@code EntityTurnMixin}: поворот мыши своего игрока при активном обзоре — в камеру.
     *
     * @return true — поворот поглощён, игрока не поворачивать
     */
    public static boolean consumeTurn(Entity entity, double yRot, double xRot) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || !active()) return false;
        if (view == null) view = startView(mc.player);
        view = FreeLook.turn(view, (float) yRot * 0.15F, (float) xRot * 0.15F, mc.player.getYRot());
        return true;
    }

    private static FreeLook.View startView(Entity p) {
        // продолжить с того места, где камера сейчас (обзор отпустили и тут же зажали снова)
        return new FreeLook.View(p.getYRot() + offset.yaw(), p.getXRot() + offset.pitch());
    }

    /**
     * Alt — модификатор Forge: пока он зажат, WASD/бег/прыжок ищутся сначала среди привязок «Alt+клавиша» других
     * модов, и движение замирает. В обзоре клавиши движения берутся прямо с клавиатуры — ходить, бегать и рулить
     * техникой можно как обычно.
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !active()) return;
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        Options o = mc.options;
        for (KeyMapping k :
                new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keySprint, o.keyShift}) {
            InputConstants.Key key = k.getKey();
            if (key.getType() != InputConstants.Type.KEYSYM || key.getValue() < 0) continue;
            k.setDown(InputConstants.isKeyDown(window, key.getValue()));
        }
        releaseSharedBindings(o);
    }

    /**
     * Пока обзор активен, чужие привязки на той же клавише (пошаговый наклон Leaning or Not, высадка SBW и т.п., если
     * игрок вернул их на Alt) не срабатывают: обзор — единственное действие клавиши.
     */
    private static void releaseSharedBindings(Options o) {
        InputConstants.Key own = ModKeyBindings.FREE_LOOK_KEY.getKey();
        for (KeyMapping k : o.keyMappings) {
            if (k == ModKeyBindings.FREE_LOOK_KEY || !k.getKey().equals(own)) continue;
            k.setDown(false);
            while (k.consumeClick()) {
                // сбросить накопленные нажатия
            }
        }
    }

    /** Тело (не камера) этого кадра — руки в обзоре держатся по нему. */
    private static float bodyPitch;

    /** Поворот рук уже применён в этом кадре (событие рук идёт на каждую руку с общей позой). */
    private static boolean handsTurned;

    /**
     * Руки и оружие в обзоре остаются по направлению тела, как в Squad: камера смотрит в сторону, ствол — вперёд. Поза
     * рук рисуется в пространстве камеры, поэтому доворачиваем её на разницу «камера − тело»: Rx(камера)·Ry(Δрысканья)·
     * Rx(−тело). Высший приоритет — до TaCZ/PointBlank, которые рисуют оружие в этом же событии.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        if (handsTurned || offset.isZero()) return;
        handsTurned = true;
        var pose = event.getPoseStack();
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(bodyPitch + offset.pitch()));
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(offset.yaw()));
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-bodyPitch));
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        handsTurned = false;
        bodyPitch = (float) event.getPitch();
        long now = System.nanoTime();
        float ticks = Math.min(20F, (now - lastFrameNanos) / 50_000_000F);
        lastFrameNanos = now;
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.player != null) {
            if (view == null) view = startView(mc.player);
            // отклонение от тела — чтобы после отпускания вернуть камеру плавно, а не рывком
            offset = FreeLook.offsetOf(view, (float) event.getYaw(), (float) event.getPitch());
            event.setYaw(view.yaw());
            event.setPitch(view.pitch());
            return;
        }
        view = null;
        offset = FreeLook.release(offset, ticks);
        if (offset.isZero()) return;
        event.setYaw(event.getYaw() + offset.yaw());
        event.setPitch(Math.max(-90F, Math.min(90F, event.getPitch() + offset.pitch())));
    }
}
