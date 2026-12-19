package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.relay.RelayRules;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;

/**
 * Ретранслятор связи дронов (PWP): мачта с антеннами. Оператор своей команды, стоящий у мачты, держит связь с дроном
 * через её верхушку — дальше обычного ({@link RelayRules}, расчёт — {@link DroneRelayLink}); вблизи мачты вражеский
 * РЭБ его дроны не глушит.
 * Установка та же, что у РЭБ ({@link BaseRebEntity}: здоровье, ПКМ — вкл/выкл, Shift+ПКМ — разбор), но не глушилка.
 *
 * <p>Команда — имя команды табло того, кто поставил ({@code Team}); без команды — владелец ({@code Owner}).
 * В PWP команду ставит стройка (каркас лопатой).</p>
 */
public final class DroneRelayEntity extends BaseRebEntity<DroneRelayEntity> {
    /** Команда — только на сервере (клиенту не нужна; в метаданные сущности не идёт — их видят все вокруг). */
    @NotNull
    private String team = "";

    @Nullable
    private UUID owner;

    public DroneRelayEntity(@NotNull EntityType<DroneRelayEntity> type, @NotNull Level level) {
        super(
                type,
                level,
                ModItems.DRONE_RELAY::get,
                "uncomplicatedfpv.drone_relay.enabled",
                "uncomplicatedfpv.drone_relay.disabled",
                40.0F);
    }

    @Override
    protected boolean jamsSignal() {
        return false;
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        if (!level().isClientSide) RelayRegistry.add(this);
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        if (!level().isClientSide) RelayRegistry.remove(this);
    }

    /** Команда (имя команды табло); пустая — без команды. */
    @NotNull
    public String getTeamName() {
        return team;
    }

    public void setTeamName(@Nullable String team) {
        this.team = team == null ? "" : team;
    }

    public void setOwner(@Nullable UUID owner) {
        this.owner = owner;
    }

    /** Поставивший игрок: команда табло, иначе владелец. */
    public void claimFor(@Nullable Player player) {
        if (player == null) return;
        this.owner = player.getUUID();
        if (player.getTeam() != null) setTeamName(player.getTeam().getName());
    }

    /** Ретранслятор работает на этого оператора: та же команда, а без команды — сам владелец. */
    public boolean serves(@NotNull ServerPlayer operator) {
        String team = getTeamName();
        if (!team.isEmpty()) {
            return operator.getTeam() != null
                    && team.equalsIgnoreCase(operator.getTeam().getName());
        }
        return owner != null && owner.equals(operator.getUUID());
    }

    /** Точка антенны — откуда идёт сигнал на дрон. */
    @NotNull
    public Vec3 antennaPos() {
        double h = ServerConfig.doubleOr(ServerConfig.RELAY_ANTENNA_HEIGHT, 4.5);
        return position().add(0.0, h, 0.0);
    }

    @Override
    protected void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setTeamName(tag.getString("Team"));
        this.owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
    }

    @Override
    protected void addAdditionalSaveData(@NotNull CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Team", getTeamName());
        if (owner != null) tag.putUUID("Owner", owner);
    }
}
