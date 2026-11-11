package fr.wasabii.voxelbench.extensions.chunky;

import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import fr.wasabii.voxelBench.api.testing.CapturingCompletion;
import fr.wasabii.voxelBench.api.testing.MockBenchmarkContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkyTestsTest {

    @Test
    void squareChunks_matchesChunkysWalk() {
        assertEquals(1, PregenMath.squareChunks(0));
        assertEquals(9, PregenMath.squareChunks(16));      // 3 × 3
        assertEquals(1_089, PregenMath.squareChunks(256)); // 33 × 33
        assertEquals(393_129, PregenMath.squareChunks(5_000)); // ⌈5000 / 16⌉ = 313: (2 × 313 + 1)² = 627²
    }

    @Test
    void eta_isChunksOverRate() {
        // 1,089 chunks at 10.89 chunks/s: 100 s, i.e. 1.67 min.
        assertEquals(100 / 60.0, PregenMath.etaMinutes(256, 10.89), 1e-9);
        assertTrue(Double.isNaN(PregenMath.etaMinutes(256, 0)));
    }

    @Test
    void freshArea_staysInsideTheBorder_andFarFromItsCentre() {
        SplittableRandom random = new SplittableRandom(42);
        for (int i = 0; i < 1_000; i++) {
            PregenMath.Area a = PregenMath.chooseArea(100, -200, 59_999_968, 2_048, random);
            assertTrue(a.fresh);
            double dx = Math.abs(a.x - 100), dz = Math.abs(a.z + 200);
            double far = Math.max(dx, dz);
            assertTrue(far >= PregenMath.MIN_DISTANCE - 16 && far <= PregenMath.MAX_DISTANCE + 16, "distance " + far);
            assertEquals(8, Math.floorMod((long) a.x, 16)); // center of a chunk
        }
    }

    @Test
    void smallBorder_fallsBackToItsCentre_notFresh() {
        PregenMath.Area a = PregenMath.chooseArea(5, 6, 10_000, 256, new SplittableRandom(1));
        assertFalse(a.fresh);
        assertEquals(5, a.x);
        assertEquals(6, a.z);
    }

    @Test
    void run_reportsOnce_withTheLargestChunkCount_andChunkysRates() {
        long[] now = {0};
        List<PregenRun.Result> results = new ArrayList<>();
        PregenRun run = new PregenRun("bench", Set.of("bench"), 1_089, () -> now[0], results::add);
        now[0] = 5_000_000_000L;
        run.onProgress(400, 80.0, false);
        run.onProgress(300, 0, false); // a late report does not move the count back
        now[0] = 10_000_000_000L;
        run.onProgress(1_089, 120.0, true); // the "complete" progress event...
        run.onComplete();                   // ...then the completion event: a single result
        assertEquals(1, results.size());
        PregenRun.Result r = results.get(0);
        assertEquals(1_089, r.chunks);
        assertEquals(10.0, r.seconds, 1e-9);
        assertEquals(108.9, r.chunksPerSecond(), 1e-9);
        assertEquals(2, r.rates.length);
        assertFalse(run.abort(), "already finished");
    }

    @Test
    void run_withoutProgress_usesTheExpectedCount_andAbortWins() {
        List<PregenRun.Result> results = new ArrayList<>();
        PregenRun fast = new PregenRun("bench", Set.of("bench"), 9, () -> 1_000_000_000L, results::add);
        fast.onComplete();
        assertEquals(9, results.get(0).chunks);

        PregenRun stopped = new PregenRun("bench", Set.of("bench"), 9, System::nanoTime, results::add);
        assertTrue(stopped.abort());
        stopped.onComplete(); // the completion event after a stop reports nothing
        assertEquals(1, results.size());
    }

    @Test
    void events_matchTheBukkitNameOrTheKey() {
        // Chunky 1.5: "minecraft:overworld" for the world "world".
        PregenRun run = new PregenRun("world", Set.of("world", "minecraft:overworld"), 9, System::nanoTime, r -> { });
        assertTrue(run.concerns("world"));
        assertTrue(run.concerns("minecraft:overworld"));
        assertFalse(run.concerns("minecraft:the_nether"));
    }

    @Test
    void withoutChunky_isSkipped() throws Exception {
        CapturingCompletion done = new CapturingCompletion();
        new PregenTest(() -> null, 60).run(MockBenchmarkContext.builder().build(), done);
        assertEquals(TestResult.Status.SKIPPED, done.awaitResult(Duration.ofSeconds(5)).getStatus());
    }

    @Test
    void timeout_growsWithTheRadius_andIsCapped() {
        assertEquals(1_089 / 10 + 120, PregenTest.timeoutFor(256));
        assertEquals(3_600, PregenTest.timeoutFor(2_048));
    }

    @Test
    void descriptor_hasOnePrimaryMetric() {
        TestDescriptor d = PregenTest.descriptor("0.1.0", () -> null);
        assertEquals("chunky.pregen", d.getId());
        assertEquals(1, d.getMetrics().stream().filter(m -> m.isPrimary()).count());
    }
}
