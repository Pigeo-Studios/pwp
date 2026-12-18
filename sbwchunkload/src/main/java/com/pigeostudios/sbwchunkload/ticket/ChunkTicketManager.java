package com.pigeostudios.sbwchunkload.ticket;

import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * The only place that knows about Minecraft tickets. Tracker/Corridor have no
 * idea HOW chunks are loaded — they only call ensureLoaded / refresh / release.
 *
 * <p>Mechanics:</p>
 * <ul>
 *   <li>Own {@code TicketType<Integer>} (NOT PORTAL! Comparing equal types and
 *       levels compares values; vanilla portal tickets are typed as BlockPos,
 *       comparing Integer with BlockPos throws ClassCastException — match
 *       server crash on 05.08.2026).</li>
 *   <li>Shared value per chunk: N projectiles in one chunk = one ticket record.
 *       Re-adding the same value extends the existing ticket instead of
 *       creating a new one.</li>
 *   <li>Ticket level = min(3, simulationDistance): in 1.20.1 entities only tick
 *       in chunks with distance &lt;= simulationDistance. A higher level would
 *       leave the chunk loaded but "dead" (incident 05.08.2026).</li>
 *   <li>Smart check uses {@code isPositionEntityTicking}, NOT {@code isLoaded}:
 *       between view and simulation distance chunks are loaded but entities do
 *       not tick.</li>
 *   <li>World border: no tickets outside the border, otherwise vanilla keeps
 *       generating chunks forever behind a projectile flying out of the world.</li>
 *   <li>Release is immediate: when refCount reaches 0 the region ticket is
 *       removed with {@code removeRegionTicket}, so {@code /sbwcl off} really
 *       unloads the chunks. The type also has a 100-tick timeout as a safety
 *       net for tickets that are never refreshed again (a ticket with timeout
 *       {@code 0} would stay forever).</li>
 *   <li>{@code maxActiveTickets} limits the number of unique ticket chunks.</li>
 * </ul>
 *
 * <p>All mutating methods are synchronized because the public registration API
 * can be used from a mod thread while the server thread ticks.</p>
 */
public final class ChunkTicketManager {

    /** Shared ticket value — one record per chunk at any fire density. */
    private static final int SHARED_TICKET_VALUE = 0x5B7C;

    /**
     * Safety net: if a ticket is never refreshed again it disappears by itself.
     * {@code TicketType.create(name, comparator)} uses timeout 0 = NEVER, which
     * would force-load every touched chunk until the server restarts. 100 ticks
     * (5 s) is far longer than the slowest refresh interval (4 ticks).
     */
    private static final int TICKET_TIMEOUT_TICKS = 100;

    private static final TicketType<Integer> PROJECTILE_TICKET_TYPE =
            TicketType.create("sbwchunkload:projectile", Integer::compareTo, TICKET_TIMEOUT_TICKS);

    private final TicketCache cache = new TicketCache();

    /** Ticket level (set by SimulationDistanceWatcher). */
    private volatile int ticketLevel = 3;

    /** Debug counters (written under the manager lock, read for diagnostics only). */
    private long totalRefreshes = 0;

    private long totalSkipsSmart = 0;
    private long totalSkipsDedup = 0;
    private long totalSkipsBorder = 0;
    private long totalSkipsLimit = 0;

    // Managers do not retain their ServerLevel; weak keys allow unloaded dimensions to be collected.
    // Guarded by the class lock in of(); hot paths cache the manager in ProjectileState.
    private static final Map<ServerLevel, ChunkTicketManager> INSTANCES = new WeakHashMap<>();

    private ChunkTicketManager() {}

    /** Manager per level (tickets are placed in that level's chunk source). */
    public static synchronized ChunkTicketManager of(ServerLevel level) {
        return INSTANCES.computeIfAbsent(level, ignored -> new ChunkTicketManager());
    }

    /** Ticket level: min(3, simulationDistance). */
    public synchronized void setTicketLevel(int ticketLevel) {
        this.ticketLevel = Math.min(3, Math.max(1, ticketLevel));
    }

    public int ticketLevel() {
        return ticketLevel;
    }

    /**
     * Ensures the chunk is held by a ticket. Called for NEW chunks of a
     * corridor. Repeated calls from different projectiles only increase
     * refCount — there is still one ticket.
     */
    public synchronized void ensureLoaded(ServerLevel level, long chunkKey, int tick) {
        acquire(level, chunkKey, tick);
    }

    /**
     * Takes one reference on the chunk and makes sure the ticket is placed.
     *
     * @return {@code true} if a reference was taken (the caller must release
     *         it later), {@code false} if the chunk was skipped (smart / border /
     *         limit) and nothing must be released for it.
     */
    private boolean acquire(ServerLevel level, long chunkKey, int tick) {
        TicketEntry existing = cache.get(chunkKey);
        boolean active = existing != null && existing.refCount > 0;

        // Smart mode: the chunk already entity-ticks on its own - no ticket
        // needed. 2.4.1: never skip a chunk that ticks because of OUR ticket;
        // the new projectile must share that ticket, otherwise it is removed
        // as soon as the first projectile leaves.
        if (!active
                && ChunkLoadingConfig.SMART_CHUNK_LOADING.get()
                && level.isPositionEntityTicking(chunkOrigin(chunkKey))) {
            totalSkipsSmart++;
            return false;
        }
        // World border: no tickets outside the border (infinite generation).
        if (!active && !isWithinBorder(level, chunkKey)) {
            totalSkipsBorder++;
            return false;
        }

        TicketEntry entry = existing != null ? existing : cache.getOrCreate(chunkKey, tick);

        // Activation (new entry or waking a sleeping one): respect the active
        // ticket limit. A sleeping vanilla ticket may already be dead — place
        // it again without the dedup delay.
        if (entry.refCount == 0) {
            if (cache.activeCount() >= ChunkLoadingConfig.MAX_ACTIVE_TICKETS.get()) {
                totalSkipsLimit++;
                return false;
            }
            entry.refCount = 1;
            entry.expirationTick = -1;
            entry.lastRefresh = tick - 1_000_000;
            cache.incrementActive();
        } else {
            entry.refCount++;
        }

        // Refresh dedup: at most once per ticketIntervalTicks per chunk.
        int interval = ChunkLoadingConfig.TICKET_INTERVAL_TICKS.get();
        if (tick - entry.lastRefresh < interval) {
            totalSkipsDedup++;
            return true;
        }

        refreshTicket(level, entry, tick);
        return true;
    }

    /**
     * Applies a projectile corridor in one lock (2.4.1).
     *
     * <p>{@code held} is the sorted set of chunks this projectile currently
     * holds a reference on; {@code corridor} is the sorted set it wants now.
     * Held chunks that left the corridor are released, held chunks still in it
     * are refreshed, new (or previously skipped) chunks are acquired. Only
     * chunks this projectile actually took a reference on are ever released,
     * so a smart-skipped chunk can no longer steal another projectile's
     * reference.</p>
     *
     * @return the new sorted held set ({@code held} itself when nothing changed —
     *     the common "just extend" path allocates nothing)
     */
    public synchronized long[] applyCorridor(ServerLevel level, long[] held, long[] corridor, int tick) {
        long[] out = null; // создаётся при первом расхождении с held
        int n = 0;
        int i = 0;
        for (long key : corridor) {
            while (i < held.length && held[i] < key) {
                release(level, held[i++], tick);
                if (out == null) out = copyPrefix(held, n, corridor.length);
            }
            boolean wasHeld = i < held.length && held[i] == key;
            if (wasHeld) i++;
            if (wasHeld ? refreshHeld(level, key, tick) : acquire(level, key, tick)) {
                if (out != null) {
                    out[n] = key;
                } else if (!wasHeld) {
                    out = copyPrefix(held, n, corridor.length);
                    out[n] = key;
                }
                n++;
            } else if (out == null && wasHeld) {
                // held-чанк выпал; пропущенный (smart/граница/лимит) новый чанк
                // выход не меняет — массив не нужен
                out = copyPrefix(held, n, corridor.length);
            }
        }
        while (i < held.length) {
            release(level, held[i++], tick);
            if (out == null) out = copyPrefix(held, n, corridor.length);
        }
        if (out == null) return held; // held == corridor, всё только продлено
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    /** Первые {@code n} ключей held (они совпали с коридором) в новый массив под коридор. */
    private static long[] copyPrefix(long[] held, int n, int capacity) {
        long[] out = new long[Math.max(capacity, n)];
        System.arraycopy(held, 0, out, 0, n);
        return out;
    }

    /** Refreshes a chunk the caller holds a reference on; re-acquires if the record vanished. */
    private boolean refreshHeld(ServerLevel level, long chunkKey, int tick) {
        TicketEntry entry = cache.get(chunkKey);
        if (entry == null || entry.refCount <= 0) {
            return acquire(level, chunkKey, tick);
        }
        int interval = ChunkLoadingConfig.TICKET_INTERVAL_TICKS.get();
        if (tick - entry.lastRefresh < interval) {
            totalSkipsDedup++;
            return true;
        }
        if (!isWithinBorder(level, chunkKey)) {
            totalSkipsBorder++;
            return true; // still our reference; released when the corridor moves on
        }
        refreshTicket(level, entry, tick);
        return true;
    }

    /**
     * Extends the ticket on a chunk WITHOUT changing refCount. Called for
     * chunks already covered by the projectile corridor (retained on corridor
     * recalculation and when nothing changed). If there is no record or it is
     * sleeping, falls back to ensureLoaded (recovery).
     */
    public synchronized void refresh(ServerLevel level, long chunkKey, int tick) {
        TicketEntry entry = cache.get(chunkKey);
        if (entry == null || entry.refCount == 0) {
            ensureLoaded(level, chunkKey, tick);
            return;
        }
        // Dedup first: it is a plain int compare, the border check is not.
        int interval = ChunkLoadingConfig.TICKET_INTERVAL_TICKS.get();
        if (tick - entry.lastRefresh < interval) {
            totalSkipsDedup++;
            return;
        }
        // The corridor looks ahead: a chunk may be outside the border even
        // when the projectile itself is still inside.
        if (!isWithinBorder(level, chunkKey)) {
            totalSkipsBorder++;
            return;
        }
        refreshTicket(level, entry, tick);
    }

    /** Batch {@link #release}: one lock acquisition for the whole corridor. */
    public synchronized void releaseAll(ServerLevel level, long[] chunkKeys, int tick) {
        for (long chunkKey : chunkKeys) {
            release(level, chunkKey, tick);
        }
    }

    /**
     * The projectile left the chunk (or died): drop one reference. At
     * refCount=0 the vanilla ticket is removed immediately, so turning the mod
     * off really unloads the chunks instead of waiting for a timeout.
     */
    public synchronized void release(ServerLevel level, long chunkKey, int tick) {
        TicketEntry entry = cache.get(chunkKey);
        if (entry == null || entry.refCount <= 0) return;
        entry.refCount--;
        if (entry.refCount == 0) {
            entry.expirationTick = tick;
            cache.decrementActive();
            removeTicket(level, entry);
        }
    }

    /**
     * Removes every ticket owned by this mod and clears the cache. Used by the
     * master switch: /sbwcl off must not leave chunks force-loaded.
     */
    public synchronized void releaseAllTickets(ServerLevel level) {
        if (cache.isEmpty()) return;
        for (TicketEntry entry : cache.snapshot()) {
            removeTicket(level, entry);
        }
        cache.clear();
    }

    /**
     * Diagnostic load probe used by {@code /sbwcl test}: places a real ticket
     * on a chunk WITHOUT the smart/dedup/limit shortcuts, so the command can
     * prove whether the ticket mechanism actually loads a chunk.
     */
    public synchronized void probeLoad(ServerLevel level, long chunkKey, int tick) {
        TicketEntry entry = cache.getOrCreate(chunkKey, tick);
        if (entry.refCount == 0) {
            cache.incrementActive();
        }
        entry.refCount++;
        entry.expirationTick = -1;
        refreshTicket(level, entry, tick);
    }

    /** Releases the probe reference taken by {@link #probeLoad}. */
    public synchronized void probeRelease(ServerLevel level, long chunkKey, int tick) {
        release(level, chunkKey, tick);
    }

    /** How many chunk tickets are currently placed in this level. */
    public int activeCount() {
        return cache.activeCount();
    }

    /** How many ticketed chunks are entity-ticking right now (live proof). */
    public synchronized int tickingCount(ServerLevel level) {
        int ticking = 0;
        for (TicketEntry entry : cache.snapshot()) {
            if (entry.refCount <= 0) continue;
            if (level.isPositionEntityTicking(chunkOrigin(entry.chunkKey))) {
                ticking++;
            }
        }
        return ticking;
    }

    /** World border: is the chunk inside the world border? */
    private static boolean isWithinBorder(ServerLevel level, long chunkKey) {
        return level.getWorldBorder()
                .isWithinBounds((double) (ChunkPos.getX(chunkKey) << 4), (double) (ChunkPos.getZ(chunkKey) << 4));
    }

    /** Block origin of a chunk key: one BlockPos instead of ChunkPos + BlockPos. */
    private static BlockPos chunkOrigin(long chunkKey) {
        return new BlockPos(ChunkPos.getX(chunkKey) << 4, 0, ChunkPos.getZ(chunkKey) << 4);
    }

    private void refreshTicket(ServerLevel level, TicketEntry entry, int tick) {
        ServerChunkCache chunkSource = level.getChunkSource();
        ChunkPos pos = new ChunkPos(entry.chunkKey);
        // Simulation distance changed while the ticket was alive: drop the
        // old-level ticket now instead of leaving it to the 100-tick timeout.
        if (entry.ticketLevel >= 0 && entry.ticketLevel != ticketLevel) {
            chunkSource.removeRegionTicket(PROJECTILE_TICKET_TYPE, pos, entry.ticketLevel, SHARED_TICKET_VALUE);
        }
        chunkSource.addRegionTicket(PROJECTILE_TICKET_TYPE, pos, ticketLevel, SHARED_TICKET_VALUE);
        entry.ticketLevel = ticketLevel;
        entry.lastRefresh = tick;
        totalRefreshes++;
    }

    /**
     * Removes the vanilla ticket created by {@link #refreshTicket}. The exact
     * level used when the ticket was added must be repeated (Ticket equality
     * includes the level), otherwise the removal silently does nothing.
     */
    private void removeTicket(ServerLevel level, TicketEntry entry) {
        // ticketLevel < 0: no vanilla ticket is placed for this record (sleeping
        // entry or already removed) - nothing to remove.
        if (entry.ticketLevel < 0) return;
        level.getChunkSource()
                .removeRegionTicket(
                        PROJECTILE_TICKET_TYPE, new ChunkPos(entry.chunkKey), entry.ticketLevel, SHARED_TICKET_VALUE);
        entry.ticketLevel = -1;
    }

    /** Periodic cleanup of sleeping records. */
    public synchronized void cleanup(int tick) {
        cache.cleanup(tick, ChunkLoadingConfig.TICKET_TTL_TICKS.get());
    }

    public TicketCache cache() {
        return cache;
    }

    // ===== Tester tools =====

    /** Keys of every chunk currently held by this mod (refCount &gt; 0). */
    public synchronized long[] heldChunks() {
        long[] keys = new long[cache.activeCount()];
        int n = 0;
        for (TicketEntry entry : cache.snapshot()) {
            if (entry.refCount > 0 && n < keys.length) keys[n++] = entry.chunkKey;
        }
        return n == keys.length ? keys : java.util.Arrays.copyOf(keys, n);
    }

    /**
     * {@code {refCount, ticketLevel}} for one chunk, or {@code null} when this
     * mod has no record for it. ticketLevel -1 = no vanilla ticket placed.
     */
    public synchronized int[] chunkInfo(long chunkKey) {
        TicketEntry entry = cache.get(chunkKey);
        if (entry == null) return null;
        return new int[] {entry.refCount, entry.ticketLevel};
    }

    /** Resets the debug counters below. */
    public synchronized void resetStats() {
        totalRefreshes = 0;
        totalSkipsSmart = 0;
        totalSkipsDedup = 0;
        totalSkipsBorder = 0;
        totalSkipsLimit = 0;
    }

    // ===== Debug statistics =====

    public long totalRefreshes() {
        return totalRefreshes;
    }

    public long totalSkipsSmart() {
        return totalSkipsSmart;
    }

    public long totalSkipsDedup() {
        return totalSkipsDedup;
    }

    public long totalSkipsBorder() {
        return totalSkipsBorder;
    }

    public long totalSkipsLimit() {
        return totalSkipsLimit;
    }
}
