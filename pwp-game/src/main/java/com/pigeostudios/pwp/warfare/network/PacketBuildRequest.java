package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.block.BarbedWireBlock;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlock;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlock;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlock;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlock;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlock;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.build.Structure;
import com.pigeostudios.pwp.warfare.build.StructureRules;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.server.FcpEmplacements;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.network.NetworkEvent.Context;
import net.minecraftforge.registries.ForgeRegistries;

// Пакет запроса на строительство сооружения (стены, M2, АГС, миномёт, TOW)
// Отправляется клиентом при размещении чертежа конструкции
public class PacketBuildRequest {
    private final int structureId;
    private final BlockPos pos;
    private final int rotation;

    public PacketBuildRequest(int structureId, BlockPos pos, int rotation) {
        this.structureId = structureId;
        this.pos = pos;
        this.rotation = rotation;
    }

    public static void encode(PacketBuildRequest msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.structureId);
        buf.writeBlockPos(msg.pos);
        buf.writeInt(msg.rotation);
    }

    public static PacketBuildRequest decode(FriendlyByteBuf buf) {
        return new PacketBuildRequest(buf.readInt(), buf.readBlockPos(), buf.readInt());
    }

    // Обрабатывает запрос строительства: проверяет наличие радио, материалы,
    // размещает соответствующий блок конструкции в зависимости от structureId
    public static void handle(PacketBuildRequest msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                ServerLevel level = player.serverLevel();
                // пауза, нок, смерть, наблюдатель: строить нельзя (setBlock не шлёт события, гард паузы его не видит)
                if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) {
                    PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
                    return;
                }
                if (player.isDeadOrDying()
                        || player.isSpectator()
                        || com.pigeostudios.pwp.warfare.util.Downed.is(player)) return;
                // раньше оба отказа были молчаливыми — игрок не понимал, почему стройка не ставится
                if (player.distanceToSqr(msg.pos.getX(), msg.pos.getY(), msg.pos.getZ()) > 64.0) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.build.too_far");
                    return;
                }
                // лидер отряда строит из тактической радиалки без рации в руке, как в Squad (этап 17d)
                boolean squadLeader = com.pigeostudios.pwp.warfare.data.state.WarfareData.of(player)
                        .getBoolean(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.IS_SQUAD_LEADER);
                if (!player.isCreative()
                        && !squadLeader
                        && player.getMainHandItem().getItem() != ModItems.SQUAD_LEADER_RADIO.get()
                        && player.getOffhandItem().getItem() != ModItems.SQUAD_LEADER_RADIO.get()) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.build.need_radio");
                    return;
                }
                if (!(player.distanceToSqr(msg.pos.getX(), msg.pos.getY(), msg.pos.getZ()) > 64.0)) {
                    boolean hasRadio = player.getMainHandItem().getItem() == ModItems.SQUAD_LEADER_RADIO.get()
                            || player.getOffhandItem().getItem() == ModItems.SQUAD_LEADER_RADIO.get();
                    if (hasRadio || squadLeader || player.isCreative()) {
                        int r = msg.rotation % 360;
                        if (r < 0) {
                            r += 360;
                        }

                        Direction facing = Direction.NORTH;
                        if (r == 0) {
                            facing = Direction.NORTH;
                        } else if (r == 270) {
                            facing = Direction.EAST;
                        } else if (r == 180) {
                            facing = Direction.SOUTH;
                        } else if (r == 90) {
                            facing = Direction.WEST;
                        }

                        String team = "NEUTRAL";
                        if (player.getTeam() != null) {
                            team = player.getTeam().getName();
                        }

                        boolean isCreative = player.isCreative();
                        // каталог и условия (этап 17c): не в мейне врага, лимит таких построек у одного ФОБа
                        Structure structure = Structure.byWireId(msg.structureId);
                        String ruleDeny = StructureRules.check(
                                structure,
                                com.pigeostudios.pwp.warfare.server.BuildConditions.facts(
                                        level, msg.pos, team, structure, isCreative));
                        if (ruleDeny != null) {
                            if (StructureRules.FOB_LIMIT.equals(ruleDeny)) {
                                PlayerFeedback.deny(
                                        player,
                                        ruleDeny,
                                        Component.translatable("gui.pwpwarfare.radial.item." + structure.id()),
                                        structure.perFob);
                            } else {
                                PlayerFeedback.deny(player, ruleDeny);
                            }
                            return;
                        }
                        if (FcpEmplacements.isReplaced(structure)) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.build.replaced");
                            return;
                        }
                        if (msg.structureId == 10) {
                            int cost = Structure.WALL_1X1.cost;
                            if (!canPlaceAt(level, msg.pos)) {
                                sendBlockedMessage(player);
                                return;
                            }

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                            } else {
                                if (!isCreative) {
                                    consumeMaterials(level, msg.pos, team, cost);
                                }

                                BlockState state =
                                        (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_BLOCK.get())
                                                                .defaultBlockState()
                                                                .setValue(WallBlock.FACING, facing))
                                                        .setValue(WallBlock.CONSTRUCTED, false))
                                                .setValue(WallBlock.VALID, true);
                                level.setBlock(msg.pos, state, 3);
                                setupWallEntity(level, msg.pos, team, false, null);
                            }
                        } else if (msg.structureId == 11) {
                            int cost = Structure.WALL_2X2.cost;
                            List<BlockPos> wallParts = new ArrayList<>();
                            wallParts.add(msg.pos);
                            wallParts.add(msg.pos.above());
                            BlockPos secondColPos = getRelativePos(msg.pos, facing);
                            wallParts.add(secondColPos);
                            wallParts.add(secondColPos.above());
                            attemptBuildMulti(player, level, wallParts, facing, team, cost);
                        } else if (msg.structureId == 12) {
                            int cost = Structure.WALL_3X3.cost;
                            List<BlockPos> wallParts = new ArrayList<>();

                            for (int h = 0; h < 3; h++) {
                                BlockPos columnBase = getRelativePos(msg.pos, facing, h);

                                for (int v = 0; v < 3; v++) {
                                    wallParts.add(columnBase.above(v));
                                }
                            }

                            attemptBuildMulti(player, level, wallParts, facing, team, cost);
                        } else if (msg.structureId == 13) {
                            int cost = Structure.WIRE.cost;
                            List<BlockPos> parts = new ArrayList<>();

                            for (int h = 0; h < 3; h++) {
                                parts.add(getRelativePos(msg.pos, facing, h));
                            }

                            boolean blocked = false;

                            for (BlockPos p : parts) {
                                if (!canPlaceAt(level, p)) {
                                    blocked = true;
                                    break;
                                }
                            }

                            if (blocked) {
                                sendBlockedMessage(player);
                                return;
                            }
                            if (deniedInEnemyMain(player, level, team, isCreative, parts)) return;

                            if (!isCreative && !hasMaterials(level, parts.get(0), team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                            } else {
                                if (!isCreative) {
                                    consumeMaterials(level, parts.get(0), team, cost);
                                }

                                for (BlockPos p : parts) {
                                    BlockState state = (BlockState)
                                            ((BlockState) ((BlockState) ((Block) ModBlocks.BARBED_WIRE_BLOCK.get())
                                                                    .defaultBlockState()
                                                                    .setValue(BarbedWireBlock.FACING, facing))
                                                            .setValue(BarbedWireBlock.CONSTRUCTED, false))
                                                    .setValue(BarbedWireBlock.VALID, true);
                                    level.setBlock(p, state, 3);
                                }

                                for (BlockPos p : parts) {
                                    if (level.getBlockEntity(p) instanceof BarbedWireBlockEntity wire) {
                                        wire.setTeam(team);
                                        wire.setLinkedWires(parts);
                                    }
                                }
                            }
                        } else if (msg.structureId == 15) {
                            int cost = Structure.WALL_WIRE.cost;
                            List<BlockPos> wallParts = new ArrayList<>();
                            List<BlockPos> wireParts = new ArrayList<>();
                            boolean blocked = false;

                            for (int x = -1; x <= 1; x++) {
                                BlockPos pStep = getRelativePos(msg.pos, msg.rotation, x, 0, 0);
                                BlockPos pWall1 = getRelativePos(msg.pos, msg.rotation, x, 0, -1);
                                BlockPos pWall2 = getRelativePos(msg.pos, msg.rotation, x, 1, -1);
                                BlockPos pWire = getRelativePos(msg.pos, msg.rotation, x, 0, -2);
                                wallParts.add(pStep);
                                wallParts.add(pWall1);
                                wallParts.add(pWall2);
                                wireParts.add(pWire);
                            }

                            for (BlockPos p : wallParts) {
                                if (!canPlaceAt(level, p)) {
                                    blocked = true;
                                    break;
                                }
                            }

                            for (BlockPos p : wireParts) {
                                if (!canPlaceAt(level, p)) {
                                    blocked = true;
                                    break;
                                }
                            }

                            if (blocked) {
                                sendBlockedMessage(player);
                                return;
                            }
                            if (deniedInEnemyMain(player, level, team, isCreative, wallParts)
                                    || deniedInEnemyMain(player, level, team, isCreative, wireParts)) return;

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                                return;
                            }

                            if (!isCreative) {
                                consumeMaterials(level, msg.pos, team, cost);
                            }

                            BlockState wallState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(WallBlock.FACING, facing))
                                                    .setValue(WallBlock.CONSTRUCTED, false))
                                            .setValue(WallBlock.VALID, true);
                            BlockState wireState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.BARBED_WIRE_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(BarbedWireBlock.FACING, facing))
                                                    .setValue(BarbedWireBlock.CONSTRUCTED, false))
                                            .setValue(BarbedWireBlock.VALID, true);

                            for (BlockPos p : wallParts) {
                                level.setBlock(p, wallState, 3);
                            }

                            for (BlockPos p : wireParts) {
                                level.setBlock(p, wireState, 3);
                            }

                            for (BlockPos p : wallParts) {
                                setupWallEntity(level, p, team, true, wallParts);
                            }

                            for (BlockPos p : wireParts) {
                                if (level.getBlockEntity(p) instanceof BarbedWireBlockEntity wire) {
                                    wire.setTeam(team);
                                    wire.setLinkedWires(wireParts);
                                }
                            }
                        } else if (msg.structureId == 16) {
                            int cost = Structure.EMBRASURE.cost;
                            List<BlockPos> wallParts = new ArrayList<>();
                            List<BlockPos> slabParts = new ArrayList<>();
                            boolean blocked = false;

                            for (int x = -1; x <= 1; x++) {
                                for (int y = 0; y < 3; y++) {
                                    BlockPos p = getRelativePos(msg.pos, msg.rotation, x, y, 0);
                                    if (x == 0 && y == 1) {
                                        slabParts.add(p);
                                    } else {
                                        wallParts.add(p);
                                    }
                                }
                            }

                            for (BlockPos p : wallParts) {
                                if (!canPlaceAt(level, p)) {
                                    blocked = true;
                                    break;
                                }
                            }

                            for (BlockPos p : slabParts) {
                                if (!canPlaceAt(level, p)) {
                                    blocked = true;
                                    break;
                                }
                            }

                            if (blocked) {
                                sendBlockedMessage(player);
                                return;
                            }
                            if (deniedInEnemyMain(player, level, team, isCreative, wallParts)
                                    || deniedInEnemyMain(player, level, team, isCreative, slabParts)) return;

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                                return;
                            }

                            if (!isCreative) {
                                consumeMaterials(level, msg.pos, team, cost);
                            }

                            BlockState wallState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(WallBlock.FACING, facing))
                                                    .setValue(WallBlock.CONSTRUCTED, false))
                                            .setValue(WallBlock.VALID, true);
                            BlockState slabState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_SLAB_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(WallBlock.FACING, facing))
                                                    .setValue(WallBlock.CONSTRUCTED, false))
                                            .setValue(WallBlock.VALID, true);

                            for (BlockPos p : wallParts) {
                                level.setBlock(p, wallState, 3);
                            }

                            for (BlockPos p : slabParts) {
                                level.setBlock(p, slabState, 3);
                            }

                            List<BlockPos> allParts = new ArrayList<>(wallParts);
                            allParts.addAll(slabParts);
                            for (BlockPos p : allParts) {
                                setupWallEntity(level, p, team, true, allParts);
                            }
                        } else if (msg.structureId == 17) {
                            int cost = Structure.BUNKER.cost;
                            List<BlockPos> wallParts = new ArrayList<>();
                            boolean blocked = false;

                            for (int x = -1; x <= 1; x++) {
                                for (int y = 0; y <= 2; y++) {
                                    for (int z = -1; z <= 1; z++) {
                                        if (x == 0 && z == 0 && y < 2) {
                                            continue;
                                        }
                                        BlockPos p = getRelativePos(msg.pos, msg.rotation, x, y, z);
                                        if (!canPlaceAt(level, p)) {
                                            blocked = true;
                                            break;
                                        }
                                        wallParts.add(p);
                                    }
                                    if (blocked) break;
                                }
                                if (blocked) break;
                            }

                            if (blocked) {
                                sendBlockedMessage(player);
                                return;
                            }
                            if (deniedInEnemyMain(player, level, team, isCreative, wallParts)) return;

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                                return;
                            }

                            if (!isCreative) {
                                consumeMaterials(level, msg.pos, team, cost);
                            }

                            BlockState wallState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(WallBlock.FACING, facing))
                                                    .setValue(WallBlock.CONSTRUCTED, false))
                                            .setValue(WallBlock.VALID, true);
                            BlockState slabState =
                                    (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_SLAB_BLOCK.get())
                                                            .defaultBlockState()
                                                            .setValue(WallBlock.FACING, facing))
                                                    .setValue(WallBlock.CONSTRUCTED, false))
                                            .setValue(WallBlock.VALID, true);
                            int steps = ((-msg.rotation) / 90 % 4 + 4) % 4;

                            for (BlockPos p : wallParts) {
                                BlockPos rel = p.subtract(msg.pos);
                                boolean isNet = false;
                                Direction outwardFacing = Direction.NORTH;
                                if (rel.getX() == 0 && rel.getZ() == -1 && rel.getY() < 2) {
                                    isNet = true;
                                    outwardFacing = Direction.NORTH;
                                } else if (rel.getX() == 0 && rel.getZ() == 1 && rel.getY() == 1) {
                                    isNet = true;
                                    outwardFacing = Direction.SOUTH;
                                } else if (rel.getX() == -1 && rel.getZ() == 0 && rel.getY() == 1) {
                                    isNet = true;
                                    outwardFacing = Direction.WEST;
                                } else if (rel.getX() == 1 && rel.getZ() == 0 && rel.getY() == 1) {
                                    isNet = true;
                                    outwardFacing = Direction.EAST;
                                }

                                boolean isRoof = rel.getY() == 2;
                                level.setBlock(p, isRoof ? slabState : wallState, 3);

                                if (level.getBlockEntity(p) instanceof WallBlockEntity wall) {
                                    wall.setTeam(team);
                                    if (isNet) {
                                        Direction finalDir = outwardFacing;
                                        for (int i = 0; i < steps; i++) {
                                            finalDir = finalDir.getClockWise();
                                        }
                                        wall.setTransformTo("pwpwarfare:camo_net", finalDir.get2DDataValue());
                                    }
                                }
                            }

                            for (BlockPos p : wallParts) {
                                setupWallEntity(level, p, team, true, wallParts);
                            }
                        } else if (msg.structureId == 18) {
                            int cost = Structure.VEHICLE_STATION.cost;
                            if (!canPlaceAt(level, msg.pos)) {
                                sendBlockedMessage(player);
                                return;
                            }
                            // как в Squad: одна станция техники на ФОБ
                            if (!isCreative && stationAtFob(level, msg.pos, team)) {
                                com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.build.station_limit");
                                return;
                            }

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                                return;
                            }

                            BlockState state = (BlockState) ((Block) ModBlocks.VEHICLE_STATION_BLOCK.get())
                                    .defaultBlockState()
                                    .setValue(VehicleStationBlock.FACING, facing);
                            // материалы — только за поставленный блок
                            if (!level.setBlock(msg.pos, state, 3)) return;
                            if (!isCreative) {
                                consumeMaterials(level, msg.pos, team, cost);
                            }
                            WarfareWorldData data = WarfareWorldData.get(level);
                            data.structures.vehicleStations.removeIf(s -> s.pos.equals(msg.pos));
                            data.structures.vehicleStations.add(new WarfareWorldData.VehicleStationInfo(
                                    msg.pos, team, level.dimension().location().toString()));
                            data.setDirty();
                            PacketHandler.sendToAllClients(level, data);
                            if (level.getBlockEntity(msg.pos) instanceof VehicleStationBlockEntity supply) {
                                supply.setTeam(team);
                            }
                        } else if (structure == Structure.HAB) {
                            placeHab(player, level, msg.pos, team, facing, isCreative);
                        } else if (msg.structureId == 22) {
                            int cost = Structure.MORTAR.cost;
                            if (!canPlaceAt(level, msg.pos)) {
                                sendBlockedMessage(player);
                                return;
                            }

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                            } else {
                                BlockState state =
                                        (BlockState) ((BlockState) ((Block) ModBlocks.MORTAR_CONSTRUCTION_BLOCK.get())
                                                        .defaultBlockState()
                                                        .setValue(MortarConstructionBlock.FACING, facing))
                                                .setValue(MortarConstructionBlock.VALID, true);
                                if (level.setBlock(msg.pos, state, 3)) {
                                    if (!isCreative) {
                                        consumeMaterials(level, msg.pos, team, cost);
                                    }
                                    if (level.getBlockEntity(msg.pos) instanceof MortarConstructionBlockEntity mortar) {
                                        mortar.setTeam(team);
                                    }

                                    player.displayClientMessage(
                                            Component.translatable("pwpwarfare.msg.build.mortar_placed")
                                                    .withStyle(ChatFormatting.GREEN),
                                            true);
                                }
                            }
                        } else if (msg.structureId == 20 || msg.structureId == 21) {
                            placeGun(player, level, msg.pos, team, facing, structure, isCreative);
                        } else if (FcpEmplacements.of(structure) != null) {
                            placeFcp(player, level, msg.pos, team, facing, structure, isCreative);
                        } else if (msg.structureId == 23) {
                            int cost = Structure.TOW.cost;
                            if (!canPlaceAt(level, msg.pos)) {
                                sendBlockedMessage(player);
                                return;
                            }

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                            } else {
                                BlockState state =
                                        (BlockState) ((BlockState) ((Block) ModBlocks.TOW_CONSTRUCTION_BLOCK.get())
                                                        .defaultBlockState()
                                                        .setValue(TOWConstructionBlock.FACING, facing))
                                                .setValue(TOWConstructionBlock.VALID, true);
                                if (level.setBlock(msg.pos, state, 3)) {
                                    if (!isCreative) {
                                        consumeMaterials(level, msg.pos, team, cost);
                                    }
                                    if (level.getBlockEntity(msg.pos) instanceof TOWConstructionBlockEntity tow) {
                                        tow.setTeam(team);
                                    }

                                    player.displayClientMessage(
                                            Component.translatable("pwpwarfare.msg.build.tow_placed")
                                                    .withStyle(ChatFormatting.GREEN),
                                            true);
                                }
                            }
                        } else if (msg.structureId == 24
                                || msg.structureId == 25
                                || structure == Structure.DRONE_RELAY) {
                            // РЭБ, мини-РЭБ и ретранслятор связи дронов — один каркас (свойства mini/relay)
                            boolean relay = structure == Structure.DRONE_RELAY;
                            boolean mini = msg.structureId == 25;
                            int cost = relay
                                    ? WarfareConfig.RELAY_BUILD_COST.get()
                                    : mini
                                            ? (Integer) WarfareConfig.REB_MINI_BUILD_COST.get()
                                            : (Integer) WarfareConfig.REB_BUILD_COST.get();
                            if (relay
                                    && ForgeRegistries.ENTITY_TYPES.getValue(
                                                    new ResourceLocation(RebConstructionBlock.RELAY_ENTITY))
                                            == null) {
                                PlayerFeedback.deny(player, "pwpwarfare.msg.build.relay_unavailable");
                                return;
                            }
                            if (!canPlaceAt(level, msg.pos)) {
                                sendBlockedMessage(player);
                                return;
                            }

                            // Нельзя строить РЭБ внутри уже стоящей сущности РЭБ
                            // (визуал большой — сущность 1x2 хитбоксом не перекрывает место)
                            if (!rebAreaFree(level, msg.pos, mini)) {
                                PlayerFeedback.deny(player, "pwpwarfare.msg.build.reb_exists");
                                return;
                            }

                            if (relay) {
                                if (!isCreative
                                        && countTeamRelays(level, team) >= WarfareConfig.RELAY_MAX_PER_TEAM.get()) {
                                    PlayerFeedback.deny(
                                            player,
                                            "pwpwarfare.msg.build.relay_limit",
                                            WarfareConfig.RELAY_MAX_PER_TEAM.get());
                                    return;
                                }
                            } else if (!isCreative
                                    && countTeamRebs(level, team) >= (Integer) WarfareConfig.REB_MAX_PER_TEAM.get()) {
                                PlayerFeedback.deny(player, "pwpwarfare.msg.build.reb_limit");
                                return;
                            }

                            if (!isCreative && !hasMaterials(level, msg.pos, team, cost)) {
                                sendNoMaterialsMessage(player, cost);
                            } else {
                                BlockState state = (BlockState)
                                        ((BlockState) ((BlockState) ((Block) ModBlocks.REB_CONSTRUCTION_BLOCK.get())
                                                                .defaultBlockState()
                                                                .setValue(RebConstructionBlock.FACING, facing))
                                                        .setValue(RebConstructionBlock.VALID, true))
                                                .setValue(RebConstructionBlock.MINI, mini && !relay)
                                                .setValue(RebConstructionBlock.RELAY, relay);
                                if (level.setBlock(msg.pos, state, 3)) {
                                    if (!isCreative) {
                                        consumeMaterials(level, msg.pos, team, cost);
                                    }
                                    if (level.getBlockEntity(msg.pos) instanceof RebConstructionBlockEntity reb) {
                                        reb.setTeam(team);
                                    }

                                    player.displayClientMessage(
                                            Component.translatable(
                                                            relay
                                                                    ? "pwpwarfare.msg.build.relay_placed"
                                                                    : "pwpwarfare.msg.build.reb_placed")
                                                    .withStyle(ChatFormatting.GREEN),
                                            true);
                                }
                            }
                        }
                    }
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }

    // Проверяет, можно ли разместить блок в указанной позиции
    /** Каркас M2 или АГС-30: проверки те же, что у миномёта и ПТРК. */
    private static void placeGun(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            String team,
            Direction facing,
            Structure structure,
            boolean isCreative) {
        if (!canPlaceAt(level, pos)) {
            sendBlockedMessage(player);
            return;
        }
        if (!isCreative && !hasMaterials(level, pos, team, structure.cost)) {
            sendNoMaterialsMessage(player, structure.cost);
            return;
        }
        boolean m2 = structure == Structure.M2;
        BlockState state = m2
                ? ModBlocks.M2_CONSTRUCTION_BLOCK
                        .get()
                        .defaultBlockState()
                        .setValue(com.pigeostudios.pwp.warfare.block.M2ConstructionBlock.FACING, facing)
                        .setValue(com.pigeostudios.pwp.warfare.block.M2ConstructionBlock.VALID, true)
                : ModBlocks.AGS_CONSTRUCTION_BLOCK
                        .get()
                        .defaultBlockState()
                        .setValue(com.pigeostudios.pwp.warfare.block.AGSConstructionBlock.FACING, facing)
                        .setValue(com.pigeostudios.pwp.warfare.block.AGSConstructionBlock.VALID, true);
        if (!level.setBlock(pos, state, 3)) return;
        if (!isCreative) consumeMaterials(level, pos, team, structure.cost); // только за поставленный каркас
        if (level.getBlockEntity(pos) instanceof com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity be) {
            be.setTeam(team);
        } else if (level.getBlockEntity(pos)
                instanceof com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity be) {
            be.setTeam(team);
        }
        player.displayClientMessage(
                Component.translatable(m2 ? "pwpwarfare.msg.build.m2_placed" : "pwpwarfare.msg.build.ags_placed")
                        .withStyle(ChatFormatting.GREEN),
                true);
    }

    /** Каркас установки Frontline Combat Pack (АГС-17, «Корнет», ДШК): проверки те же, что у остальных установок. */
    private static void placeFcp(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            String team,
            Direction facing,
            Structure structure,
            boolean isCreative) {
        FcpEmplacements.Kind kind = FcpEmplacements.of(structure);
        if (kind == null) return;
        if (!FcpEmplacements.available()) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.build.fcp_missing");
            return;
        }
        if (!canPlaceAt(level, pos)) {
            sendBlockedMessage(player);
            return;
        }
        int cost = FcpEmplacements.cost(structure);
        if (!isCreative && !hasMaterials(level, pos, team, cost)) {
            sendNoMaterialsMessage(player, cost);
            return;
        }
        if (!level.setBlock(pos, FcpEmplacements.blockState(kind, facing, true), 3)) return;
        if (!isCreative) consumeMaterials(level, pos, team, cost); // только за поставленный каркас
        FcpEmplacements.setTeam(level, pos, team);
        player.displayClientMessage(
                Component.translatable(
                                "pwpwarfare.msg.build.fcp_placed",
                                Component.translatable("gui.pwpwarfare.radial.item." + structure.id()))
                        .withStyle(ChatFormatting.GREEN),
                true);
    }

    private static boolean canPlaceAt(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).canBeReplaced();
    }

    /**
     * Многоблочная постройка: {@code StructureRules} проверил мейн врага только в точке прицела — каждая клетка тоже не
     * в нём (иначе стена «краем» заходила в чужой мейн). Отказ — с причиной.
     */
    private static boolean deniedInEnemyMain(
            ServerPlayer player, ServerLevel level, String team, boolean creative, List<BlockPos> parts) {
        if (creative) return false;
        for (BlockPos p : parts) {
            if (com.pigeostudios.pwp.warfare.server.BuildConditions.inEnemyMain(level, p, team)) {
                PlayerFeedback.deny(player, StructureRules.ENEMY_MAIN);
                return true;
            }
        }
        return false;
    }

    /**
     * Спавн-бункер ФОБа (как в Squad, {@code FobSpawn}): только у своей достроенной рации и только там, где бункер нужен
     * (большой режим с логистикой); место 3×3 в два блока свободно; один на ФОБ — общее правило {@code StructureRules}.
     */
    private static void placeHab(
            ServerPlayer player, ServerLevel level, BlockPos pos, String team, Direction facing, boolean creative) {
        WarfareWorldData data = WarfareWorldData.get(level);
        if (!creative && !com.pigeostudios.pwp.warfare.server.FobSpawnService.habNeeded(data, team)) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.build.hab_not_needed");
            return;
        }
        WarfareWorldData.HubInfo fob = nearestOwnHub(level, pos, team);
        if (!creative && (fob == null || !fob.constructed)) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.build.hab_need_fob");
            return;
        }
        List<BlockPos> cells = new ArrayList<>();
        for (int[] c : com.pigeostudios.pwp.warfare.build.FobSpawn.habFootprint()) {
            BlockPos cell = pos.offset(c[0], c[1], c[2]);
            if (!canPlaceAt(level, cell)) {
                sendBlockedMessage(player);
                return;
            }
            cells.add(cell);
        }
        if (deniedInEnemyMain(player, level, team, creative, cells)) return;
        int cost = Structure.HAB.cost;
        if (!creative && !hasMaterials(level, pos, team, cost)) {
            sendNoMaterialsMessage(player, cost);
            return;
        }

        BlockState state =
                ((Block) ModBlocks.HAB_BLOCK.get()).defaultBlockState().setValue(VehicleStationBlock.FACING, facing);
        if (!level.setBlock(pos, state, 3)) return;
        if (!creative) consumeMaterials(level, pos, team, cost); // только за поставленный бункер
        data.structures.habs.removeIf(s -> s.pos.equals(pos));
        data.structures.habs.add(new WarfareWorldData.VehicleStationInfo(
                pos, team, level.dimension().location().toString()));
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        if (level.getBlockEntity(pos) instanceof VehicleStationBlockEntity hab) hab.setTeam(team);
    }

    /** Ближайшая своя рация в радиусе стройки (null — нет). */
    private static WarfareWorldData.HubInfo nearestOwnHub(ServerLevel level, BlockPos pos, String team) {
        double best = Math.pow(WarfareConfig.HUB_BUILD_RADIUS.get(), 2);
        String dim = level.dimension().location().toString();
        WarfareWorldData.HubInfo out = null;
        for (WarfareWorldData.HubInfo h : WarfareWorldData.get(level).structures.hubs) {
            if (h.team == null || !h.team.equalsIgnoreCase(team)) continue;
            if (h.dimension != null && !h.dimension.equals(dim)) continue;
            double d = h.pos.distSqr(pos);
            if (d <= best) {
                best = d;
                out = h;
            }
        }
        return out;
    }

    // Свободна ли зона для нового РЭБ: не пересекается ли с уже стоящей сущностью
    // reb/reb_mini (у сущностей маленький хитбокс 1x2, но визуал большой —
    // проверяем весь объём модели, иначе можно построить РЭБ внутри РЭБ).
    private static boolean rebAreaFree(ServerLevel level, BlockPos pos, boolean mini) {
        double half = mini ? 1.5 : 2.5;
        double height = mini ? 2.5 : 5.0;
        AABB area = new AABB(
                pos.getX() + 0.5 - half,
                pos.getY(),
                pos.getZ() + 0.5 - half,
                pos.getX() + 0.5 + half,
                pos.getY() + height,
                pos.getZ() + 0.5 + half);
        for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, area)) {
            ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            if (eid != null
                    && (eid.toString().equals("uncomplicatedfpv:reb")
                            || eid.toString().equals("uncomplicatedfpv:reb_mini")
                            || eid.toString().equals(RebConstructionBlock.RELAY_ENTITY))) {
                return false;
            }
        }
        return true;
    }

    // Считает построенные РЭБ/мини-РЭБ команды (лимит на команду).
    private static int countTeamRebs(ServerLevel level, String team) {
        int count = 0;
        for (net.minecraft.world.entity.Entity e : level.getEntities().getAll()) {
            String t = WarfareData.of(e).getString(WarfareKeys.VEHICLE_TEAM);
            if (t == null || t.isEmpty() || !t.equalsIgnoreCase(team)) continue;
            ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            if (eid != null
                    && (eid.toString().equals("uncomplicatedfpv:reb")
                            || eid.toString().equals("uncomplicatedfpv:reb_mini"))) {
                count++;
            }
        }
        return count;
    }

    // Готовые ретрансляторы связи дронов команды на карте (лимит на команду).
    private static int countTeamRelays(ServerLevel level, String team) {
        int count = 0;
        for (net.minecraft.world.entity.Entity e : level.getEntities().getAll()) {
            ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            if (eid == null || !eid.toString().equals(RebConstructionBlock.RELAY_ENTITY)) continue;
            String t = WarfareData.of(e).getString(WarfareKeys.VEHICLE_TEAM);
            if (t != null && t.equalsIgnoreCase(team)) count++;
        }
        return count; // каркасы держит лимит «один на ФОБ» (BuildConditions)
    }

    private static void sendBlockedMessage(ServerPlayer player) {
        PlayerFeedback.deny(player, "pwpwarfare.msg.build.blocked");
    }

    private static void sendNoMaterialsMessage(ServerPlayer player, int cost) {
        PlayerFeedback.deny(player, "pwpwarfare.msg.build.need_mats", cost);
    }

    private static BlockPos getRelativePos(BlockPos start, Direction facing) {
        return getRelativePos(start, facing, 1);
    }

    private static BlockPos getRelativePos(BlockPos start, Direction facing, int offset) {
        if (facing == Direction.NORTH) {
            return start.east(offset);
        } else if (facing == Direction.WEST) {
            return start.north(offset);
        } else if (facing == Direction.SOUTH) {
            return start.west(offset);
        } else {
            return facing == Direction.EAST ? start.south(offset) : start;
        }
    }

    // Смещение с учётом поворота структуры (x - вправо, y - вверх, z - вперёд от направления взгляда)
    private static BlockPos getRelativePos(BlockPos base, int rotation, int xOff, int yOff, int zOff) {
        int rot = (rotation % 360 + 360) % 360;
        if (rot == 90) {
            return base.offset(zOff, yOff, -xOff);
        } else if (rot == 180) {
            return base.offset(-xOff, yOff, -zOff);
        } else if (rot == 270) {
            return base.offset(-zOff, yOff, xOff);
        } else {
            return base.offset(xOff, yOff, zOff);
        }
    }

    private static void attemptBuildMulti(
            ServerPlayer player, ServerLevel level, List<BlockPos> parts, Direction facing, String team, int cost) {
        for (BlockPos p : parts) {
            if (!canPlaceAt(level, p)) {
                sendBlockedMessage(player);
                return;
            }
        }
        if (deniedInEnemyMain(player, level, team, player.isCreative(), parts)) return;

        if (!player.isCreative() && !hasMaterials(level, parts.get(0), team, cost)) {
            sendNoMaterialsMessage(player, cost);
        } else {
            if (!player.isCreative()) {
                consumeMaterials(level, parts.get(0), team, cost);
            }

            for (BlockPos p : parts) {
                BlockState state = (BlockState) ((BlockState) ((BlockState) ((Block) ModBlocks.WALL_BLOCK.get())
                                        .defaultBlockState()
                                        .setValue(WallBlock.FACING, facing))
                                .setValue(WallBlock.CONSTRUCTED, false))
                        .setValue(WallBlock.VALID, true);
                level.setBlock(p, state, 3);
            }

            for (BlockPos p : parts) {
                setupWallEntity(level, p, team, true, parts);
            }
        }
    }

    private static void setupWallEntity(
            ServerLevel level, BlockPos pos, String team, boolean multi, List<BlockPos> links) {
        if (level.getBlockEntity(pos) instanceof WallBlockEntity wall) {
            wall.setTeam(team);
            if (multi && links != null) {
                wall.setLinkedWalls(links);
            }
        }
    }

    // Проверяет, достаточно ли материалов у команды в радиусе строительства
    /** У ближайшего своего ФОБа (в радиусе стройки от {@code pos}) уже есть станция техники в его радиусе. */
    private static boolean stationAtFob(ServerLevel level, BlockPos pos, String team) {
        WarfareWorldData data = WarfareWorldData.get(level);
        double r2 = Math.pow(WarfareConfig.HUB_BUILD_RADIUS.get(), 2);
        WarfareWorldData.HubInfo fob = null;
        double best = r2;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (h.team == null || !h.team.equalsIgnoreCase(team)) continue;
            double d = h.pos.distSqr(pos);
            if (d <= best) {
                best = d;
                fob = h;
            }
        }
        if (fob == null) return false;
        for (WarfareWorldData.VehicleStationInfo s : data.structures.vehicleStations) {
            if (team.equalsIgnoreCase(s.team) && s.pos.distSqr(fob.pos) <= r2) return true;
        }
        return false;
    }

    private static boolean hasMaterials(ServerLevel level, BlockPos pos, String team, int cost) {
        int totalMaterials = 0;
        WarfareWorldData data = WarfareWorldData.get(level);
        String currentDim = level.dimension().location().toString();
        int hubRadius = (Integer) WarfareConfig.HUB_BUILD_RADIUS.get();
        double maxHubSq = hubRadius * hubRadius;

        for (WarfareWorldData.HubInfo hubInfo : data.structures.hubs) {
            if ((hubInfo.dimension == null || hubInfo.dimension.equals(currentDim))
                    && hubInfo.pos.distSqr(pos) <= maxHubSq
                    && level.isLoaded(hubInfo.pos)
                    && level.getBlockEntity(hubInfo.pos) instanceof HubBlockEntity hub
                    && (hub.getTeam().equalsIgnoreCase(team) || hub.getTeam().equals("NEUTRAL"))) {
                totalMaterials += hub.getMaterials();
            }
        }

        // как в Squad: строят только из стройки ФОБа (ящики больше не мини-ФОБ)
        return totalMaterials >= cost;
    }

    // Списание материалов из ящиков снабжения и хабов для оплаты строительства
    private static void consumeMaterials(ServerLevel level, BlockPos pos, String team, int cost) {
        int remainingToDeduct = cost;
        WarfareWorldData data = WarfareWorldData.get(level);
        String currentDim = level.dimension().location().toString();
        if (remainingToDeduct > 0) {
            int hubRadius = (Integer) WarfareConfig.HUB_BUILD_RADIUS.get();
            double maxHubSq = hubRadius * hubRadius;

            for (WarfareWorldData.HubInfo hubInfo : data.structures.hubs) {
                if (remainingToDeduct <= 0) {
                    break;
                }

                if ((hubInfo.dimension == null || hubInfo.dimension.equals(currentDim))
                        && hubInfo.pos.distSqr(pos) <= maxHubSq
                        && level.isLoaded(hubInfo.pos)
                        && level.getBlockEntity(hubInfo.pos) instanceof HubBlockEntity hub
                        && (hub.getTeam().equalsIgnoreCase(team)
                                || hub.getTeam().equals("NEUTRAL"))) {
                    int hMats = hub.getMaterials();
                    int take = Math.min(hMats, remainingToDeduct);
                    hub.consumeMaterials(take);
                    hubInfo.materials = hub.getMaterials();
                    data.setDirty();
                    remainingToDeduct -= take;
                }
            }
        }
    }
}
