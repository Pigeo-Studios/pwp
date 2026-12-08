package com.pwp.blastprotection.events;

import com.pwp.blastprotection.util.BlastGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/**
 * Износ блоков мира от взрыва ({@code Start}) и запасной рубеж ({@code Detonate}): взрыв, обошедший калькулятор (свой
 * список блоков у чужого мода), постройку PWP всё равно не снесёт. Взрыв SBW сюда приходит с пустым списком (снос у
 * него — отложенной задачей), его держит калькулятор.
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public class BlastEvents {

    /** Износ блоков мира от взрыва — свой обход пробоины, мимо лучей взрыва ({@link BlastGuard#wearAround}). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        BlastGuard.wearAround(level, event.getExplosion());
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        event.getAffectedBlocks().removeIf(pos -> BlastGuard.isImmuneStructure(level.getBlockState(pos)));
    }
}
