package fr.wasabii.voxelbench.extensions.worldedit;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import org.bukkit.Location;

/**
 * The longest interval between two ticks of the zone's thread while the probe
 * runs: 50 ms on a healthy server, the duration of the edit when an edit blocks
 * the tick. VoxelBench already measures the mean MSPT around the test; this
 * worst tick is what a player feels, and what sets WorldEdit apart from FAWE.
 */
final class TickGapProbe {

    private final BenchmarkContext ctx;
    private final Location zone;
    private volatile boolean running = true;
    private volatile long worstNs;
    private long lastNs;

    TickGapProbe(BenchmarkContext ctx, Location zone) {
        this.ctx = ctx;
        this.zone = zone;
    }

    void start() {
        ctx.runInZone(zone, this::tick);
    }

    // Always on the zone's thread.
    private void tick() {
        long now = System.nanoTime();
        if (lastNs != 0 && now - lastNs > worstNs) worstNs = now - lastNs;
        lastNs = now;
        if (running) ctx.runInZoneLater(zone, this::tick, 1);
    }

    void stop() {
        running = false;
    }

    double worstMillis() {
        return worstNs / 1e6;
    }
}
