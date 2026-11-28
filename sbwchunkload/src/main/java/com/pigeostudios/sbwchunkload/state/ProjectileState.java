package com.pigeostudios.sbwchunkload.state;

import com.pigeostudios.sbwchunkload.classifier.ProjectileProfile;
import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import java.lang.ref.WeakReference;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Состояние отслеживаемого снаряда. Чистое состояние — не знает ни про
 * тикеты, ни про чанк-коридоры: всё, что ему нужно для решений, —
 * позиция/скорость/чанк и профиль поведения.
 *
 * Сущность хранится через WeakReference: трекер не должен удерживать
 * снаряд в памяти после смерти; живость проверяется через isRemoved()
 * на стороне Tracker. Уровень хранится сильной ссылкой — только чтобы
 * освободить тикеты коридора, когда сущность уже собрана GC.
 */
public final class ProjectileState {

    /** Мягкая ссылка на сущность (не держит её в памяти). */
    private final WeakReference<Entity> entityRef;

    private final UUID entityUuid;

    /** Уровень, в котором летит снаряд (для освобождения тикетов после GC). */
    private final ServerLevel level;

    /** Ticket manager of {@link #level}, cached to avoid a locked map lookup per update. */
    private final ChunkTicketManager ticketManager;

    private final ProjectileProfile profile;

    private Vec3 lastVelocity;
    /** ChunkPos.toLong() текущего чанка — для smart-update (не изменился = ничего не делать). */
    private long lastChunk;

    /** Текущий коридор: чанки (toLong), покрытые тикетами от имени этого снаряда. */
    private long[] corridor = new long[0];

    /** Sorted subset of the corridor this projectile holds a ticket reference on. */
    private long[] held = new long[0];

    /** Точка спавна (для лимита дальности трека). */
    private final Vec3 spawnPos;

    /** Тик спавна (для лимита времени трека). */
    private final int spawnTick;

    /** Подряд идущие обновления с нулевой скоростью (стационарный детект). */
    private int stationaryTicks;

    public ProjectileState(Entity entity, ServerLevel level, ProjectileProfile profile, int tick) {
        this.entityRef = new WeakReference<>(entity);
        this.entityUuid = entity.getUUID();
        this.level = level;
        this.ticketManager = ChunkTicketManager.of(level);
        this.profile = profile;
        this.lastVelocity = entity.getDeltaMovement();
        this.lastChunk = entity.chunkPosition().toLong();
        this.spawnPos = entity.position();
        this.spawnTick = tick;
    }

    public WeakReference<Entity> entityRef() {
        return entityRef;
    }

    /** Globally unique key: numeric entity IDs can collide between dimensions. */
    public UUID entityUuid() {
        return entityUuid;
    }

    /** Уровень, в котором летит снаряд. */
    public ServerLevel level() {
        return level;
    }

    public ChunkTicketManager ticketManager() {
        return ticketManager;
    }

    public ProjectileProfile profile() {
        return profile;
    }

    public Vec3 lastVelocity() {
        return lastVelocity;
    }

    public long lastChunk() {
        return lastChunk;
    }

    public long[] corridor() {
        return corridor;
    }

    public void setCorridor(long[] corridor) {
        this.corridor = corridor;
    }

    public long[] held() {
        return held;
    }

    public void setHeld(long[] held) {
        this.held = held;
    }

    /** Точка спавна (лимит дальности трека). */
    public Vec3 spawnPos() {
        return spawnPos;
    }

    /** Тик спавна (лимит времени трека). */
    public int spawnTick() {
        return spawnTick;
    }

    /** Подряд идущие обновления с нулевой скоростью. */
    public int stationaryTicks() {
        return stationaryTicks;
    }

    public void setStationaryTicks(int stationaryTicks) {
        this.stationaryTicks = stationaryTicks;
    }

    /** Обновляет скорость/чанк после обработки. */
    public void updateSnapshot(long chunk, Vec3 velocity) {
        this.lastVelocity = velocity;
        this.lastChunk = chunk;
    }
}
