package com.pigeostudios.pwp.warfare.events;

import static com.pigeostudios.pwp.warfare.events.GameLogicEvents.*;
import static com.pigeostudios.pwp.warfare.events.PlayerItemEvents.*;
import static com.pigeostudios.pwp.warfare.events.VehicleLossEvents.*;

import com.pigeostudios.pwp.warfare.data.state.PlayerWarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.server.MarkerManager;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.staging.StagingPackets;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.cosmetics.CosmeticService;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.Clone;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/**
 * Жизненный цикл игрока в матче: вход/выход, смерть, возрождение, клон после смерти, смена измерения, выход из отряда.
 *
 * <p>Вынесено из {@link GameLogicEvents} без изменения кода (этап 13 ROADMAP).
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class PlayerLifecycleEvents {
    private PlayerLifecycleEvents() {}

    @SubscribeEvent
    public static void onPlayerChangeDimension(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            SquadActions.leaveCurrentSquad(player, data);
            PacketHandler.syncSquadsAll(data.squadRegistry.squads);
            player.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.left_world_change")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    static String findRequiredPointName(
            WarfareWorldData.CapturePoint currentPoint, String team, WarfareWorldData data) {
        int currentPriority = team.equals("BLUE") ? currentPoint.bluePriority : currentPoint.redPriority;
        int requiredPriority = currentPriority - 1;
        if (requiredPriority < 1) {
            return "";
        }

        for (WarfareWorldData.CapturePoint p : data.match.capturePoints) {
            int pPriority = team.equals("BLUE") ? p.bluePriority : p.redPriority;
            if (pPriority == requiredPriority) {
                return p.name;
            }
        }

        return "Unknown";
    }

    private static boolean hasSide(ServerPlayer player) {
        String t = player.getTeam() != null ? player.getTeam().getName() : "";
        return t.equalsIgnoreCase("Blue") || t.equalsIgnoreCase("Red");
    }

    /**
     * Игрок без команды входит в точку появления мира, а у карт матча она бывает под рельефом (y = −64): он падал в
     * пустоту, умирал и вместо выбора команды видел экран смерти. Ставим его на поверхность в той же колонке.
     */
    private static void liftToSurface(ServerPlayer player, ServerLevel level) {
        if (!com.pwp.api.ServerRole.isMatchServer()) return;
        BlockPos at = player.blockPosition();
        level.getChunk(at.getX() >> 4, at.getZ() >> 4);
        int top = level.getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        if (top > level.getMinBuildHeight() && player.getY() < top) {
            player.teleportTo(at.getX() + 0.5, top, at.getZ() + 0.5);
        }
    }

    /** До выбора команды игрок в матче не участвует: урон по нему не проходит (кроме {@code /kill}). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTeamlessAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !com.pwp.api.ServerRole.isMatchServer()) return;
        if (com.pwp.api.bot.Bots.isBot(player) || hasSide(player)) return;
        if (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) return;
        event.setCanceled(true);
        // падение в пустоту урон уже не остановит — вернуть на поверхность
        if (player.getY() < player.serverLevel().getMinBuildHeight()) {
            player.fallDistance = 0F;
            BlockPos spawn = player.serverLevel().getSharedSpawnPos();
            player.teleportTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
            liftToSurface(player, player.serverLevel());
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerLoggedInEvent event) {
        if (!event.getEntity().level().isClientSide) {
            ServerPlayer player = (ServerPlayer) event.getEntity();
            if (!com.pwp.api.bot.Bots.isBot(player)) CosmeticService.loadForPlayer(player);
            PacketHandler.broadcastPlayerSkin(player);
            ServerLevel level = player.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            String loginTeam = player.getTeam() != null ? player.getTeam().getName() : "";
            if (!loginTeam.equalsIgnoreCase("Blue") && !loginTeam.equalsIgnoreCase("Red")) {
                // без команды роль из прошлого матча (данные игрока в мире-шаблоне) не переносится: выбор заново
                WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, "Unassigned");
                WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
            }
            KitUtil.syncMyKit(player);
            // вошедшему — сразу (состояние матча до отрядов и подготовки), остальным (счёт игроков, киты) —
            // склеенным пакетом в конце тика: десять входов за тик — одна рассылка, а не десять
            MatchSyncBatch.sendNow(player, data);
            sendSyncPacket(level, data);
            PacketHandler.syncSquadsTo(player, data.squadRegistry.squads);
            PacketHandler.syncDowned(player, false);
            MarkerManager.syncToPlayer(player);
            // без команды команду выбирает сам игрок: клиент открывает экран выбора (ClientStaging/SyncGameData)
            String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
            if (!teamName.equalsIgnoreCase("Blue") && !teamName.equalsIgnoreCase("Red")) {
                player.setGameMode(GameType.ADVENTURE);
                liftToSurface(player, level);
                // экран выбора команды открывается сам (ClientStaging), клавиша в тексте не нужна
                player.sendSystemMessage(
                        Component.translatable("pwpwarfare.team.choose").withStyle(ChatFormatting.GOLD));
            }
            StagingPackets.sendState(player, data);
            if (!data.match.isGameStarted
                    && !data.match.waitingActive
                    && com.pwp.api.security.PwpPermissions.isAdmin(player)) {
                player.sendSystemMessage(Component.translatable(
                                "pwpwarfare.admin.paused_hint", Component.keybind("key.pwp_core.admin_panel"))
                        .withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!event.getEntity().level().isClientSide) {
            ServerPlayer newPlayer = (ServerPlayer) event.getEntity();
            MatchStatsTracker.get().recordSpawn(newPlayer);
            String teamName = newPlayer.getTeam() != null ? newPlayer.getTeam().getName() : "";
            if (!teamName.equalsIgnoreCase("Blue") && !teamName.equalsIgnoreCase("Red")) {
                newPlayer.setGameMode(GameType.ADVENTURE);
            } else if (newPlayer.gameMode.getGameModeForPlayer() != GameType.CREATIVE) {
                newPlayer.setGameMode(GameType.SURVIVAL);
            }

            newPlayer.connection.send(new ClientboundPlayerAbilitiesPacket(newPlayer.getAbilities()));
            pendingRespawnLocations.remove(newPlayer.getUUID());
            pendingTeams.remove(newPlayer.getUUID());

            BlockPos spawnPos = pendingSpawnPositions.remove(newPlayer.getUUID());
            if (spawnPos != null) {
                newPlayer.teleportTo(
                        newPlayer.serverLevel(),
                        spawnPos.getX() + 0.5,
                        spawnPos.getY(),
                        spawnPos.getZ() + 0.5,
                        newPlayer.getYRot(),
                        0.0F);
            }

            ServerLevel level = newPlayer.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            if (data.match.isGameStarted) {
                ResupplyHandler.applyKitOnSpawn(newPlayer, data); // и атакующим в подготовке (как в Squad)
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide) {
            Entity entity = event.getEntity();
            if (entity instanceof ServerPlayer victim) {
                // «чем убит» (этап 10): смерть без нока; добивание/сдача из нока (GIVING_UP) — причина уже у клиента
                if (!WarfareData.of(victim).getBoolean(WarfareKeys.GIVING_UP))
                    com.pigeostudios.pwp.warfare.server.DeathInfoService.send(victim, event.getSource());
                Entity sourceEntity = event.getSource().getEntity();
                // снаряд (удар командира), мина, C4 — убийство хозяина, даже если он уже погиб
                ServerPlayer culprit =
                        com.pigeostudios.pwp.warfare.util.DamageOwner.of(event.getSource(), victim.server);
                if (culprit != null) sourceEntity = culprit;
                boolean byStrike = com.pigeostudios.pwp.warfare.server.StrikeShells.isStrike(
                        event.getSource().getDirectEntity());
                String weapon = event.getSource().getMsgId();

                // Прямое убийство игроком
                if (sourceEntity instanceof ServerPlayer killer) {
                    boolean isTeamkill = killer != victim
                            && killer.getTeam() != null
                            && victim.getTeam() != null
                            && killer.getTeam().isAlliedTo(victim.getTeam());

                    // за своего болванчика не наказывают: на них проверяют урон и медицину
                    if (!WarfareData.of(victim).getBoolean(WarfareKeys.IS_DOWNED)
                            && isTeamkill
                            && !byStrike
                            && !com.pwp.api.bot.Bots.isBot(victim)) {
                        DownedHandler.handleTeamkill(killer, victim);
                    }

                    if (killer == victim) {
                        MatchStatsTracker.get().recordDeathOnly(victim); // свой взрыв — не тимкилл
                    } else if (isTeamkill) {
                        MatchStatsTracker.get().recordTeamKill(killer, victim);
                    } else {
                        // мина: где сейчас хозяин — не дальность выстрела (не идёт в «самое дальнее убийство»)
                        double dist = com.pigeostudios.pwp.warfare.util.DamageOwner.isCharge(
                                        event.getSource().getDirectEntity())
                                ? 0
                                : killer.distanceTo(victim);
                        MatchStatsTracker.get().recordKill(killer, victim, weapon, dist);
                    }

                    // Убийство техникой
                } else if (sourceEntity != null && WarfareData.of(sourceEntity).contains(WarfareKeys.VEHICLE_TEAM)) {
                    List<Entity> passengers = sourceEntity.getPassengers();
                    String vTeam = WarfareData.of(sourceEntity).getString(WarfareKeys.VEHICLE_TEAM);
                    boolean enemyVehicle = victim.getTeam() == null
                            || !victim.getTeam().getName().equalsIgnoreCase(vTeam);
                    if (enemyVehicle
                            && !passengers.isEmpty()
                            && passengers.get(0) instanceof ServerPlayer driver
                            && driver != victim) {
                        MatchStatsTracker.get().recordVehicleKill(driver, victim);
                    } else {
                        MatchStatsTracker.get().recordDeathOnly(victim);
                    }

                    // Смерть через downed system (forceGiveUp/bleed out)
                } else {
                    // getKillCredit: сдался/истёк кровью — forceGiveUp ставит нокнувшего врага в lastHurtByPlayer
                    // (lastHurtByMob через 5 с после попадания уже стёрт ванилой)
                    net.minecraft.world.entity.LivingEntity lastAttacker = victim.getKillCredit();
                    boolean enemyAttacker = lastAttacker instanceof ServerPlayer a
                            && a != victim
                            && (a.getTeam() == null || !a.getTeam().isAlliedTo(victim.getTeam()));
                    boolean allyKnocker = lastAttacker instanceof ServerPlayer a
                            && a != victim
                            && a.getTeam() != null
                            && victim.getTeam() != null
                            && a.getTeam().isAlliedTo(victim.getTeam());
                    if (allyKnocker && lastAttacker instanceof ServerPlayer killer) {
                        // как в Squad: уложил своего (или добил лежачего) — он умер, тимкилл твой, даже если
                        // сдался или истёк кровью; удар командира и болванчик — без лестницы, как при сразу-смерти
                        boolean strike = WarfareData.of(victim).getBoolean(WarfareKeys.KNOCKED_BY_STRIKE);
                        if (!strike && !com.pwp.api.bot.Bots.isBot(victim)) {
                            DownedHandler.handleTeamkill(killer, victim);
                        }
                        MatchStatsTracker.get().recordTeamKill(killer, victim);
                    } else if (enemyAttacker && lastAttacker instanceof ServerPlayer killer) {
                        // как в Squad: нокнул — убийство твоё, даже если сам уже погиб; дальность — с момента нока
                        double dist = WarfareData.of(victim).contains(WarfareKeys.KNOCKED_DISTANCE)
                                ? WarfareData.of(victim).getDouble(WarfareKeys.KNOCKED_DISTANCE)
                                : killer.isAlive() ? killer.distanceTo(victim) : 0;
                        MatchStatsTracker.get().recordKill(killer, victim, "knockout", dist);
                    } else {
                        // врага рядом нет — только смерть (не убийство и не очки)
                        MatchStatsTracker.get().recordDeathOnly(victim);
                    }
                }

                MatchStatsTracker.get().recordDeath(victim);
                // отсчёт таймера возрождения — с момента смерти на сервере
                com.pigeostudios.pwp.warfare.network.PacketRespawnRequest.recordDeath(victim);
                processEntityLoss(victim);
                WarfareData.of(victim).putBoolean(WarfareKeys.IS_DOWNED, false);
                if (WarfareData.of(victim).getBoolean(WarfareKeys.GIVING_UP)) {
                    return;
                }
            } else if (WarfareData.of(entity).contains(WarfareKeys.TICKET_PENALTY)) {
                Entity sourceEntity = event.getSource().getEntity();
                Entity vehicleDestroyer = null;

                if (sourceEntity instanceof ServerPlayer destroyer) {
                    vehicleDestroyer = destroyer;
                } else if (sourceEntity != null && WarfareData.of(sourceEntity).contains(WarfareKeys.VEHICLE_TEAM)) {
                    List<Entity> passengers = sourceEntity.getPassengers();
                    if (!passengers.isEmpty() && passengers.get(0) instanceof ServerPlayer driver) {
                        vehicleDestroyer = driver;
                    }
                } else if (sourceEntity instanceof net.minecraft.world.entity.projectile.Projectile proj) {
                    Entity owner = proj.getOwner();
                    if (owner instanceof ServerPlayer shooter) {
                        vehicleDestroyer = shooter;
                    }
                }

                if (vehicleDestroyer == null && WarfareData.of(entity).contains(WarfareKeys.LAST_DAMAGER)) {
                    String lastUuid = WarfareData.of(entity).getString(WarfareKeys.LAST_DAMAGER);
                    if (event.getEntity().level() != null) {
                        net.minecraft.server.level.ServerLevel sl = (net.minecraft.server.level.ServerLevel)
                                event.getEntity().level();
                        Entity lastPlayer = sl.getEntity(java.util.UUID.fromString(lastUuid));
                        if (lastPlayer instanceof ServerPlayer lp) {
                            vehicleDestroyer = lp;
                        }
                    }
                }

                if (vehicleDestroyer instanceof ServerPlayer vd) {
                    MatchStatsTracker.get().recordVehicleDestroyed(vd, entity);
                }

                processEntityLoss(entity);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerClone(Clone event) {
        ServerPlayer oldPlayer = (ServerPlayer) event.getOriginal();
        ServerPlayer newPlayer = (ServerPlayer) event.getEntity();
        // capability старого игрока после клона инвалидирована — оживляем на время копирования.
        // Смерть: переживает только PlayerCloneRules.SURVIVE_DEATH; возврат из Энда — всё.
        oldPlayer.reviveCaps();
        try {
            PlayerWarfareData.copyOnClone(oldPlayer, newPlayer, event.isWasDeath());
        } finally {
            oldPlayer.invalidateCaps();
        }
        // Нок не переживает пересоздание игрока ни в каком случае (как и раньше)
        WarfareData.of(newPlayer).putBoolean(WarfareKeys.IS_DOWNED, false);
        WarfareData.of(newPlayer).remove(WarfareKeys.GIVING_UP);
        WarfareData.of(newPlayer).remove(WarfareKeys.DOWNED_YAW);
        WarfareData.of(newPlayer).remove(WarfareKeys.DOWNED_PITCH);
        WarfareData.of(newPlayer).putLong(WarfareKeys.LAST_REVIVE_TIME, 0L);
        PacketHandler.syncDowned(newPlayer, false);

        if (event.isWasDeath()) {
            String teamName = oldPlayer.getTeam() != null ? oldPlayer.getTeam().getName() : null;
            if (teamName != null) {
                Scoreboard scoreboard = newPlayer.getScoreboard();
                PlayerTeam pTeam = scoreboard.getPlayerTeam(teamName);
                if (pTeam != null) {
                    scoreboard.addPlayerToTeam(newPlayer.getScoreboardName(), pTeam);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide) {
            ServerPlayer player = (ServerPlayer) event.getEntity();
            com.pigeostudios.pwp.warfare.server.AfkTicker.forget(player);
            com.pigeostudios.pwp.warfare.server.VehicleActionService.forget(player);
            com.pigeostudios.pwp.warfare.server.TacticalActions.forget(player);
            com.pigeostudios.pwp.warfare.server.DragService.forget(player);
            com.pigeostudios.pwp.warfare.server.MapSyncService.forget(player.getUUID());
            ServerLevel level = player.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            // убранный болванчик не «вышел из боя»: без тикета, отряд и кит — как до старта
            if (data.match.isGameStarted && !com.pwp.api.bot.Bots.isBot(player)) {
                // перезаход в идущий бой сохраняет отряд; вышел живым или в ноке — это смерть с потерей тикета
                // (как в Squad): при возврате — экран смерти и деплой
                String team = com.pigeostudios.pwp.warfare.util.Teams.of(player);
                boolean dies = com.pigeostudios.pwp.warfare.match.LeaveRules.countsAsDeath(
                        true,
                        com.pigeostudios.pwp.warfare.server.MatchShutdown.returningToLobby()
                                || !player.server.isRunning(),
                        player.isAlive(),
                        player.isSpectator() || player.isCreative(),
                        team.equalsIgnoreCase("BLUE") || team.equalsIgnoreCase("RED"),
                        com.pigeostudios.pwp.warfare.staging.StagingService.inOwnMain(player, data));
                if (dies) {
                    // и на паузе: выход из боя — смерть, как вне паузы (урон паузы её не отменяет)
                    if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                        DownedHandler.forceGiveUp(player, true);
                    } else {
                        WarfareData.of(player).putBoolean(WarfareKeys.GIVING_UP, true);
                        MatchPauseGuard.killThroughPause(player);
                    }
                }
                return;
            }

            SquadActions.leaveCurrentSquad(player, data);
            WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, "Unassigned");
            WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
            player.getInventory().clearContent();
            ResupplyHandler.clearCurios(player);
            player.inventoryMenu.broadcastChanges();
            data.setDirty();
            PacketHandler.syncSquadsAll(data.squadRegistry.squads);
        }
    }
}
