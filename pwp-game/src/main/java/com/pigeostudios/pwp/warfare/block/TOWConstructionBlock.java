package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.server.FcpEmplacements;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

// Блок строительства TOW
// При завершении строительства спаунит сущность TOW из мода Superb Warfare
public class TOWConstructionBlock extends BaseEntityBlock {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(TOWConstructionBlock.class);
    // Направление строительства
    public static final DirectionProperty FACING = DirectionProperty.create("facing", Plane.HORIZONTAL);
    public static final BooleanProperty VALID = BooleanProperty.create("valid");
    private static final VoxelShape SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 16.0, 16.0);

    public TOWConstructionBlock() {
        super(Properties.of().strength(1.0F).noOcclusion());
        this.registerDefaultState(
                (BlockState) ((BlockState) ((BlockState) this.stateDefinition.any()).setValue(FACING, Direction.NORTH))
                        .setValue(VALID, true)
                        .setValue(FcpEmplacements.FCP, false));
    }

    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(new Property[] {FACING, VALID, FcpEmplacements.FCP});
    }

    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TOWConstructionBlockEntity(pos, state);
    }

    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(
                type, (BlockEntityType) ModBlocks.TOW_CONSTRUCTION_BE.get(), TOWConstructionBlockEntity::tick);
    }

    // Завершает строительство - спаунит TOW и удаляет блок
    public void finishConstruction(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(FcpEmplacements.FCP)) {
            // каркас установки Frontline Combat Pack: сущность из FCP вместо своей/SBW
            FcpEmplacements.spawn(
                    level,
                    pos,
                    state.getValue(FACING),
                    level.getBlockEntity(pos) instanceof TOWConstructionBlockEntity cbe ? cbe.getTeam() : "",
                    FcpEmplacements.Kind.ATGM);
            level.removeBlock(pos, false);
            return;
        }
        double x = pos.getX() + 0.5;
        double y = pos.getY();
        double z = pos.getZ() + 0.5;
        Direction facing = (Direction) state.getValue(FACING);
        float yaw = 0.0F;
        switch (facing) {
            case NORTH:
                yaw = 180.0F;
                break;
            case SOUTH:
                yaw = 0.0F;
                break;
            case WEST:
                yaw = 90.0F;
                break;
            case EAST:
                yaw = -90.0F;
        }

        EntityType<?> type =
                (EntityType<?>) ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("superbwarfare", "tow"));
        if (type != null) {
            Entity entity = type.create(level);
            if (entity != null) {
                entity.setPos(x, y, z);
                entity.setYRot(yaw);
                com.pigeostudios.pwp.warfare.server.Emplacements.tag(
                        entity,
                        level.getBlockEntity(pos) instanceof TOWConstructionBlockEntity cbe ? cbe.getTeam() : "",
                        "TOW",
                        com.pigeostudios.pwp.warfare.build.Structure.TOW.cost);
                com.pigeostudios.pwp.warfare.stats.BuildCredit.completedAs(level, pos, entity); // очки стройки (этап 4)
                level.addFreshEntity(entity);
            } else {
                LOG.error("Не удалось создать сущность superbwarfare:tow");
            }
        } else {
            LOG.error("Тип сущности superbwarfare:tow не найден");
        }

        level.removeBlock(pos, false);
    }
}
