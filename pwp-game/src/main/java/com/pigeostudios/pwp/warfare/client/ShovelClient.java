package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.ShovelService;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * ЛКМ лопатой: пока зажата атака, прицел на постройке PWP и в руке лопата — раз в тик просим сервер сделать шаг
 * разборки/подкопа ({@link ShovelService.Dig}); что именно делать, решает сервер. Ванильный удар по блоку
 * постройки отменяется (в приключенческом режиме он ничего не ломает, но сбивал анимацию).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShovelClient {
    private ShovelClient() {}

    private static BlockHitResult target(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null) return null;
        if (!(mc.player.getMainHandItem().getItem() instanceof EntrenchingToolItem)) return null;
        if (!(mc.hitResult instanceof BlockHitResult bh) || bh.getType() != BlockHitResult.Type.BLOCK) return null;
        return EntrenchingToolItem.isWarfareConstruction(mc.level.getBlockState(bh.getBlockPos())) ? bh : null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        buryMine(mc);
        if (!mc.options.keyAttack.isDown() || mc.player == null || mc.player.isUsingItem()) return;
        // установка-сущность (миномёт, ПТРК, РЭБ, пулемёт): метку видит только сервер — он и решает, разбирать ли
        if (mc.player.getMainHandItem().getItem() instanceof EntrenchingToolItem
                && mc.screen == null
                && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh
                && !(eh.getEntity() instanceof net.minecraft.world.entity.player.Player)) {
            PacketHandler.INSTANCE.sendToServer(new com.pigeostudios.pwp.warfare.server.Emplacements.Dig(
                    eh.getEntity().getId()));
            if (mc.player.tickCount % 6 == 0) mc.player.swing(InteractionHand.MAIN_HAND);
            return;
        }
        BlockHitResult bh = target(mc);
        if (bh == null) return;
        PacketHandler.INSTANCE.sendToServer(new ShovelService.Dig(bh.getBlockPos()));
        if (mc.player.tickCount % 6 == 0) mc.player.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * Удержание ПКМ лопатой по мине — прикопать. Ванильный ПКМ по мине забирает её только с Shift, поэтому с Shift
     * не шлём; чья мина и можно ли — решает сервер.
     */
    private static void buryMine(Minecraft mc) {
        if (mc.player == null || mc.screen != null || !mc.options.keyUse.isDown() || mc.player.isShiftKeyDown()) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof EntrenchingToolItem)) return;
        if (!(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh)) return;
        var mine = eh.getEntity();
        if (com.pigeostudios.pwp.warfare.server.MineBurialService.kindOf(mine) == null
                || ClientMineBurial.isBuried(mine)) return;
        PacketHandler.INSTANCE.sendToServer(
                new com.pigeostudios.pwp.warfare.server.MineBurialService.Dig(mine.getId()));
        if (mc.player.tickCount % 6 == 0) mc.player.swing(InteractionHand.MAIN_HAND);
    }

    @SubscribeEvent
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered e) {
        if (e.isAttack() && target(Minecraft.getInstance()) != null) {
            e.setCanceled(true);
            e.setSwingHand(false);
        }
    }
}
