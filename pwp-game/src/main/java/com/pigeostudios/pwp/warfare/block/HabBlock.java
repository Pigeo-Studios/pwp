package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Спавн-бункер ФОБа (HAB, как в Squad): одна клетка-ядро с моделью низкого бункера из мешков на 3×3 (модель —
 * {@code tools/generate_hab_blueprint.py}). Стройка, разбор лопатой, огонь, чертёж-голограмма — каркас станции
 * техники ({@link VehicleStationBlock}); спавн у бункера — правило {@code FobSpawn}.
 *
 * <p>Столкновение — только ядро полтора блока высотой (крыша): за ним укрываются пригнувшись, запрыгнуть нельзя.
 * Мешки вокруг — картинка без столкновения: столкновение шире клетки Minecraft проверяет не со всех сторон (углы),
 * игрок застревал бы в них, а появляются бойцы как раз вокруг бункера.
 */
public class HabBlock extends VehicleStationBlock {
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 29, 13);

    public HabBlock() {
        super(Properties.of().mapColor(MapColor.SAND).strength(3.0F, 20.0F).noOcclusion());
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected void unregister(WarfareWorldData data, BlockPos pos) {
        data.structures.habs.removeIf(s -> s.pos.equals(pos));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HabBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, ModBlocks.HAB_BE.get(), VehicleStationBlockEntity::tick);
    }
}
