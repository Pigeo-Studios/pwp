package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.match.DragRules;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Перетаскивание раненого на клиенте (состояние — с сервера, {@code DragService.Packet}): тащащему — только назад
 * (вперёд, вбок, прыжок и бег выключены), раненый сам идёт за тащащим и плавно поворачивается к нему. Отпустить —
 * отпустить Shift (решает сервер по {@code isShiftKeyDown}). Старт с оружием в руках — {@link #onUseKey}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientDrag {
    private ClientDrag() {}

    private static byte role; // 0 — нет, 1 — тащу, 2 — меня тащат (DragService.State.ordinal)
    private static int other = -1;

    public static void set(byte r, int otherId) {
        role = r;
        other = otherId;
    }

    public static boolean dragging() {
        return role == 1;
    }

    public static boolean dragged() {
        return role == 2;
    }

    /**
     * Shift + ПКМ по своему раненому с оружием в руках. TaCZ отменяет ПКМ, пока в руке ствол (всё, кроме рамок), и
     * взаимодействие не уходило на сервер — оттащить было нельзя. Отправляем его сами, раньше TaCZ; решает сервер.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered e) {
        if (!e.isUseItem() || e.getHand() != InteractionHand.MAIN_HAND) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null || mc.gameMode == null || !me.isShiftKeyDown()) return;
        if (!(me.getMainHandItem().getItem() instanceof IGun)) return;
        if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof Player target)) return;
        if (!ClientData.DOWNED_PLAYERS.contains(target.getId()) || !me.isAlliedTo(target)) return;
        mc.gameMode.interact(me, target, InteractionHand.MAIN_HAND);
        e.setSwingHand(false);
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent e) {
        if (!dragging()) return;
        Input in = e.getInput();
        in.forwardImpulse = DragRules.clampForward(in.forwardImpulse);
        in.up = false;
        in.leftImpulse = 0F;
        in.left = false;
        in.right = false;
        in.jumping = false;
        e.getEntity().setSprinting(false);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !dragged()) return;
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null || me.level() == null) return;
        Entity d = me.level().getEntity(other);
        if (d == null) return;
        // сам иду к точке перед тащащим (с коллизией): позиция меняется в тике — кадры её интерполируют, картинка не
        // дёргается, как от телепорта сервера каждый тик; сервер поправит, если отстану (DragRules.needsCorrection)
        double[] hold = DragRules.holdPoint(d.getX(), d.getZ(), d.getYRot());
        double[] step = DragRules.followStep(me.getX(), me.getZ(), hold[0], hold[1]);
        if (step[0] * step[0] + step[1] * step[1] > 1.0E-6) me.move(MoverType.SELF, new Vec3(step[0], 0, step[1]));
        double dx = d.getX() - me.getX(), dz = d.getZ() - me.getZ();
        if (dx * dx + dz * dz < 0.01) return;
        float want = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F;
        float yaw = me.getYRot() + DragRules.wrap(want - me.getYRot()) * 0.25F;
        me.setYRot(yaw);
        me.setYHeadRot(yaw);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        set((byte) 0, -1);
    }
}
