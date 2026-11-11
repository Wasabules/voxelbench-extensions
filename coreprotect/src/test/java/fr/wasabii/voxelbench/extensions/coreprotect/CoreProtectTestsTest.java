package fr.wasabii.voxelbench.extensions.coreprotect;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import fr.wasabii.voxelBench.api.testing.CapturingCompletion;
import fr.wasabii.voxelBench.api.testing.MockBenchmarkContext;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreProtectTestsTest {

    private static TestResult runSkipped(fr.wasabii.voxelBench.api.BenchmarkTest test, BenchmarkContext ctx) throws Exception {
        CapturingCompletion done = new CapturingCompletion();
        test.run(ctx, done);
        TestResult r = done.awaitResult(Duration.ofSeconds(5));
        assertEquals(1, done.getInvocationCount());
        return r;
    }

    @Test
    void logging_refusesToWrite_withoutWriteTrue_evenWithoutCoreProtect() throws Exception {
        // The write guard comes BEFORE everything: without write=true, nothing is asked of CoreProtect.
        boolean[] asked = {false};
        LoggingTest test = new LoggingTest(() -> {
            asked[0] = true;
            return null;
        }, () -> "SQLite");
        TestResult r = runSkipped(test, MockBenchmarkContext.builder().build());
        assertEquals(TestResult.Status.SKIPPED, r.getStatus());
        assertFalse(asked[0], "CoreProtect must not be touched without write=true");
    }

    @Test
    void logging_withWriteButNoCoreProtect_isSkipped() throws Exception {
        TestResult r = runSkipped(new LoggingTest(() -> null, () -> "SQLite"),
                MockBenchmarkContext.builder().param("write", true).build());
        assertEquals(TestResult.Status.SKIPPED, r.getStatus());
    }

    @Test
    void lookup_withoutCoreProtect_isSkipped() throws Exception {
        TestResult r = runSkipped(new LookupTest(() -> null, () -> "SQLite"), MockBenchmarkContext.builder().build());
        assertEquals(TestResult.Status.SKIPPED, r.getStatus());
    }

    @Test
    void loggedPositions_areDistinct_forTheLargestRun() {
        Location base = new Location(null, 100_000, 64, 100_000);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100_000; i++) {
            Location l = LoggingTest.positionOf(base, i);
            assertTrue(seen.add(l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ()), "duplicate at " + i);
            // Everything fits in the area the lookup covers: 100 × 100 columns, 10 layers.
            assertTrue(l.getBlockX() - base.getBlockX() < 100 && l.getBlockZ() - base.getBlockZ() < 100);
            assertTrue(l.getBlockY() - base.getBlockY() < 10);
        }
    }

    @Test
    void randomPositions_stayAroundTheCentre_andAreReproducible() {
        Location centre = new Location(null, 10, 70, -20);
        List<Location> a = LookupTest.randomAround(centre, 200, 512, new SplittableRandom(7));
        List<Location> b = LookupTest.randomAround(centre, 200, 512, new SplittableRandom(7));
        assertEquals(200, a.size());
        for (int i = 0; i < a.size(); i++) {
            Location l = a.get(i);
            assertTrue(Math.abs(l.getBlockX() - 10) <= 512 && Math.abs(l.getBlockZ() + 20) <= 512);
            assertTrue(Math.abs(l.getBlockY() - 70) <= 16);
            assertEquals(l, b.get(i));
        }
    }

    @Test
    void descriptors_haveOnePrimaryMetric_andTheWriteGuardIsDeclared() {
        TestDescriptor lookup = LookupTest.descriptor("0.1.0", () -> null, () -> "SQLite");
        TestDescriptor logging = LoggingTest.descriptor("0.1.0", () -> null, () -> "SQLite");
        assertEquals(1, lookup.getMetrics().stream().filter(m -> m.isPrimary()).count());
        assertEquals(1, logging.getMetrics().stream().filter(m -> m.isPrimary()).count());
        assertTrue(logging.getParams().stream().anyMatch(p -> p.getName().equals("write")));
        assertFalse(lookup.getParams().stream().anyMatch(p -> p.getName().equals("write")), "lookup is read-only");
    }
}
