package fr.wasabii.voxelbench.extensions.mythicmobs;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import org.bukkit.Location;

/**
 * The ticks of the zone's thread during the hold window: how many per second,
 * and the longest interval between two. VoxelBench measures the MSPT of the
 * whole test (spawning included); this only looks at the time when the
 * creatures are there.
 */
final class TickRateProbe {

    private final BenchmarkContext ctx;
    private final Location zone;
    private volatile boolean running = true;
    private volatile long worstNs;
    private volatile int ticks;
    private long firstNs;
    private volatile long lastNs;

    TickRateProbe(BenchmarkContext ctx, Location zone) {
        this.ctx = ctx;
        this.zone = zone;
    }

    void start() {
        ctx.runInZone(zone, this::tick);
    }

    // Always on the zone's thread.
    private void tick() {
        long now = System.nanoTime();
        if (firstNs == 0) {
            firstNs = now;
        } else {
            if (now - lastNs > worstNs) worstNs = now - lastNs;
            ticks++;
        }
        lastNs = now;
        if (running) ctx.runInZoneLater(zone, this::tick, 1);
    }

    void stop() {
        running = false;
    }

    /** Ticks per second between the first and the last observed tick. */
    double ticksPerSecond() {
        long span = lastNs - firstNs;
        return span > 0 ? ticks / (span / 1e9) : Double.NaN;
    }

    double worstMillis() {
        return worstNs / 1e6;
    }
}
