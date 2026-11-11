package fr.wasabii.voxelbench.extensions.coreprotect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LatencyStatsTest {

    @Test
    void nearestRank_onOneToHundred() {
        long[] v = new long[100];
        for (int i = 0; i < 100; i++) v[99 - i] = (i + 1) * 1_000L; // out of order
        LatencyStats s = new LatencyStats(v, 100);
        assertEquals(50_000, s.percentileNanos(50));
        assertEquals(99_000, s.percentileNanos(99));
        assertEquals(100_000, s.percentileNanos(100));
        assertEquals(1_000, s.percentileNanos(0.5));
        assertEquals(99.0, s.percentileMicros(99));
    }

    @Test
    void onlyTheFirstCountSamplesAreRead() {
        long[] v = {5, 1, 3, 1_000_000};
        LatencyStats s = new LatencyStats(v, 3);
        assertEquals(3, s.count());
        assertEquals(5, s.percentileNanos(100));
        assertEquals(3.0, s.meanNanos());
    }

    @Test
    void callsPerSecond_isTheInverseOfTheMean() {
        LatencyStats s = new LatencyStats(new long[]{1_000, 3_000}, 2); // mean 2 µs
        assertEquals(500_000.0, s.callsPerSecond(), 1e-6);
    }

    @Test
    void empty_givesNaN_andBadInputsThrow() {
        LatencyStats s = new LatencyStats(new long[4], 0);
        assertTrue(Double.isNaN(s.percentileNanos(50)));
        assertTrue(Double.isNaN(s.callsPerSecond()));
        assertThrows(IllegalArgumentException.class, () -> new LatencyStats(new long[2], 3));
        assertThrows(IllegalArgumentException.class, () -> new LatencyStats(new long[]{1}, 1).percentileNanos(0));
    }
}
