package fr.wasabii.voxelbench.extensions.chunky;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.BenchmarkTest;
import fr.wasabii.voxelBench.api.BuildContext;
import fr.wasabii.voxelBench.api.MetricSpec;
import fr.wasabii.voxelBench.api.ParamHelpers;
import fr.wasabii.voxelBench.api.ParamSpec;
import fr.wasabii.voxelBench.api.RichMetric;
import fr.wasabii.voxelBench.api.RichMetricSeries;
import fr.wasabii.voxelBench.api.TestCategory;
import fr.wasabii.voxelBench.api.TestCompletion;
import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.popcraft.chunky.api.ChunkyAPI;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code chunky.pregen}: Chunky's pre-generation throughput on this server,
 * and what it implies for a real map (5,000 and 10,000 block radius).
 * Each run generates a fresh area, far out in the bench world: the generated
 * chunks stay on disk.
 */
final class PregenTest implements BenchmarkTest {

    static final String ID = "chunky.pregen";

    static final int DEFAULT_RADIUS = 256;
    static final int MAX_RADIUS = 2_048;

    /** One check per second: stop requested, task cancelled by someone else. */
    static final long WATCH_PERIOD_TICKS = 20;

    private final Supplier<ChunkyBridge> bridge;
    private final int timeoutSeconds;
    private volatile PregenRun run;

    PregenTest(Supplier<ChunkyBridge> bridge, int timeoutSeconds) {
        this.bridge = bridge;
        this.timeoutSeconds = timeoutSeconds;
    }

    static TestDescriptor descriptor(String version, Supplier<ChunkyBridge> bridge) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("Chunky pre-generation")
                .description("Pre-generates a fresh square of the bench world with Chunky and reports its throughput, "
                        + "with the time it would take for a 5,000 and a 10,000 block radius. Each run generates a "
                        + "new area far from spawn; the generated chunks stay on disk.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("radius").range(32, MAX_RADIUS).defaultValue(DEFAULT_RADIUS)
                                .description("Radius of the generated area, in blocks").build(),
                        ParamSpec.stringParam("shape").defaultValue("square").suggestedValues("square", "circle")
                                .description("Chunky shape").build(),
                        ParamSpec.stringParam("pattern").defaultValue("concentric")
                                .suggestedValues("concentric", "loop", "spiral", "region")
                                .description("Chunky pattern").build(),
                        ParamSpec.intParam("x").description("Centre X (default: a random fresh area)").build(),
                        ParamSpec.intParam("z").description("Centre Z (default: a random fresh area)").build())
                .metrics(
                        MetricSpec.scalar("chunksPerSecond").unit("chunks/s").higherIsBetter(true).primary()
                                .description("Chunks generated per second, from the start of the task to its end").build(),
                        MetricSpec.scalarInt("chunks").build(),
                        MetricSpec.series("chunkyRate").unit("chunks/s").higherIsBetter(true)
                                .description("The rate Chunky reported along the run").build(),
                        MetricSpec.scalar("etaRadius5000").unit("min").higherIsBetter(false)
                                .description("Estimated time to pre-generate a 5,000 block radius at this rate").build(),
                        MetricSpec.scalar("etaRadius10000").unit("min").higherIsBetter(false)
                                .description("Estimated time to pre-generate a 10,000 block radius at this rate").build(),
                        MetricSpec.text("area").build(),
                        MetricSpec.flag("freshArea").build())
                .builder(ctx -> new PregenTest(bridge, timeoutFor(radiusOf(ctx))))
                .build();
    }

    private static int radiusOf(BuildContext ctx) {
        Object v = ctx.getParameters().get("radius");
        int r = v instanceof Number ? ((Number) v).intValue() : DEFAULT_RADIUS;
        try {
            if (v instanceof String) r = Integer.parseInt(((String) v).trim());
        } catch (NumberFormatException ignored) {
            r = DEFAULT_RADIUS;
        }
        return Math.max(32, Math.min(MAX_RADIUS, r));
    }

    /** Enough for a slow server (10 chunks/s), plus two minutes, capped at one hour. */
    static int timeoutFor(int radius) {
        return (int) Math.min(3_600, PregenMath.squareChunks(radius) / 10 + 120);
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "Chunky pre-generation"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return timeoutSeconds; }

    // No writesToWorld() (API 1.4), on purpose: the test generates in the zone's
    // world, the one we want to pre-generate. In a dedicated (flat) bench world,
    // it would measure the generation of empty terrain, not that of the map.

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        ChunkyBridge b = bridge.get();
        if (b == null) {
            done.skipped("Chunky's API is not available.");
            return;
        }
        Map<String, Object> params = ctx.getParameters();
        int radius = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "radius", DEFAULT_RADIUS, 32, MAX_RADIUS, ctx.getSender());
        String shape = ParamHelpers.paramString(params, "shape", "square").toLowerCase(Locale.ROOT);
        String pattern = ParamHelpers.paramString(params, "pattern", "concentric").toLowerCase(Locale.ROOT);

        Location zone = ctx.getTestZoneCenter();
        World world = ctx.getWorld() != null ? ctx.getWorld() : zone.getWorld();
        String worldName = world.getName();
        ChunkyAPI chunky = b.chunky();
        if (chunky.isRunning(worldName)) {
            done.skipped("Chunky is already generating " + worldName + ": wait for it to finish, or cancel it.");
            return;
        }

        PregenMath.Area area;
        if (params.containsKey("x") && params.containsKey("z")) {
            int x = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "x", 0, -29_999_984, 29_999_984, ctx.getSender());
            int z = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "z", 0, -29_999_984, 29_999_984, ctx.getSender());
            area = new PregenMath.Area(x, z, false);
        } else {
            area = freshArea(world, radius);
        }

        PregenRun r = new PregenRun(worldName, namesOf(world), PregenMath.squareChunks(radius), System::nanoTime,
                result -> succeed(done, b, area, result));
        if (!b.claim(r)) {
            done.skipped("Another chunky.pregen run is in progress.");
            return;
        }
        run = r;
        boolean started;
        try {
            started = chunky.startTask(worldName, shape, area.x, area.z, radius, radius, pattern);
        } catch (RuntimeException e) {
            started = false;
        }
        if (!started) {
            r.abort();
            b.release(r);
            done.failure("Chunky refused to start the task (shape '" + shape + "', pattern '" + pattern + "').");
            return;
        }
        watch(ctx, zone, b, r, done);
    }

    /** The world's Bukkit name, and its key when the server provides one: Chunky 1.5 names worlds by their key. */
    static Set<String> namesOf(World world) {
        Set<String> names = new HashSet<>();
        names.add(world.getName());
        // World is Keyed only in recent APIs: the check also works against the 1.17 API we compile against.
        if (world instanceof Keyed) names.add(((Keyed) world).getKey().toString());
        return names;
    }

    private static PregenMath.Area freshArea(World world, int radius) {
        double cx = 0, cz = 0, size = 59_999_968; // the vanilla border, if the real one cannot be read
        try {
            WorldBorder border = world.getWorldBorder();
            cx = border.getCenter().getX();
            cz = border.getCenter().getZ();
            size = border.getSize();
        } catch (RuntimeException ignored) {
            // On Folia, the border may be out of reach from this thread: keep the vanilla value.
        }
        return PregenMath.chooseArea(cx, cz, size, radius, new SplittableRandom());
    }

    /**
     * Once per second, on the zone's thread: a stop request cancels the task;
     * a task that disappeared without a reported completion (a
     * {@code /chunky cancel}) fails the run the second time it is seen, to give
     * the completion event time to arrive.
     */
    private void watch(BenchmarkContext ctx, Location zone, ChunkyBridge b, PregenRun r, TestCompletion done) {
        int[] missing = {0};
        Runnable[] check = new Runnable[1];
        check[0] = () -> {
            if (r.isFinished()) return;
            ChunkyAPI chunky = b.chunky();
            if (ctx.isStopRequested()) {
                if (r.abort()) {
                    chunky.cancelTask(r.world());
                    b.release(r);
                    done.failure("stopped");
                }
                return;
            }
            if (!chunky.isRunning(r.world()) && ++missing[0] >= 2 && r.abort()) {
                b.release(r);
                done.failure("The Chunky task ended without completing (cancelled with /chunky cancel?).");
                return;
            }
            ctx.runInZoneLater(zone, check[0], WATCH_PERIOD_TICKS);
        };
        ctx.runInZoneLater(zone, check[0], WATCH_PERIOD_TICKS);
    }

    private static void succeed(TestCompletion done, ChunkyBridge b, PregenMath.Area area, PregenRun.Result result) {
        b.release(b.active());
        double rate = result.chunksPerSecond();
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("chunksPerSecond", RichMetric.of(rate).unit("chunks/s").higherIsBetter(true)
                .label("Chunks generated per second").precision(1).build());
        metrics.put("chunks", RichMetric.ofInt(result.chunks).label("Chunks generated").build());
        if (result.rates.length >= 2) {
            metrics.put("chunkyRate", RichMetricSeries.of(result.rates).unit("chunks/s").higherIsBetter(true)
                    .label("Rate reported by Chunky").precision(1).build());
        }
        metrics.put("etaRadius5000", RichMetric.of(PregenMath.etaMinutes(5_000, rate)).unit("min").higherIsBetter(false)
                .label("Estimated time, 5,000 block radius").precision(0).build());
        metrics.put("etaRadius10000", RichMetric.of(PregenMath.etaMinutes(10_000, rate)).unit("min").higherIsBetter(false)
                .label("Estimated time, 10,000 block radius").precision(0).build());
        metrics.put("area", String.format(Locale.ROOT, "centre %d, %d", (long) area.x, (long) area.z));
        metrics.put("freshArea", area.fresh);
        done.success(result.seconds, metrics);
    }

    /** Timeout: the engine calls cleanup(), and we cancel the task if it is still running. */
    @Override
    public void cleanup() {
        PregenRun r = run;
        ChunkyBridge b = bridge.get();
        if (r != null && b != null && r.abort()) {
            try {
                b.chunky().cancelTask(r.world());
            } finally {
                b.release(r);
            }
        }
    }
}
