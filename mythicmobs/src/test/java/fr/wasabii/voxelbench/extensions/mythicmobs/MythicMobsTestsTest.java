package fr.wasabii.voxelbench.extensions.mythicmobs;

import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import fr.wasabii.voxelBench.api.testing.CapturingCompletion;
import fr.wasabii.voxelBench.api.testing.MockBenchmarkContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MythicMobsTestsTest {

    @Test
    void offsets_fillTheDisc_withoutStacking() {
        List<double[]> o = SpawnLayout.offsets(200, 12);
        assertEquals(200, o.size());
        for (int i = 0; i < o.size(); i++) {
            double r = Math.hypot(o.get(i)[0], o.get(i)[1]);
            assertTrue(r <= 12 + 1e-9, "outside the disc: " + r);
            for (int j = 0; j < i; j++) {
                double d = Math.hypot(o.get(i)[0] - o.get(j)[0], o.get(i)[1] - o.get(j)[1]);
                assertTrue(d > 0.5, "two creatures on the same spot: " + i + " and " + j);
            }
        }
    }

    @Test
    void offsets_areTheSameEveryRun() {
        assertEquals(SpawnLayout.offsets(50, 12).get(17)[0], SpawnLayout.offsets(50, 12).get(17)[0]);
    }

    @Test
    void shares_addUpToTheTotal() {
        for (int zones = 1; zones <= 9; zones++) {
            int sum = 0;
            for (int i = 0; i < zones; i++) sum += SpawnLayout.share(100, zones, i);
            assertEquals(100, sum);
        }
        assertEquals(34, SpawnLayout.share(100, 3, 0));
        assertEquals(33, SpawnLayout.share(100, 3, 2));
    }

    @Test
    void arena_floorCoversEverySpawnPoint_andTheWallSurroundsIt() {
        int radius = 12;
        java.util.Set<String> floor = new java.util.HashSet<>();
        for (int[] o : Arena.floorOffsets(radius)) floor.add(o[0] + "," + o[1]);
        for (double[] o : SpawnLayout.offsets(200, radius)) {
            String cell = (int) Math.floor(o[0]) + "," + (int) Math.floor(o[1]);
            assertTrue(floor.contains(cell), "spawn point without floor: " + cell);
        }
        for (int[] w : Arena.wallOffsets(radius)) {
            double d = Math.hypot(w[0], w[1]);
            assertTrue(d > radius + 0.5, "wall inside the spawn disc at " + d);
        }
        assertTrue(Arena.wallOffsets(radius).size() > 60, "the wall must close the ring");
    }

    @Test
    void withoutMythicMobs_isSkipped() throws Exception {
        CapturingCompletion done = new CapturingCompletion();
        new LoadTest(() -> null, () -> "?", 60).run(MockBenchmarkContext.builder().build(), done);
        assertEquals(TestResult.Status.SKIPPED, done.awaitResult(Duration.ofSeconds(5)).getStatus());
        assertEquals(1, done.getInvocationCount());
    }

    @Test
    void timeout_coversTheHoldWindow() {
        assertEquals(150, LoadTest.timeoutFor(30));
    }

    @Test
    void descriptor_hasOnePrimaryMetric_andSuggestsTheGivenMobs() {
        TestDescriptor d = LoadTest.descriptor("0.1.0", () -> null, () -> "?", new String[]{"SkeletalKnight", "AngrySludge"});
        assertEquals("mythicmobs.load", d.getId());
        assertEquals(1, d.getMetrics().stream().filter(m -> m.isPrimary()).count());
        assertTrue(d.getParams().stream().filter(p -> p.getName().equals("mob"))
                .anyMatch(p -> p.getSuggestedValues().contains("AngrySludge")));
    }
}
