package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlock;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RallyPointBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlock;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет действий с радиостанцией: установка точки сбора, строительство хабов и техники
// Отправляется лидерами отрядов при использовании радио
public class PacketRadioAction {
    private final int actionId;

    public PacketRadioAction(int actionId) {
        this.actionId = actionId;
    }

    public static void encode(PacketRadioAction msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.actionId);
    }

    public static PacketRadioAction decode(FriendlyByteBuf buf) {
        return new PacketRadioAction(buf.readInt());
    }

    // Обрабатывает действие радио: actionId 0 - точка сбора, остальные - строительство
    public static void handle(PacketRadioAction msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                // пауза, нок, смерть, наблюдатель — как у PacketBuildRequest: ралли и ФОБ не ставятся
                // (проверка безопасности 13.12)
                if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) {
                    PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
                    return;
                }
                if (player.isDeadOrDying()
                        || player.isSpectator()
                        || com.pigeostudios.pwp.warfare.util.Downed.is(player)) return;
                ServerLevel currentLevel = player.serverLevel();
                WarfareWorldData data = WarfareWorldData.get(currentLevel);
                // как в PacketBuildRequest: пауза, смерть, нок, наблюдатель — рацией не пользуются (клиенту не
                // доверять: меню могло остаться открытым). Рация в руке не нужна — лидер ставит ралли и ФОБ из
                // тактической радиалки без неё, как в Squad (право — только лидерство ниже)
                if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) {
                    PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
                    return;
                }
                if (player.isSpectator()) return;
                if (!player.isAlive() || player.isDeadOrDying()) {
                    PlayerFeedback.deny(player, "pwpwarfare.take_kit.dead");
                    return;
                }
                if (com.pigeostudios.pwp.warfare.util.Downed.is(player)) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.radio.downed");
                    return;
                }
                // как в Squad: ралли и ФОБ — после старта боя (в подготовке «Вторжения» бой уже идёт)
                if (!data.match.isGameStarted && !player.isCreative()) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.match.not_started");
                    return;
                }
                String pName = player.getScoreboardName();
                WarfareWorldData.Squad playerSquad = null;
                boolean isLeader = false;

                for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                    if (s.members.contains(pName)) {
                        playerSquad = s;
                        if (s.leader.equals(pName)) {
                            isLeader = true;
                        }
                        break;
                    }
                }

                if (!player.isCreative()) {
                    if (player.getTeam() == null) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.radio.need_team");
                        return;
                    }

                    if (playerSquad == null) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.radio.need_squad");
                        return;
                    }

                    if (!isLeader) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.radio.need_leader");
                        return;
                    }
                }

                long currentGameTime = GameClock.worldTicks(currentLevel);
                if (msg.actionId == 0) {
                    // креатив проходит проверки выше и без отряда — ралли без отряда не бывает
                    if (playerSquad == null) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.radio.need_squad");
                        return;
                    }
                    long lastUse = playerSquad.nextRallyAvailableTick;
                    if (currentGameTime < lastUse && !player.isCreative()) {
                        long timeLeft = (lastUse - currentGameTime) / 20L;
                        PlayerFeedback.deny(player, "pwpwarfare.msg.radio.rally_cooldown", timeLeft);
                        return;
                    }

                    String team = "NEUTRAL";
                    if (player.getTeam() != null) {
                        String rawTeamName = player.getTeam().getName();
                        if (rawTeamName.equalsIgnoreCase("Blue")) {
                            team = "BLUE";
                        } else if (rawTeamName.equalsIgnoreCase("Red")) {
                            team = "RED";
                        }
                    }

                    if (team.equals("NEUTRAL") && player.isCreative()) {
                        team = "BLUE";
                    }

                    if (trySpawnRally(player, currentLevel, team, playerSquad, data)) {
                        playerSquad.nextRallyAvailableTick = currentGameTime + 6000L;
                        player.displayClientMessage(
                                Component.translatable("pwpwarfare.msg.radio.rally_deployed")
                                        .withStyle(ChatFormatting.GREEN),
                                true);
                    } else {
                        playerSquad.nextRallyAvailableTick = currentGameTime + 300L;
                    }

                    data.setDirty();
                    PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                } else {
                    handleConstructionLogic(msg.actionId, player, currentLevel, data);
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }

    // Обработка строительства: хаб (actionId=14) и чертежи техники (20-23)
    private static void handleConstructionLogic(
            int actionId, ServerPlayer player, ServerLevel level, WarfareWorldData data) {
        BlockPos targetPos = player.blockPosition();
        if (!level.getBlockState(targetPos).canBeReplaced() && actionId != 14) {
            targetPos = targetPos.relative(player.getDirection());
        }

        if (actionId == 14) {
            String playerTeam =
                    player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NEUTRAL";
            long hubCount = data.structures.hubs.stream()
                    .filter(h -> h.team.equalsIgnoreCase(playerTeam))
                    .count();
            // лимит ФОБов — свой у дивизии команды (фича 8 AAS), иначе базовый maxHubsPerTeam
            int fobLimit = data.divisionParams(playerTeam).fobLimit(WarfareConfig.MAX_HUBS_PER_TEAM.get());
            if (hubCount >= fobLimit && !player.isCreative()) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.radio.fob_limit");
                return;
            }

            // как в Squad: ФОБ не в мейне (ни в своём, ни во вражеском) и не у границы своего мейна (FobPlacement)
            if (!player.isCreative()) {
                java.util.List<com.pigeostudios.pwp.warfare.match.FobPlacement.Zone> zones =
                        new java.util.ArrayList<>();
                for (WarfareWorldData.MainProtectionZone z : data.structures.mainZones) {
                    zones.add(new com.pigeostudios.pwp.warfare.match.FobPlacement.Zone(
                            z.team != null && z.team.equalsIgnoreCase(playerTeam),
                            "CYLINDER".equalsIgnoreCase(z.shape),
                            z.area.minX,
                            z.area.minZ,
                            z.area.maxX,
                            z.area.maxZ));
                }
                var where = com.pigeostudios.pwp.warfare.match.FobPlacement.check(
                        targetPos.getX() + 0.5, targetPos.getZ() + 0.5, zones);
                if (where != com.pigeostudios.pwp.warfare.match.FobPlacement.Verdict.OK) {
                    com.pwp.api.util.PlayerFeedback.deny(
                            player,
                            "pwpwarfare.msg.radio.fob_" + where.name().toLowerCase(java.util.Locale.ROOT),
                            com.pigeostudios.pwp.warfare.match.FobPlacement.OWN_MAIN_BUFFER);
                    return;
                }
            }

            // малые режимы («Плацдарм», «Стычка») — ближе (SmallModeRules), участок маленький
            String mode = data.match.gameMode;

            // как в Squad: радио ставят с отрядом — рядом нужны свои бойцы (FobPlacement.matesNeeded)
            if (!player.isCreative()) {
                int need = com.pigeostudios.pwp.warfare.match.FobPlacement.matesNeeded(
                        com.pwp.api.progress.RoleRank.roleKey(
                                com.pigeostudios.pwp.warfare.events.KitUtil.getEffectiveKit(player)),
                        com.pwp.api.match.GameModes.isSmall(mode) || com.pwp.api.match.GameModes.isTraining(mode));
                int squadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
                int r = com.pigeostudios.pwp.warfare.match.FobPlacement.MATES_RADIUS;
                long near = need == 0
                        ? 0
                        : level.getEntitiesOfClass(ServerPlayer.class, new AABB(targetPos).inflate(r)).stream()
                                .filter(p -> p != player
                                        && !p.isSpectator()
                                        && p.isAlive()
                                        && !com.pigeostudios.pwp.warfare.util.Downed.is(p))
                                .filter(p -> squadId != 0
                                        && WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID) == squadId
                                        && p.getTeam() == player.getTeam())
                                .count();
                if (near < need) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.radio.fob_need_mates", need, r);
                    return;
                }
            }
            int minHub = com.pigeostudios.pwp.warfare.match.SmallModeRules.minHubDistance(
                    mode, WarfareConfig.MIN_HUB_DISTANCE.get());
            for (WarfareWorldData.HubInfo existingHub : data.structures.hubs) {
                if (existingHub.team.equalsIgnoreCase(playerTeam)
                        && existingHub.pos.distSqr(targetPos) < (double) minHub * minHub) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.radio.fob_too_close");
                    return;
                }
            }

            // как в Squad: радио ставят у своей логистики (грузовик в 30 блоках), ящик больше не нужен; если у команды
            // в этом матче логистики нет совсем («Разминка», дивизия без снабжения) — радио ставится без грузовика
            // (SmallModeRules.fobNeedsLogistics)
            boolean logistics = data.vehicles.teamHasLogistics(playerTeam);
            if (com.pigeostudios.pwp.warfare.match.SmallModeRules.fobNeedsLogistics(
                            WarfareConfig.HUB_PLACEMENT_REQUIRES_CRATE.get(), logistics)
                    && !player.isCreative()) {
                AABB area = new AABB(targetPos).inflate(30.0);
                boolean truck = !level.getEntities(
                                (net.minecraft.world.entity.Entity) null,
                                area,
                                e -> com.pigeostudios.pwp.warfare.server.LogisticsService.isTruck(e)
                                        && WarfareData.of(e)
                                                .getString(WarfareKeys.VEHICLE_TEAM)
                                                .equalsIgnoreCase(playerTeam))
                        .isEmpty();
                if (!truck) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.radio.fob_need_truck");
                    return;
                }
            }

            level.setBlock(targetPos, ((Block) ModBlocks.HUB_BLOCK.get()).defaultBlockState(), 3);
            if (level.getBlockEntity(targetPos) instanceof HubBlockEntity hubEntity) {
                hubEntity.setTeam(playerTeam);
                level.sendBlockUpdated(targetPos, level.getBlockState(targetPos), level.getBlockState(targetPos), 3);
            }

            WarfareWorldData.HubInfo placed = new WarfareWorldData.HubInfo(
                    targetPos, playerTeam, false, level.dimension().location().toString());
            placed.owner = player.getStringUUID();
            data.structures.hubs.add(placed);
            // без логистики запас привезти некому — новый ФОБ сразу с запасом одного грузовика
            int start = com.pigeostudios.pwp.warfare.match.SmallModeRules.fobStartSupply(logistics);
            if (start > 0 && level.getBlockEntity(targetPos) instanceof HubBlockEntity hub) {
                hub.addMaterials(start);
                hub.addAmmo(start);
            }
            data.setDirty();
            PacketHandler.sendToAllClients(level, data);
            player.displayClientMessage(
                    Component.translatable("pwpwarfare.msg.radio.fob_placed").withStyle(ChatFormatting.GREEN), true);
        } else if (actionId == 22) {
            placeBlueprint(
                    level,
                    targetPos,
                    player,
                    (BlockState) ((Block) ModBlocks.MORTAR_CONSTRUCTION_BLOCK.get())
                            .defaultBlockState()
                            .setValue(
                                    MortarConstructionBlock.FACING,
                                    player.getDirection().getOpposite()),
                    "mortar");
        } else if (actionId == 23) {
            placeBlueprint(
                    level,
                    targetPos,
                    player,
                    (BlockState) ((Block) ModBlocks.TOW_CONSTRUCTION_BLOCK.get())
                            .defaultBlockState()
                            .setValue(
                                    TOWConstructionBlock.FACING,
                                    player.getDirection().getOpposite()),
                    "tow");
        }
    }

    private static void placeBlueprint(
            ServerLevel level, BlockPos pos, ServerPlayer player, BlockState state, String name) {
        if (level.getBlockState(pos).isAir() || level.getBlockState(pos).canBeReplaced()) {
            level.setBlock(pos, state, 3);
            BlockEntity be = level.getBlockEntity(pos);
            String pTeam = player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
            if (be instanceof M2ConstructionBlockEntity m2) {
                m2.setTeam(pTeam);
            } else if (be instanceof AGSConstructionBlockEntity ags) {
                ags.setTeam(pTeam);
            } else if (be instanceof MortarConstructionBlockEntity mortar) {
                mortar.setTeam(pTeam);
            } else if (be instanceof TOWConstructionBlockEntity tow) {
                tow.setTeam(pTeam);
            }

            player.displayClientMessage(
                    Component.translatable(
                                    "pwpwarfare.msg.radio.blueprint_placed",
                                    Component.translatable("pwpwarfare.msg.radio.structure." + name))
                            .withStyle(ChatFormatting.GREEN),
                    true);
        }
    }

    // Пытается разместить точку сбора отряда: проверяет дистанцию до точек,
    // наличие врагов и союзников поблизости
    private static boolean trySpawnRally(
            ServerPlayer player, ServerLevel level, String team, WarfareWorldData.Squad squad, WarfareWorldData data) {
        BlockPos pos = player.blockPosition();

        // как в Squad: в защищённой зоне мейна (своего и вражеского) ралли нет — иначе ралли на краю вражеского мейна
        // давало спавн вплотную к нему (выбежать за 10 с отсчёта), а в своём — бесполезный второй мейн
        if (!player.isCreative()) {
            for (WarfareWorldData.MainProtectionZone z : data.structures.mainZones) {
                if (z.isInside(Vec3.atBottomCenterOf(pos))) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.radio.rally_in_main");
                    return false;
                }
            }
        }

        // малые режимы («Плацдарм»: точки в ~250 блоках) — ралли ближе к точкам (SmallModeRules)
        int minRally = com.pigeostudios.pwp.warfare.match.SmallModeRules.minRallyPointDistance(
                data.match.gameMode, WarfareConfig.MIN_RALLY_POINT_DISTANCE.get());
        for (WarfareWorldData.CapturePoint point : data.match.capturePoints) {
            Vec3 center = point.area.getCenter();
            // по горизонтали: центр зоны точки по Y — середина столба (-64..100), 3D-дистанция занижала запрет
            double dx = pos.getX() + 0.5 - center.x;
            double dz = pos.getZ() + 0.5 - center.z;
            if (dx * dx + dz * dz < (double) minRally * minRally) {
                PlayerFeedback.deny(
                        player, "pwpwarfare.msg.radio.too_close_point", (int) Math.sqrt(dx * dx + dz * dz), minRally);
                return false;
            }
        }

        int checkRadius = (Integer) WarfareConfig.RALLY_BLOCK_RADIUS.get();
        AABB enemyBox = new AABB(pos).inflate(checkRadius);

        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, enemyBox)) {
            // мёртвый и раненый враг ралли не блокируют — как у уже стоящего ралли (GameLogicEvents.getEnemyCount)
            if (!p.isSpectator()
                    && p.isAlive()
                    && !com.pigeostudios.pwp.warfare.util.Downed.is(p)
                    && p.getTeam() != null
                    && !p.getTeam().getName().equalsIgnoreCase(team)) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.radio.enemies_near");
                return false;
            }
        }

        int playerSquadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
        AABB squadBox = new AABB(pos).inflate(5.0);
        int squadMatesNearby = 0;

        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, squadBox)) {
            // как в Squad: считаются только живые и не раненые бойцы отряда
            if (p != player && !p.isSpectator() && p.isAlive() && !com.pigeostudios.pwp.warfare.util.Downed.is(p)) {
                int otherSquadId = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
                if (playerSquadId != 0 && otherSquadId == playerSquadId) {
                    squadMatesNearby++;
                }
            }
        }

        if (squadMatesNearby < 1 && !player.isCreative()) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.radio.need_member");
            return false;
        }

        if (squad.rallyPos != null && level.isLoaded(squad.rallyPos)) {
            if (level.getBlockEntity(squad.rallyPos) instanceof RallyPointBlockEntity rbe) {
                rbe.isDecay = true;
            }

            level.removeBlock(squad.rallyPos, false);
        }

        BlockState rallyState = team.equals("BLUE")
                ? ((Block) ModBlocks.BLUE_RALLY_BLOCK.get()).defaultBlockState()
                : ((Block) ModBlocks.RED_RALLY_BLOCK.get()).defaultBlockState();
        level.setBlock(pos, rallyState, 3);
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof RallyPointBlockEntity rbe) {
            rbe.setSquadId(squad.id);
        }

        squad.rallyPos = pos;
        squad.rallyOwner = player.getStringUUID();
        squad.rallyDimension = level.dimension().location().toString();
        com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get().recordRallyPlaced(player);
        squad.rallyExpiryTick = GameClock.worldTicks(level) + 12000L;
        if (be instanceof RallyPointBlockEntity rbe) {
            rbe.setExpiryTick(squad.rallyExpiryTick);
        }

        // «Ралли развёрнуто» пишет вызывающий код (раньше строка приходила дважды)
        if (team.equals("BLUE")) {
            data.structures.blueRallies.add(pos);
        } else {
            data.structures.redRallies.add(pos);
        }

        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        PacketHandler.syncSquadsAll(data.squadRegistry.squads);
        return true;
    }
}
