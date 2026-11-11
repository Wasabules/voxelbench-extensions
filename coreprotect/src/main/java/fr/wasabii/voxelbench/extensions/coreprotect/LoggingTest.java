package fr.wasabii.voxelbench.extensions.coreprotect;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.BenchmarkTest;
import fr.wasabii.voxelBench.api.MetricSpec;
import fr.wasabii.voxelBench.api.ParamHelpers;
import fr.wasabii.voxelBench.api.ParamSpec;
import fr.wasabii.voxelBench.api.RichMetric;
import fr.wasabii.voxelBench.api.TestCategory;
import fr.wasabii.voxelBench.api.TestCompletion;
import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code coreprotect.logging}: the log's write throughput. The test puts N
 * entries in CoreProtect's queue, from the server thread as any plugin would,
 * then waits until they are all in the database. It WRITES to the database:
 * it refuses to run without {@code write=true}, and its rows stay there, under
 * the {@code #voxelbench} user, far out in the bench world.
 */
final class LoggingTest implements BenchmarkTest {

    static final String ID = "coreprotect.logging";

    /** The user of the test entries: the # marks a source that is not a player, like #tnt. */
    static final String USER = "#voxelbench";

    /** Offset of the entries: far from anything built around the bench zone. */
    static final int OFFSET_BLOCKS = 100_000;

    static final int ENTRIES_PER_TICK = 1_000;

    /** The "block placed" action in CoreProtect lookups. */
    static final int ACTION_PLACEMENT = 1;

    private final Supplier<CoreProtectAPI> coreProtect;
    private final Supplier<String> storage;

    LoggingTest(Supplier<CoreProtectAPI> coreProtect, Supplier<String> storage) {
        this.coreProtect = coreProtect;
        this.storage = storage;
    }

    static TestDescriptor descriptor(String version, Supplier<CoreProtectAPI> coreProtect, Supplier<String> storage) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("CoreProtect logging")
                .description("Queues block placements in CoreProtect's log from the server thread and times how long "
                        + "they take to reach the database. Writes test rows, under the #voxelbench user, far away in "
                        + "the bench world: it only runs with write=true.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.booleanParam("write").defaultValue(false)
                                .description("Required: allows the test to write rows to CoreProtect's database").build(),
                        ParamSpec.intParam("entries").range(100, 100_000).defaultValue(2_000)
                                .description("Placements logged").build())
                .metrics(
                        MetricSpec.scalar("rowsPerSecond").unit("rows/s").higherIsBetter(true).primary()
                                .description("Rows written to the database per second, from the first queued entry").build(),
                        MetricSpec.scalar("flushSeconds").unit("s").higherIsBetter(false).build(),
                        MetricSpec.scalar("queueMicrosPerEntry").unit("µs").higherIsBetter(false)
                                .description("Server-thread time to queue one entry").build(),
                        MetricSpec.scalarInt("entries").build(),
                        MetricSpec.text("storage").build())
                .builder(ctx -> new LoggingTest(coreProtect, storage))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "CoreProtect logging"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return 300; }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        Map<String, Object> params = ctx.getParameters();
        if (!ParamHelpers.paramBoolean(params, "write", false)) {
            done.skipped("coreprotect.logging writes test rows to CoreProtect's database (user #voxelbench). "
                    + "Run it with write=true to allow it.");
            return;
        }
        CoreProtectAPI cp = coreProtect.get();
        if (cp == null) {
            done.skipped("CoreProtect is not enabled, or its API is older than v" + VoxelBenchCoreProtect.MIN_API_VERSION
                    + " (CoreProtect 22).");
            return;
        }
        int entries = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "entries", 2_000, 100, 100_000, ctx.getSender());
        Location zone = ctx.getTestZoneCenter();
        World world = zone.getWorld();
        Location base = new Location(world, zone.getBlockX() + OFFSET_BLOCKS, zone.getBlockY(), zone.getBlockZ() + OFFSET_BLOCKS);
        BlockData stone = Material.STONE.createBlockData();
        String storageName = storage.get();

        long startNs = System.nanoTime();
        long startEpochSeconds = System.currentTimeMillis() / 1000;
        long[] queuedNs = {0};
        int[] queued = {0};
        TickLoop.run(ctx, zone, () -> {
            long t0 = System.nanoTime();
            for (int i = 0; i < ENTRIES_PER_TICK && queued[0] < entries; i++, queued[0]++) {
                cp.logPlacement(USER, positionOf(base, queued[0]), Material.STONE, stone);
            }
            queuedNs[0] += System.nanoTime() - t0;
            return queued[0] < entries;
        }, () -> {
            Thread waiter = new Thread(() -> waitForRows(ctx, done, cp, base, entries, startNs, startEpochSeconds,
                    queuedNs[0], storageName), "VoxelBench-CoreProtect flush");
            waiter.setDaemon(true);
            waiter.start();
        }, () -> done.failure("stopped"),
                e -> done.failure("CoreProtect refused an entry: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
    }

    /** The position of the i-th entry: a grid of 100 × 100 columns, at most 10 layers high. */
    static Location positionOf(Location base, int i) {
        return new Location(base.getWorld(), base.getBlockX() + i % 100, base.getBlockY() + i / 10_000,
                base.getBlockZ() + (i / 100) % 100);
    }

    /**
     * Waits until every entry is in the database, by asking for the N-th row of
     * the test user within the run's time window: it exists as soon as N rows
     * are written. A one-row page, not N rows fetched back.
     */
    private static void waitForRows(BenchmarkContext ctx, TestCompletion done, CoreProtectAPI cp, Location base,
                                    int entries, long startNs, long startEpochSeconds, long queuedNs, String storageName) {
        int radius = 100;
        Location centre = new Location(base.getWorld(), base.getBlockX() + 50, base.getBlockY(), base.getBlockZ() + 50);
        try {
            while (true) {
                if (ctx.isStopRequested()) {
                    done.failure("stopped");
                    return;
                }
                // Since the start of the run, with a 5 s margin: rows from a previous run stay out.
                int window = (int) (System.currentTimeMillis() / 1000 - startEpochSeconds) + 5;
                // Mutable lists: CoreProtect modifies the ones it is given
                // (List.of threw UnsupportedOperationException).
                List<String[]> last = cp.performPartialLookup(window, new ArrayList<>(List.of(USER)), null, null, null,
                        new ArrayList<>(List.of(ACTION_PLACEMENT)), radius, centre, entries - 1, 1);
                if (last != null && !last.isEmpty()) break;
                if (ctx.getRemainingTimeoutSeconds() <= 5) {
                    done.failure("CoreProtect had not written the " + entries + " entries before the time limit ("
                            + storageName + ").");
                    return;
                }
                Thread.sleep(200);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            done.failure("interrupted");
            return;
        } catch (RuntimeException e) {
            done.failure("CoreProtect lookup failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return;
        }
        double seconds = (System.nanoTime() - startNs) / 1e9;
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("rowsPerSecond", RichMetric.of(entries / seconds).unit("rows/s").higherIsBetter(true)
                .label("Rows written per second").precision(0).build());
        metrics.put("flushSeconds", RichMetric.of(seconds).unit("s").higherIsBetter(false)
                .label("Time until every entry was in the database").precision(2).build());
        metrics.put("queueMicrosPerEntry", RichMetric.of(queuedNs / 1_000.0 / entries).unit("µs").higherIsBetter(false)
                .label("Queueing time per entry").precision(2).build());
        metrics.put("entries", RichMetric.ofInt(entries).label("Entries logged").build());
        metrics.put("storage", storageName);
        done.success(seconds, metrics);
    }
}
