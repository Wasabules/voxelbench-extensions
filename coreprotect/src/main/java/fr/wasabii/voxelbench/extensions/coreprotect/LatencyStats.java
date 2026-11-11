package fr.wasabii.voxelbench.extensions.coreprotect;

import java.util.Arrays;

/**
 * Percentiles of a sample of durations, in nanoseconds, using the nearest-rank
 * method: the p99 of 100 values is the 99th one, never an interpolated value
 * that was not actually measured.
 */
final class LatencyStats {

    private final long[] sorted;

    LatencyStats(long[] samplesNanos, int count) {
        if (count < 0 || count > samplesNanos.length) {
            throw new IllegalArgumentException("count " + count + " out of [0, " + samplesNanos.length + "]");
        }
        this.sorted = Arrays.copyOf(samplesNanos, count);
        Arrays.sort(this.sorted);
    }

    int count() {
        return sorted.length;
    }

    /** The {@code p} percentile (0 < p ≤ 100) in nanoseconds; NaN when there are no samples. */
    double percentileNanos(double p) {
        if (sorted.length == 0) return Double.NaN;
        if (!(p > 0 && p <= 100)) throw new IllegalArgumentException("percentile " + p);
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }

    double percentileMicros(double p) {
        return percentileNanos(p) / 1_000.0;
    }

    double percentileMillis(double p) {
        return percentileNanos(p) / 1_000_000.0;
    }

    double meanNanos() {
        if (sorted.length == 0) return Double.NaN;
        double sum = 0;
        for (long v : sorted) sum += v;
        return sum / sorted.length;
    }

    /** Calls per second of time spent inside the call: 1 / mean duration. */
    double callsPerSecond() {
        double mean = meanNanos();
        return mean > 0 ? 1e9 / mean : Double.NaN;
    }
}
