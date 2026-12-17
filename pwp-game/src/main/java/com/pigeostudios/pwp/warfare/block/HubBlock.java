package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.events.GameLogicEvents;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import org.jetbrains.annotations.Nullable;

// Блок передовой операционной базы (FOB/Hub)
// Позволяет команде возрождаться и строить технику после завершения строительства
public class HubBlock extends BaseEntityBlock {
    // Флаг завершения строительства хаба
    public static final BooleanProperty CONSTRUCTED = BooleanProperty.create("constructed");
    // Стадия строительства (0 - чертёж, 1 - начало, 2 - почти готово)
    public static final IntegerProperty BUILD_STAGE = IntegerProperty.create("build_stage", 0, 2);

    public HubBlock() {
        super(Properties.of().mapColor(MapColor.METAL).strength(3.0F, 9.0F).noOcclusion());
        this.registerDefaultState((BlockState) ((BlockState) this.stateDefinition.any())
                .setValue(CONSTRUCTED, false)
                .setValue(BUILD_STAGE, 0));
    }

    // Открывает меню хаба при взаимодействии (только для своей команды)
    public InteractionResult use(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getItemInHand(hand).isEmpty()) {
            return InteractionResult.PASS;
        }

        if ((Boolean) state.getValue(CONSTRUCTED) && level.getBlockEntity(pos) instanceof HubBlockEntity hub) {
            if (!player.isCreative()) {
                String playerTeam = "NEUTRAL";
                if (player.getTeam() != null) {
                    playerTeam = player.getTeam().getName();
                }

                String hubTeam = hub.getTeam();
                if (!hubTeam.equals("NEUTRAL") && !playerTeam.equalsIgnoreCase(hubTeam)) {
                    if (level.isClientSide) {
                        player.displayClientMessage(
                                Component.translatable("pwpwarfare.msg.hub.enemy_access")
                                        .withStyle(ChatFormatting.RED),
                                true);
                    }

                    return InteractionResult.FAIL;
                }
            }

            // горящая рация (на нуле, ждёт ремонта — FobRadio) меню не открывает
            if (hub.isBurning()) {
                if (level.isClientSide) {
                    player.displayClientMessage(
                            Component.translatable("pwpwarfare.msg.fob.not_operational")
                                    .withStyle(ChatFormatting.YELLOW),
                            true);
                }
                return InteractionResult.FAIL;
            }

            if (level.isClientSide) {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.openHubMenu(pos));
            } else if (player instanceof net.minecraft.server.level.ServerPlayer sp
                    && com.pigeostudios.pwp.warfare.match.TeamVisibility.visible(
                            hub.getTeam(), com.pigeostudios.pwp.warfare.network.PacketHandler.viewerKey(sp))) {
                // кулдауны установок для меню — только открывшему своему (в общем теге блока их нет); игрок в
                // креативе проходит проверку команды выше, но чужие запасы без права наблюдателя не получает
                hub.sendTeamData(sp);
            }

            return InteractionResult.SUCCESS;
        } else {
            return InteractionResult.PASS;
        }
    }

    // Обрабатывает демонтаж хаба своей командой (штраф за уничтожение своего FOB)
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide
                && (Boolean) state.getValue(CONSTRUCTED)
                && level.getBlockEntity(pos) instanceof HubBlockEntity hub) {
            String hubTeam = hub.getTeam();
            String playerTeam = player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
            if (hubTeam.equalsIgnoreCase(playerTeam)) {
                hub.wasDismantled = true;
                hub.setChanged();
                ServerLevel serverLevel = (ServerLevel) level;
                WarfareWorldData data = WarfareWorldData.get(serverLevel);
                int penalty = data.match.ticketCost(WarfareConfig.FOB_DISMANTLE_PENALTY.get());
                if (penalty > 0 && hubTeam.equalsIgnoreCase("BLUE")) {
                    data.match.blueTickets = Math.max(0, data.match.blueTickets - penalty);
                    tellTeam(
                            serverLevel,
                            "BLUE",
                            Component.translatable("pwpwarfare.msg.fob.dismantled.blue", penalty),
                            ChatFormatting.BLUE);
                } else if (penalty > 0 && hubTeam.equalsIgnoreCase("RED")) {
                    data.match.redTickets = Math.max(0, data.match.redTickets - penalty);
                    tellTeam(
                            serverLevel,
                            "RED",
                            Component.translatable("pwpwarfare.msg.fob.dismantled.red", penalty),
                            ChatFormatting.RED);
                }

                data.setDirty();
                PacketHandler.sendToAllClients(serverLevel, data);
            }
        }

        super.playerWillDestroy(level, pos, state, player);
    }

    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof HubBlockEntity hub
                && !level.isClientSide) {
            ServerLevel serverLevel = (ServerLevel) level;
            WarfareWorldData data = WarfareWorldData.get(serverLevel);
            data.structures.hubs.removeIf(h -> h.pos.equals(pos));
            // рации нет — вместе с ней сносятся станции и установки вокруг (как в Squad)
            int lost = com.pigeostudios.pwp.warfare.server.FobFall.clearAround(serverLevel, pos, hub.getTeam());
            if (lost > 0 && !"NEUTRAL".equals(hub.getTeam()))
                tellTeam(
                        serverLevel,
                        hub.getTeam(),
                        Component.translatable("pwpwarfare.msg.fob.structures_lost", lost),
                        ChatFormatting.YELLOW);
            // штраф и конец матча — только в идущем бою: снос рации до старта, после конца или при сбросе мира
            // тикеты не трогает
            boolean battle = data.match.isGameStarted && data.match.blueTickets > 0 && data.match.redTickets > 0;
            if ((Boolean) state.getValue(CONSTRUCTED)) {
                String hubTeam = hub.getTeam();
                if (!hub.wasDismantled && !hubTeam.equals("NEUTRAL")) {
                    // врагу, разрушившему ФОБ, — только «+XP» (тикеты ему не видны)
                    com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get()
                            .recordStructureKilled(serverLevel, pos, hubTeam, true);
                    int penalty = battle ? data.match.ticketCost(WarfareConfig.FOB_DESTROY_PENALTY.get()) : 0;
                    if (penalty > 0 && hubTeam.equalsIgnoreCase("BLUE")) {
                        data.match.blueTickets = Math.max(0, data.match.blueTickets - penalty);
                        tellTeam(
                                serverLevel,
                                "BLUE",
                                Component.translatable("pwpwarfare.msg.fob.destroyed.blue", penalty),
                                ChatFormatting.BLUE);
                    } else if (penalty > 0 && hubTeam.equalsIgnoreCase("RED")) {
                        data.match.redTickets = Math.max(0, data.match.redTickets - penalty);
                        tellTeam(
                                serverLevel,
                                "RED",
                                Component.translatable("pwpwarfare.msg.fob.destroyed.red", penalty),
                                ChatFormatting.RED);
                    }
                }
            }

            GameLogicEvents.checkSirenManual(serverLevel, data);
            if (battle) GameLogicEvents.checkGameOver(serverLevel, data);
            data.setDirty();
            PacketHandler.sendToAllClients(serverLevel, data);
        }

        super.onRemove(state, level, pos, newState, isMoving);
    }

    // Потери (ФОБ, ралли, тикеты) — только своей команде и наблюдателям: враг о них не узнаёт
    private static void tellTeam(ServerLevel level, String team, Component text, ChatFormatting color) {
        PacketHandler.tellTeam(level.getServer(), team, text.copy().withStyle(color));
    }

    public float getDestroySpeed(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(CONSTRUCTED) ? 3.0F : 0.3F;
    }

    public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        return 9.0F;
    }

    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(new Property[] {CONSTRUCTED, BUILD_STAGE});
    }

    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    public boolean propagatesSkylightDown(BlockState state, BlockGetter reader, BlockPos pos) {
        return !(Boolean) state.getValue(CONSTRUCTED);
    }

    public float getShadeBrightness(BlockState state, BlockGetter worldIn, BlockPos pos) {
        return state.getValue(CONSTRUCTED) ? 0.2F : 1.0F;
    }

    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HubBlockEntity(pos, state);
    }

    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, (BlockEntityType) ModBlocks.HUB_BE.get(), HubBlockEntity::tick);
    }
}
