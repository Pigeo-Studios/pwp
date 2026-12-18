package com.pigeostudios.pwp.warfare.events;

import static com.pigeostudios.pwp.warfare.events.GameLogicEvents.*;
import static com.pigeostudios.pwp.warfare.events.PlayerItemEvents.*;
import static com.pigeostudios.pwp.warfare.events.PlayerLifecycleEvents.*;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/**
 * Потеря техники: сущность ушла из мира (уничтожена/деспавн) — тикеты, обломки, перезапуск спавнера.
 *
 * <p>Вынесено из {@link GameLogicEvents} без изменения кода (этап 13 ROADMAP).
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class VehicleLossEvents {
    private VehicleLossEvents() {}

    @SubscribeEvent
    public static void onEntityRemove(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) {
            Entity entity = event.getEntity();
            // пули, снаряды, предметы, опыт уходят из мира сотнями в секунду — это не техника и не мина
            if (!(entity instanceof LivingEntity) && !transient_(entity)) {
                RemovalReason reason = entity.getRemovalReason();
                if (reason != null && (reason == RemovalReason.KILLED || reason == RemovalReason.DISCARDED)) {
                    // Check if this was a tagged vehicle with a known last damager
                    if (WarfareData.of(entity).contains(WarfareKeys.TICKET_PENALTY)
                            && WarfareData.of(entity).contains(WarfareKeys.LAST_DAMAGER)) {
                        String lastUuid = WarfareData.of(entity).getString(WarfareKeys.LAST_DAMAGER);
                        net.minecraft.server.level.ServerLevel sl =
                                (net.minecraft.server.level.ServerLevel) event.getLevel();
                        Entity lastPlayer = sl.getEntity(java.util.UUID.fromString(lastUuid));
                        if (lastPlayer instanceof ServerPlayer destroyer) {
                            MatchStatsTracker.get().recordVehicleDestroyed(destroyer, entity);
                        }
                    }
                    processEntityLoss(entity);
                    // машина или мина ушла насовсем — её id метки карты больше не нужен (выгрузка чанка сюда не
                    // попадает: у неё причина UNLOADED_TO_CHUNK)
                    com.pigeostudios.pwp.warfare.server.MapSyncService.forget(entity.getUUID());
                }
            }
        }
    }

    /** Короткоживущая сущность (снаряд, предмет, опыт, облако, дисплей) — не техника: учёт потери не нужен. */
    private static boolean transient_(Entity e) {
        return e instanceof net.minecraft.world.entity.projectile.Projectile
                || e instanceof net.minecraft.world.entity.item.ItemEntity
                || e instanceof net.minecraft.world.entity.ExperienceOrb
                || e instanceof net.minecraft.world.entity.AreaEffectCloud
                || e instanceof net.minecraft.world.entity.Display
                || e instanceof net.minecraft.world.entity.Marker;
    }

    static void processEntityLoss(Entity entity) {
        if (entity.level() != null && entity.level().getServer() != null) {
            ServerLevel level = (ServerLevel) entity.level();
            WarfareWorldData data = WarfareWorldData.get(level);
            boolean markerRemoved = data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(entity.getUUID()));
            data.removeApprovedDrivers(entity.getUUID());
            if (data.match.isGameStarted && data.match.blueTickets > 0 && data.match.redTickets > 0) {
                boolean ticketsChanged = false;
                if (entity instanceof ServerPlayer player && player.getTeam() != null) {
                    String teamName = player.getTeam().getName();
                    boolean isInSetupAttacker =
                            data.match.invasionSetupActive && !teamName.equalsIgnoreCase(data.match.invasionDefender);
                    if (!isInSetupAttacker) {
                        // как в Squad: командир стоит команде вдвое дороже рядового
                        int cost = data.match.ticketCost(com.pigeostudios.pwp.warfare.match.DeathTickets.cost(
                                data.match.deathTicketCost,
                                com.pigeostudios.pwp.warfare.server.MarkerManager.isCommander(player, teamName)));
                        if (teamName.equalsIgnoreCase("Blue")) {
                            data.match.blueTickets = Math.max(0, data.match.blueTickets - cost);
                            ticketsChanged = true;
                        } else if (teamName.equalsIgnoreCase("Red")) {
                            data.match.redTickets = Math.max(0, data.match.redTickets - cost);
                            ticketsChanged = true;
                        }
                    }
                }

                if (WarfareData.of(entity).contains(WarfareKeys.TICKET_PENALTY)) {
                    String vTeam = WarfareData.of(entity).getString(WarfareKeys.VEHICLE_TEAM);
                    boolean isInSetupAttackerVehicle =
                            data.match.invasionSetupActive && !vTeam.equalsIgnoreCase(data.match.invasionDefender);
                    if (!isInSetupAttackerVehicle) {
                        int penalty =
                                data.match.ticketCost(WarfareData.of(entity).getInt(WarfareKeys.TICKET_PENALTY));
                        WarfareData.of(entity).remove(WarfareKeys.TICKET_PENALTY);
                        if (penalty > 0) {
                            if (vTeam.equalsIgnoreCase("BLUE")) {
                                data.match.blueTickets = Math.max(0, data.match.blueTickets - penalty);
                                ticketsChanged = true;
                                // потеря техники с тикетами — только своей команде (как ФОБ и ралли)
                                com.pigeostudios.pwp.warfare.network.PacketHandler.tellTeam(
                                        level.getServer(),
                                        "BLUE",
                                        Component.translatable(
                                                        "pwpwarfare.msg.vehicle.lost.blue",
                                                        entity.getType().getDescription(),
                                                        penalty)
                                                .withStyle(ChatFormatting.BLUE));
                            } else if (vTeam.equalsIgnoreCase("RED")) {
                                data.match.redTickets = Math.max(0, data.match.redTickets - penalty);
                                ticketsChanged = true;
                                com.pigeostudios.pwp.warfare.network.PacketHandler.tellTeam(
                                        level.getServer(),
                                        "RED",
                                        Component.translatable(
                                                        "pwpwarfare.msg.vehicle.lost.red",
                                                        entity.getType().getDescription(),
                                                        penalty)
                                                .withStyle(ChatFormatting.RED));
                            }
                        }
                    }
                }

                if (ticketsChanged || markerRemoved) {
                    if (ticketsChanged) {
                        checkGameOver(level, data);
                    }

                    data.setDirty();
                    sendSyncPacket(level, data);
                }
            } else {
                if (markerRemoved) {
                    data.setDirty();
                    sendSyncPacket(level, data);
                }
            }
        }
    }

    /**
     * Остов SBW: сущность остаётся в мире ({@code isAlive}), но машины уже нет — не ремонтировать, не держать на карте.
     */
    public static boolean isWreck(Entity entity) {
        return entity instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity v
                && (v.isWreck() || v.getHealth() <= 0.0F);
    }

    /** Сущность из списка меток уничтожена: остов SBW или машина другого мода без здоровья. */
    private static boolean destroyed(Entity entity) {
        if (entity instanceof LivingEntity) return false;
        if (entity instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity) return isWreck(entity);
        return getVehicleHealth(entity) <= 0.0F;
    }

    /** Остов убирается через столько тиков после гибели: иначе он навсегда держит площадку «занято». */
    static final long WRECK_REMOVE_TICKS = 20L * 60;

    /** Остов, не найденный в мире (чанк выгружен) так долго после срока, забывается. */
    private static final long WRECK_FORGET_TICKS = 20L * 600;

    /** UUID остова → тик сервера ({@link com.pwp.api.time.GameClock#serverTicks}), когда его убрать. */
    private static final java.util.Map<java.util.UUID, Long> WRECK_REMOVE_AT = new java.util.HashMap<>();

    /** Машины с карты, ставшие остовом: потеря (тикеты, статистика), метка снимается, площадка запускает таймер. */
    static void settleWrecks(ServerLevel level, WarfareWorldData data) {
        removeOldWrecks(level);
        List<Entity> wrecks = null; // каждый тик: список — только когда остов нашёлся
        for (WarfareWorldData.VehicleRecord record : data.vehicles.markedVehicles) {
            // мины в списке меток — не техника, у них нет здоровья машины
            if ("Mine".equals(record.type)) continue;
            Entity vehicle = level.getEntity(record.uuid);
            if (vehicle != null && vehicle.isAlive() && destroyed(vehicle)) {
                if (wrecks == null) wrecks = new ArrayList<>();
                wrecks.add(vehicle);
            }
        }
        if (wrecks == null) return;
        long now = com.pwp.api.time.GameClock.serverTicks(level.getServer());
        for (Entity wreck : wrecks) {
            WRECK_REMOVE_AT.putIfAbsent(wreck.getUUID(), now + WRECK_REMOVE_TICKS);
            if (!WarfareData.of(wreck).contains(WarfareKeys.TICKET_PENALTY)) {
                // потеря уже учтена, а метка осталась
                data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(wreck.getUUID()));
                data.removeApprovedDrivers(wreck.getUUID());
                data.setDirty();
                sendSyncPacket(level, data);
                continue;
            }
            ServerPlayer destroyer = wreckDestroyer(level, wreck);
            if (destroyer != null) {
                MatchStatsTracker.get().recordVehicleDestroyed(destroyer, wreck);
            }
            processWreckLoss(wreck, data, level);
        }
    }

    /** Остовы, чей срок вышел, — убрать без последствий боя (потеря уже учтена, метки нет). */
    private static void removeOldWrecks(ServerLevel level) {
        if (WRECK_REMOVE_AT.isEmpty()) return;
        long now = com.pwp.api.time.GameClock.serverTicks(level.getServer());
        WRECK_REMOVE_AT.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            Entity wreck = level.getEntity(e.getKey());
            if (wreck == null) return now - e.getValue() > WRECK_FORGET_TICKS; // другой мир или чанк выгружен
            if (wreck.isRemoved() || !isWreck(wreck)) return true;
            wreck.ejectPassengers();
            com.pigeostudios.pwp.warfare.server.VehicleActionService.removeQuietly(wreck);
            return true;
        });
    }

    /** Кто добил: метка {@code LAST_DAMAGER}, иначе последний источник урона самой машины. */
    private static ServerPlayer wreckDestroyer(ServerLevel level, Entity wreck) {
        if (WarfareData.of(wreck).contains(WarfareKeys.LAST_DAMAGER)) {
            String lastUuid = WarfareData.of(wreck).getString(WarfareKeys.LAST_DAMAGER);
            if (level.getEntity(java.util.UUID.fromString(lastUuid)) instanceof ServerPlayer sp) return sp;
        }
        try {
            Object lastSrc = wreck.getClass().getMethod("getLastDamageSource").invoke(wreck);
            if (lastSrc instanceof net.minecraft.world.damagesource.DamageSource ds) {
                // и TM-62 погибшего сапёра
                ServerPlayer culprit = com.pigeostudios.pwp.warfare.util.DamageOwner.of(ds, level.getServer());
                if (culprit != null) return culprit;
            }
        } catch (Exception e) {
            com.pwp.api.util.LogOnce.warn(LOGGER, "VehicleLossEvents:destroyer", "Кто добил машину: исключение", e);
        }
        return null;
    }

    /** getHealth() по классу — ищется один раз (раньше getMethod каждый тик на каждую машину); null — нет метода. */
    private static final ClassValue<java.lang.reflect.Method> HEALTH_METHOD = new ClassValue<>() {
        @Override
        protected java.lang.reflect.Method computeValue(Class<?> type) {
            try {
                return type.getMethod("getHealth");
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
    };

    static float getVehicleHealth(Entity entity) {
        java.lang.reflect.Method getHealth = HEALTH_METHOD.get(entity.getClass());
        if (getHealth == null) return Float.MAX_VALUE;
        try {
            Object result = getHealth.invoke(entity);
            if (result instanceof Float health) {
                return health;
            }
        } catch (Exception ignored) {
            com.pwp.api.util.LogOnce.warn(
                    LOGGER, "GameLogicEvents:1697", "GameLogicEvents.getVehicleHealth: исключение", ignored);
        }
        return Float.MAX_VALUE;
    }

    static void processWreckLoss(Entity entity, WarfareWorldData data, ServerLevel level) {
        if (WarfareData.of(entity).contains(WarfareKeys.TICKET_PENALTY)) {
            String vTeam = WarfareData.of(entity).getString(WarfareKeys.VEHICLE_TEAM);
            // During invasion setup: skip ticket deduction for attackers' vehicles
            if (data.match.invasionSetupActive && !vTeam.equalsIgnoreCase(data.match.invasionDefender)) {
                boolean markerRemoved = data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(entity.getUUID()));
                data.removeApprovedDrivers(entity.getUUID());
                WarfareData.of(entity).remove(WarfareKeys.TICKET_PENALTY);
                if (markerRemoved) {
                    data.setDirty();
                    sendSyncPacket(level, data);
                }
                return;
            }

            int penalty = data.match.ticketCost(WarfareData.of(entity).getInt(WarfareKeys.TICKET_PENALTY));
            WarfareData.of(entity).remove(WarfareKeys.TICKET_PENALTY);
            boolean markerRemoved = data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(entity.getUUID()));
            data.removeApprovedDrivers(entity.getUUID());
            // тикеты за остов — только в бою (как потеря бойца в processEntityLoss): в ожидании и после победы — нет
            if (penalty > 0 && data.match.isGameStarted && data.match.blueTickets > 0 && data.match.redTickets > 0) {
                boolean ticketsChanged = false;
                if (vTeam.equalsIgnoreCase("BLUE")) {
                    data.match.blueTickets = Math.max(0, data.match.blueTickets - penalty);
                    ticketsChanged = true;
                    com.pigeostudios.pwp.warfare.network.PacketHandler.tellTeam(
                            level.getServer(),
                            "BLUE",
                            Component.translatable(
                                            "pwpwarfare.msg.vehicle.lost.blue",
                                            entity.getType().getDescription(),
                                            penalty)
                                    .withStyle(ChatFormatting.BLUE));
                } else if (vTeam.equalsIgnoreCase("RED")) {
                    data.match.redTickets = Math.max(0, data.match.redTickets - penalty);
                    ticketsChanged = true;
                    com.pigeostudios.pwp.warfare.network.PacketHandler.tellTeam(
                            level.getServer(),
                            "RED",
                            Component.translatable(
                                            "pwpwarfare.msg.vehicle.lost.red",
                                            entity.getType().getDescription(),
                                            penalty)
                                    .withStyle(ChatFormatting.RED));
                }
                if (ticketsChanged || markerRemoved) {
                    if (ticketsChanged) {
                        checkGameOver(level, data);
                    }
                    data.setDirty();
                    sendSyncPacket(level, data);
                }
            } else if (markerRemoved) {
                data.setDirty();
                sendSyncPacket(level, data);
            }
        }
    }
}
