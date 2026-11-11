package fr.wasabii.voxelbench.extensions.vault;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import fr.wasabii.voxelBench.api.testing.CapturingCompletion;
import fr.wasabii.voxelBench.api.testing.MockBenchmarkContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What can be checked without a server: the early exits and the descriptors. */
class VaultTestsTest {

    @Test
    void economy_withoutProvider_isSkipped_once() throws Exception {
        BenchmarkContext ctx = MockBenchmarkContext.builder().build();
        CapturingCompletion done = new CapturingCompletion();
        new EconomyTest(() -> null).run(ctx, done);

        TestResult r = done.awaitResult(Duration.ofSeconds(5));
        assertEquals(TestResult.Status.SKIPPED, r.getStatus());
        assertEquals(1, done.getInvocationCount());
    }

    @Test
    void permissions_withoutProvider_isSkipped_once() throws Exception {
        BenchmarkContext ctx = MockBenchmarkContext.builder().build();
        CapturingCompletion done = new CapturingCompletion();
        new PermissionTest(() -> null).run(ctx, done);

        TestResult r = done.awaitResult(Duration.ofSeconds(5));
        assertEquals(TestResult.Status.SKIPPED, r.getStatus());
        assertEquals(1, done.getInvocationCount());
    }

    @Test
    void descriptors_declareIdsParamsAndAPrimaryMetric() {
        TestDescriptor eco = EconomyTest.descriptor("0.1.0", () -> null);
        assertEquals("vault.economy", eco.getId());
        assertTrue(eco.getParams().stream().anyMatch(p -> p.getName().equals("write")));
        assertEquals(1, eco.getMetrics().stream().filter(m -> m.isPrimary()).count());

        TestDescriptor perms = PermissionTest.descriptor("0.1.0", () -> null);
        assertEquals("vault.permissions", perms.getId());
        assertEquals(1, perms.getMetrics().stream().filter(m -> m.isPrimary()).count());
    }

    @Test
    void testAccount_isStableAcrossRuns() {
        // The same account on every run: only one test account is created with the provider.
        assertEquals(EconomyTest.TEST_ACCOUNT, java.util.UUID.nameUUIDFromBytes(
                "VoxelBench:#voxelbench".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals(3, EconomyTest.TEST_ACCOUNT.version());
    }
}
