package ru.lavafrai.uncomplicatedfpv.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.relay.RelayRules;

/**
 * Связь дрона через ретранслятор своей команды (PWP): оператор стоит у мачты (никаких действий — просто рядом),
 * сигнал идёт с верхушки антенны по той же модели затухания и блоков, что и от оператора ({@link DroneSignalModel}),
 * с дальностью ретранслятора и защитой от РЭБ у мачты ({@link RelayRules}). Только сервер.
 */
public final class DroneRelayLink {
    private DroneRelayLink() {}

    /** Лучший сигнал через ретранслятор или {@code null} — ни один свой ретранслятор не достаёт до дрона. */
    @Nullable
    public static DroneSignalSample best(
            @NotNull ServerLevel level, @NotNull AddonDroneEntity drone, @NotNull ServerPlayer operator) {
        DroneRelayEntity[] relays = RelayRegistry.in(level);
        if (relays.length == 0) return null;
        Double droneRange = DroneSignalRules.INSTANCE.maxDistance(drone);
        if (droneRange == null || droneRange <= 0.0) return null;
        double range = RelayRules.linkRange(droneRange, ServerConfig.doubleOr(ServerConfig.RELAY_RANGE_FRACTION, 1.5));
        double operatorRadius = ServerConfig.doubleOr(ServerConfig.RELAY_OPERATOR_RADIUS, 15.0);
        double shieldRadius = ServerConfig.doubleOr(ServerConfig.RELAY_SHIELD_RADIUS, 80.0);
        double suppression = ServerConfig.doubleOr(ServerConfig.RELAY_REB_SUPPRESSION, 1.0);
        DroneSignalSample best = null;
        for (DroneRelayEntity relay : relays) {
            if (relay.isRemoved() || !relay.isEnabled() || !relay.serves(operator)) continue;
            // работает только на оператора у самой мачты; отошёл — летает как обычно, от себя
            double operatorDistance = Math.sqrt(operator.position().distanceToSqr(relay.position()));
            if (!RelayRules.operatorConnected(operatorDistance, operatorRadius)) continue;
            Vec3 antenna = relay.antennaPos();
            double distance = Math.sqrt(drone.position().distanceToSqr(antenna));
            if (!RelayRules.inRange(distance, range)) continue;
            double shield = RelayRules.shield(distance, shieldRadius, range);
            DroneSignalSample sample = DroneSignalModel.INSTANCE.evaluate(
                    level, drone, antenna, range, rebLoss -> RelayRules.rebLossDb(rebLoss, shield, suppression));
            if (best == null || sample.getQuality() > best.getQuality()) best = sample;
        }
        return best;
    }
}
