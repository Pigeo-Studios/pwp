package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.build.StructureFire;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Спавн-бункер ФОБа: стройка, разбор, износ от огня — как у станции техники; сам ничего не делает раз в секунду —
 * спавн у него решает {@code FobSpawnService} по правилу {@code FobSpawn} (бункер работает только целым,
 * {@code EntrenchingToolItem.isOperational}). Разбор своими возвращает половину цены.
 */
public class HabBlockEntity extends VehicleStationBlockEntity {
    public HabBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.HAB_BE.get(), pos, state);
    }

    @Override
    public StructureFire.Target fireTarget() {
        return StructureFire.Target.HAB;
    }

    @Override
    protected int dismantleRefund() {
        return com.pigeostudios.pwp.warfare.build.Structure.HAB.cost / 2;
    }

    @Override
    protected void tickWorking(Level level, BlockPos pos) {
        // работа бункера — спавн рядом (FobSpawnService), здесь ничего
    }

    @Override
    protected boolean hasWorkSound() {
        return false;
    }
}
