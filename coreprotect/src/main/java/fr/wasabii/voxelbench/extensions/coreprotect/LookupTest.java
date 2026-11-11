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
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code coreprotect.lookup}: how long a moderator waits on
 * {@code /co inspect} and {@code /co lookup}. Read-only. The inspected blocks
 * are those of the most recent rows of the log (blocks that have a history,
 * like the ones people actually inspect); when there are no rows, random
 * positions around spawn.
 */
final class LookupTest implements BenchmarkTest {

    static final String ID = "coreprotect.lookup";

    private final Supplier<CoreProtectAPI> coreProtect;
    private final Supplier<String> storage;

    LookupTest(Supplier<CoreProtectAPI> coreProtect, Supplier<String> storage) {
        this.coreProtect = coreProtect;
        this.storage = storage;
    }

    static TestDescriptor descriptor(String version, Supplier<CoreProtectAPI> coreProtect, Supplier<String> storage) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("CoreProtect lookups")
                .description("Times CoreProtect's database lookups the way moderators use them: block inspections "
                        + "(/co inspect) on recently logged blocks, and area lookups (/co lookup radius time). "
                        + "Read-only, on a separate thread.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("samples").range(1, 500).defaultValue(50)
                                .description("Blocks inspected, and areas looked up").build(),
                        ParamSpec.intParam("radius").range(1, 50).defaultValue(5)
                                .description("Radius of each area lookup, in blocks").build(),
                        ParamSpec.intParam("time").range(3_600, 31_536_000).defaultValue(604_800)
                                .description("Time window of the lookups, in seconds (default: 7 days)").build(),
                        ParamSpec.stringParam("world")
                                .description("World of the random positions when the log is empty (default: the first world)").build())
                .metrics(
                        MetricSpec.scalar("inspectLatencyP50").unit("ms").higherIsBetter(false).primary()
                                .description("Median time of a block inspection").build(),
                        MetricSpec.scalar("inspectLatencyP99").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("areaLatencyP50").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("areaLatencyP99").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("recentLookupMs").unit("ms").higherIsBetter(false)
                                .description("Time to read the most recent rows of the whole log").build(),
                        MetricSpec.scalar("rowsPerInspect").unit("rows").build(),
                        MetricSpec.text("targets").build(),
                        MetricSpec.text("storage").build())
                .builder(ctx -> new LookupTest(coreProtect, storage))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "CoreProtect lookups"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return 300; }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        CoreProtectAPI cp = coreProtect.get();
        if (cp == null) {
            done.skipped("CoreProtect is not enabled, or its API is older than v" + VoxelBenchCoreProtect.MIN_API_VERSION
                    + " (CoreProtect 22).");
            return;
        }
        Map<String, Object> params = ctx.getParameters();
        int samples = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "samples", 50, 1, 500, ctx.getSender());
        int radius = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "radius", 5, 1, 50, ctx.getSender());
        int time = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "time", 604_800, 3_600, 31_536_000, ctx.getSender());
        String worldName = ParamHelpers.paramString(params, "world", null);
        World fallbackWorld = worldName == null ? Bukkit.getWorlds().get(0) : Bukkit.getWorld(worldName);
        if (fallbackWorld == null) {
            done.failure("Unknown world '" + worldName + "'.");
            return;
        }
        // Read on the server thread: the spawn cannot be read from a thread of our own.
        Location spawn = fallbackWorld.getSpawnLocation();
        String storageName = storage.get();

        Thread worker = new Thread(() -> measure(ctx, done, cp, samples, radius, time, spawn, storageName),
                "VoxelBench-CoreProtect lookups");
        worker.setDaemon(true);
        worker.start();
    }

    /** On a thread of our own: each lookup is a blocking SQL query. */
    private static void measure(BenchmarkContext ctx, TestCompletion done, CoreProtectAPI cp, int samples, int radius,
                                int time, Location spawn, String storageName) {
        long startNs = System.nanoTime();
        try {
            // 1. The most recent rows of the whole log, one page.
            long r0 = System.nanoTime();
            List<String[]> recent = cp.performPartialLookup(time, null, null, null, null, null, 0, null, 0, samples);
            double recentMs = (System.nanoTime() - r0) / 1e6;

            List<Location> targets = new ArrayList<>();
            if (recent != null) {
                for (String[] row : recent) {
                    CoreProtectAPI.ParseResult p = cp.parseResult(row);
                    World w = Bukkit.getWorld(p.worldName());
                    if (w != null) targets.add(new Location(w, p.getX(), p.getY(), p.getZ()));
                }
            }
            boolean fromHistory = !targets.isEmpty();
            if (!fromHistory) targets = randomAround(spawn, samples, 512, new SplittableRandom(samples * 31L + time));

            // 2. The inspections, then the area lookups, on the same blocks.
            long[] inspect = new long[targets.size()];
            long[] area = new long[targets.size()];
            long rows = 0;
            int n = 0;
            for (Location loc : targets) {
                if (ctx.isStopRequested()) {
                    done.failure("stopped");
                    return;
                }
                long i0 = System.nanoTime();
                List<String[]> found = cp.blockLookup(loc.getBlock(), time);
                inspect[n] = System.nanoTime() - i0;
                rows += found == null ? 0 : found.size();

                long a0 = System.nanoTime();
                cp.performLookup(time, null, null, null, null, null, radius, loc);
                area[n] = System.nanoTime() - a0;
                n++;
            }

            LatencyStats in = new LatencyStats(inspect, n);
            LatencyStats ar = new LatencyStats(area, n);
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("inspectLatencyP50", ms(in.percentileMillis(50), "Block inspection p50"));
            metrics.put("inspectLatencyP99", ms(in.percentileMillis(99), "Block inspection p99"));
            metrics.put("areaLatencyP50", ms(ar.percentileMillis(50), "Area lookup p50 (radius " + radius + ")"));
            metrics.put("areaLatencyP99", ms(ar.percentileMillis(99), "Area lookup p99 (radius " + radius + ")"));
            metrics.put("recentLookupMs", ms(recentMs, "Most recent rows of the whole log"));
            metrics.put("rowsPerInspect", RichMetric.of(n == 0 ? 0 : (double) rows / n).unit("rows")
                    .label("Rows per inspection").precision(1).build());
            metrics.put("targets", fromHistory ? "recently logged blocks" : "random positions (no row in the time window)");
            metrics.put("storage", storageName);
            done.success((System.nanoTime() - startNs) / 1e9, metrics);
        } catch (RuntimeException e) {
            done.failure("CoreProtect lookup failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static RichMetric ms(double value, String label) {
        return RichMetric.of(value).unit("ms").higherIsBetter(false).label(label).precision(2).build();
    }

    /**
     * Random positions in a square of side 2 × spread around {@code center},
     * within ±16 blocks of its height and inside the world's limits.
     * Reads nothing from the world: safe to use off the server thread.
     */
    static List<Location> randomAround(Location center, int count, int spread, SplittableRandom random) {
        World w = center.getWorld();
        int minY = w == null ? -64 : w.getMinHeight();
        int maxY = w == null ? 319 : w.getMaxHeight() - 1;
        List<Location> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int x = center.getBlockX() + random.nextInt(-spread, spread + 1);
            int z = center.getBlockZ() + random.nextInt(-spread, spread + 1);
            int y = Math.max(minY, Math.min(maxY, center.getBlockY() + random.nextInt(-16, 17)));
            out.add(new Location(w, x, y, z));
        }
        return out;
    }
}
