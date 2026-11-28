package com.pigeostudios.sbwchunkload.scheduler;

import com.pigeostudios.sbwchunkload.state.ProjectileState;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Bucket of the timing wheel: projectile states that are due this tick.
 * One bucket is processed per tick, so the tracker never scans every
 * tracked projectile every tick.
 *
 * <p>Concurrent because the public {@code ProjectileTracker.register} API may
 * be called from a mod thread while the server tick thread drains a bucket.</p>
 */
public final class UpdateBucket {

    private final ConcurrentLinkedDeque<ProjectileState> states = new ConcurrentLinkedDeque<>();

    public void add(ProjectileState state) {
        states.addLast(state);
    }

    public ProjectileState poll() {
        return states.pollFirst();
    }

    public int size() {
        return states.size();
    }

    public void clear() {
        states.clear();
    }
}
