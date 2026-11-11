package fr.wasabii.voxelbench.extensions.chunky;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The state of a pre-generation in progress, fed by Chunky's events (on its
 * threads) and closed exactly once: by the completion event, or by a stop.
 * No Bukkit or Chunky here, so it can be tested as is.
 */
final class PregenRun {

    /** What the run measured. */
    static final class Result {
        final double seconds;
        final long chunks;
        final double[] rates;

        Result(double seconds, long chunks, double[] rates) {
            this.seconds = seconds;
            this.chunks = chunks;
            this.rates = rates;
        }

        double chunksPerSecond() {
            return seconds > 0 ? chunks / seconds : Double.NaN;
        }
    }

    private final String world;
    private final Set<String> names;
    private final long expectedChunks;
    private final LongSupplier nanoTime;
    private final long startNs;
    private final Consumer<Result> onDone;
    private final AtomicBoolean finished = new AtomicBoolean();
    private final List<Double> rates = new ArrayList<>();
    private long chunks;

    PregenRun(String world, Set<String> names, long expectedChunks, LongSupplier nanoTime, Consumer<Result> onDone) {
        this.world = world;
        this.names = names;
        this.expectedChunks = expectedChunks;
        this.nanoTime = nanoTime;
        this.startNs = nanoTime.getAsLong();
        this.onDone = onDone;
    }

    String world() {
        return world;
    }

    /**
     * Does the event concern this run's world? Chunky 1.5 names worlds by their
     * key ({@code minecraft:overworld}), earlier versions by their Bukkit name
     * ({@code world}): either one is accepted.
     */
    boolean concerns(String chunkyWorld) {
        return names.contains(chunkyWorld);
    }

    boolean isFinished() {
        return finished.get();
    }

    double ageSeconds() {
        return (nanoTime.getAsLong() - startNs) / 1e9;
    }

    void onProgress(long chunksDone, double rate, boolean complete) {
        synchronized (this) {
            if (chunksDone > chunks) chunks = chunksDone;
            if (rate > 0 && Double.isFinite(rate)) rates.add(rate);
        }
        if (complete) onComplete();
    }

    /** Completion reported by Chunky: the result is sent once, even if both the completion and a "complete" progress event arrive. */
    void onComplete() {
        if (!finished.compareAndSet(false, true)) return;
        long done;
        double[] samples;
        synchronized (this) {
            // A small area can finish before the first progress report.
            done = chunks > 0 ? chunks : expectedChunks;
            samples = rates.stream().mapToDouble(Double::doubleValue).toArray();
        }
        onDone.accept(new Result((nanoTime.getAsLong() - startNs) / 1e9, done, samples));
    }

    /** Stop, timeout, task gone: true if this call is the one that closes the run. */
    boolean abort() {
        return finished.compareAndSet(false, true);
    }
}
