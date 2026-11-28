package com.pigeostudios.sbwchunkload.ticket;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * Cache of ticket records: {@code ChunkPos.toLong() -> TicketEntry}. One
 * record per chunk regardless of how many projectiles fly through it.
 *
 * <p>Entries with {@code refCount == 0} keep their record for a while so a
 * chunk that is reused soon does not need a new cache entry; the vanilla
 * ticket itself has already been removed at that point. The record is dropped
 * after the configured TTL.</p>
 *
 * <p>2.4.1: a primitive-keyed fastutil map replaces
 * {@code ConcurrentHashMap<Long, ...>} (no boxing, no per-node allocation).
 * It is NOT thread-safe on its own: every access goes through the
 * synchronized methods of the owning {@link ChunkTicketManager}.</p>
 */
public final class TicketCache {

    private final Long2ObjectOpenHashMap<TicketEntry> entries = new Long2ObjectOpenHashMap<>();

    /** Number of active (refCount &gt; 0) entries, cached for cheap limit checks. */
    private volatile int activeCount;

    TicketEntry getOrCreate(long chunkKey, int tick) {
        TicketEntry entry = entries.get(chunkKey);
        if (entry == null) {
            entry = new TicketEntry(chunkKey, tick);
            entries.put(chunkKey, entry);
        }
        return entry;
    }

    TicketEntry get(long chunkKey) {
        return entries.get(chunkKey);
    }

    /** Entry became active (refCount 0 -&gt; 1). */
    void incrementActive() {
        activeCount++;
    }

    /** Entry went to sleep (refCount 1 -&gt; 0). */
    void decrementActive() {
        if (activeCount > 0) activeCount--;
    }

    public int activeCount() {
        return activeCount;
    }

    /** Removes sleeping entries whose TTL expired. Returns the number removed. */
    int cleanup(int tick, int ttlTicks) {
        int removed = 0;
        ObjectIterator<TicketEntry> iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            TicketEntry entry = iterator.next();
            if (entry.refCount <= 0 && tick - entry.expirationTick > ttlTicks) {
                iterator.remove();
                removed++;
            }
        }
        return removed;
    }

    int size() {
        return entries.size();
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Snapshot of the entries, used by diagnostics and bulk release. */
    List<TicketEntry> snapshot() {
        return new ArrayList<>(entries.values());
    }

    /** Drops every record. Tickets themselves must be removed by the caller. */
    void clear() {
        entries.clear();
        activeCount = 0;
    }
}
