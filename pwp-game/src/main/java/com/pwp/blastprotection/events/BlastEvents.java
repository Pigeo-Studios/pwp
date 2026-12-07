package com.pwp.blastprotection.events;

import com.pwp.blastprotection.util.BlastGuard;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/**
 * Запасной рубеж: взрыв, обошедший калькулятор (свой список блоков у чужого мода), постройку PWP всё равно не снесёт.
 * Доли уцелевших тут не применяются — их уже применил калькулятор, второй раз было бы двойной защитой. Взрыв SBW
 * сюда приходит с пустым списком (снос у него — отложенной задачей), его держит калькулятор.
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public class BlastEvents {

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        event.getAffectedBlocks().removeIf(pos -> BlastGuard.isImmuneStructure(level.getBlockState(pos)));
    }
}
