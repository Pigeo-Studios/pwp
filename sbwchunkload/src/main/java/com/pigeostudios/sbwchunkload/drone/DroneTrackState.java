package com.pigeostudios.sbwchunkload.drone;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Состояние отслеживаемого дрона: уровень (для освобождения тикетов после
 * смерти сущности) и отсортированный набор чанков, на которые дрон взял ссылку
 * в {@code ChunkTicketManager.applyCorridor}. Чистое состояние — без логики.
 */
public final class DroneTrackState {

    private final int entityId;
    private final ServerLevel level;
    private long[] held = new long[0];
    /** Сколько обновлений подряд дрон стоит на земле без управления. */
    private int groundTicks = 0;

    public DroneTrackState(Entity entity, ServerLevel level) {
        this.entityId = entity.getId();
        this.level = level;
    }

    public int entityId() {
        return entityId;
    }

    /** Уровень, в котором летит дрон. */
    public ServerLevel level() {
        return level;
    }

    /** Чанки (ChunkPos.toLong, по возрастанию), на которых дрон держит ссылку. */
    public long[] held() {
        return held;
    }

    public void setHeld(long[] held) {
        this.held = held;
    }

    public int groundTicks() {
        return groundTicks;
    }

    public void incrementGroundTicks() {
        this.groundTicks++;
    }

    public void resetGroundTicks() {
        this.groundTicks = 0;
    }
}
