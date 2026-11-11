package fr.wasabii.voxelbench.extensions.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.TestCompletion;
import org.bukkit.Location;

import java.util.Map;
import java.util.function.Function;

/**
 * The flow shared by both tests: a tick probe starts, the edit is applied then
 * undone, the probe stops. With WorldEdit, everything happens on the zone's
 * thread, two ticks apart between each step. With FAWE, the edit and its undo
 * run from a thread of our own, and the server thread keeps ticking. In both
 * cases, nothing is left in the world: an applied edit is undone, even on a
 * stop or a failure.
 */
final class EditRunner {

    /** An edit we know how to undo. */
    interface Edit {
        /** Applies the edit; returns the number of blocks changed. */
        long apply() throws Exception;

        void undo() throws Exception;
    }

    /** What the run measured. */
    static final class Timings {
        long changed;
        double editMs;
        double undoMs;
        double worstTickMs;
    }

    static EditSession newSession(com.sk89q.worldedit.world.World world) {
        return WorldEdit.getInstance().newEditSessionBuilder().world(world).maxBlocks(-1).build();
    }

    private final BenchmarkContext ctx;
    private final TestCompletion done;
    private final Engine engine;
    private final Edit edit;
    private final Function<Timings, Map<String, Object>> metrics;
    private final Location zone;
    private final TickGapProbe probe;
    private final Timings timings = new Timings();
    private volatile boolean applied;
    private volatile boolean undone;

    EditRunner(BenchmarkContext ctx, TestCompletion done, Engine engine, Edit edit,
               Function<Timings, Map<String, Object>> metrics) {
        this.ctx = ctx;
        this.done = done;
        this.engine = engine;
        this.edit = edit;
        this.metrics = metrics;
        this.zone = ctx.getTestZoneCenter();
        this.probe = new TickGapProbe(ctx, zone);
    }

    void start() {
        probe.start();
        if (engine.async) startAsync(); else startSync();
    }

    private void startSync() {
        ctx.runInZoneLater(zone, () -> {
            if (stopped()) return;
            if (!applyTimed()) return;
            ctx.runInZoneLater(zone, () -> {
                if (!undoTimed()) return;
                ctx.runInZoneLater(zone, this::finish, 2);
            }, 2);
        }, 2);
    }

    private void startAsync() {
        Thread worker = new Thread(() -> {
            try {
                // A few baseline ticks for the probe before the edit starts.
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (stopped()) return;
            if (!applyTimed() || !undoTimed()) return;
            ctx.runInZone(zone, () -> ctx.runInZoneLater(zone, this::finish, 2));
        }, "VoxelBench-WorldEdit edit");
        worker.setDaemon(true);
        worker.start();
    }

    private boolean stopped() {
        if (!ctx.isStopRequested()) return false;
        probe.stop();
        done.failure("stopped");
        return true;
    }

    private boolean applyTimed() {
        long t0 = System.nanoTime();
        try {
            timings.changed = edit.apply();
            applied = true;
        } catch (Exception e) {
            probe.stop();
            // A half-applied edit can be undone just as well as a complete one.
            applied = true;
            undoQuietly();
            done.failure(engine.name + " edit failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return false;
        }
        timings.editMs = (System.nanoTime() - t0) / 1e6;
        return true;
    }

    private boolean undoTimed() {
        long t0 = System.nanoTime();
        try {
            edit.undo();
            undone = true;
        } catch (Exception e) {
            probe.stop();
            done.failure(engine.name + " undo failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + ". The edited area may need //undo.");
            return false;
        }
        timings.undoMs = (System.nanoTime() - t0) / 1e6;
        return true;
    }

    private void finish() {
        probe.stop();
        timings.worstTickMs = probe.worstMillis();
        done.success((timings.editMs + timings.undoMs) / 1e3, metrics.apply(timings));
    }

    /** Timeout or abandoned run: undo whatever was applied. */
    void undoQuietly() {
        probe.stop();
        if (applied && !undone) {
            undone = true;
            try {
                edit.undo();
            } catch (Exception ignored) {
                // The failure is already reported, or the run is abandoned: nothing more to do here.
            }
        }
    }
}
