package fr.wasabii.voxelbench.extensions.coreprotect;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import org.bukkit.Location;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A job cut into slices, one per tick, on the thread that owns the zone (the
 * main thread on Spigot and Paper, the zone's region on Folia). Thousands of
 * calls at once would freeze the tick; this way each tick only does one slice,
 * and the MSPT measured by VoxelBench stays representative.
 */
final class TickLoop {

    private TickLoop() {
    }

    /**
     * Runs {@code step} on the next tick, then on every tick as long as it
     * returns {@code true}. Then {@code onDone}, or {@code onStop} if a stop is
     * requested, or {@code onError} if {@code step} throws an exception.
     */
    static void run(BenchmarkContext ctx, Location zone, BooleanSupplier step,
                    Runnable onDone, Runnable onStop, Consumer<RuntimeException> onError) {
        Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (ctx.isStopRequested()) {
                onStop.run();
                return;
            }
            boolean more;
            try {
                more = step.getAsBoolean();
            } catch (RuntimeException e) {
                onError.accept(e);
                return;
            }
            if (more) {
                ctx.runInZoneLater(zone, tick[0], 1);
            } else {
                onDone.run();
            }
        };
        ctx.runInZone(zone, tick[0]);
    }
}
