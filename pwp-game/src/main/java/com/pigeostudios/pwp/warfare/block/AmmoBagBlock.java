package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.server.AmmoBagService;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

/**
 * Мешок с патронами стрелка (как в Squad): 100 очков боеприпасов ({@link AmmoBagBlockEntity}), один на игрока,
 * пользуется только своя команда. ПКМ — круговое меню «Пополнить / Забрать» ({@code AmmoBagRadialScreen}); правила
 * и действия — {@link AmmoBagService}. Раньше: 4 использования, Shift+ПКМ забирал кто угодно, в том числе враг.
 */
public class AmmoBagBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    protected static final VoxelShape SHAPE = Block.box(3.0, 0.0, 3.0, 13.0, 7.0, 13.0);
    /** NBT предмета: сколько очков осталось в подобранном мешке. */
    public static final String ITEM_POINTS = "BagPoints";

    public AmmoBagBlock() {
        super(Properties.of().mapColor(MapColor.WOOL).strength(0.5F).noOcclusion());
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AmmoBagBlockEntity(pos, state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return Block.canSupportCenter(level, pos.below(), Direction.UP);
    }

    @Override
    public BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState neighborState,
            LevelAccessor level,
            BlockPos currentPos,
            BlockPos neighborPos) {
        return !state.canSurvive(level, currentPos)
                ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, direction, neighborState, level, currentPos, neighborPos);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide || !(placer instanceof ServerPlayer p)) return;
        int points = com.pigeostudios.pwp.warfare.item.AmmoBagItem.points(stack);
        if (level.getBlockEntity(pos) instanceof AmmoBagBlockEntity bag) {
            bag.init(p.getUUID(), p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "", points);
        }
        AmmoBagService.placed((ServerLevel) level, pos, p);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public InteractionResult use(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT, () -> () -> com.pigeostudios.pwp.warfare.client.ClientHooks.openAmmoBagMenu(pos));
        } else if (player instanceof ServerPlayer sp
                && level.getBlockEntity(pos) instanceof AmmoBagBlockEntity bag
                && com.pigeostudios.pwp.warfare.match.TeamVisibility.visible(
                        bag.team(), com.pigeostudios.pwp.warfare.network.PacketHandler.viewerKey(sp))) {
            // хозяин мешка (можно ли забрать) — только своему, открывшему меню; в общем теге блока его нет
            bag.sendOwnerTo(sp);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
