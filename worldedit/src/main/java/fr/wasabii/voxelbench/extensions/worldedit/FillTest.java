package fr.wasabii.voxelbench.extensions.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.block.BlockTypes;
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
import org.bukkit.Location;
import org.bukkit.World;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code worldedit.fill}: a {@code //set} on a cube above the bench zone, then
 * its {@code //undo}. Throughput in blocks per second, and the worst tick
 * during the edit: that is where WorldEdit (which blocks the tick) and FAWE
 * (which does not) part ways.
 */
final class FillTest implements BenchmarkTest {

    static final String ID = "worldedit.fill";

    private final Supplier<Engine> engine;
    private volatile EditRunner runner;

    FillTest(Supplier<Engine> engine) {
        this.engine = engine;
    }

    static TestDescriptor descriptor(String version, Supplier<Engine> engine) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("WorldEdit fill")
                .description("Fills a cube above the bench zone with WorldEdit or FastAsyncWorldEdit (//set), then "
                        + "undoes it. Reports blocks per second and the longest server tick during the edit: "
                        + "WorldEdit edits on the server thread, FAWE does not.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("size").range(8, 128).defaultValue(64)
                                .description("Edge of the cube, in blocks (64: 262,144 blocks)").build(),
                        ParamSpec.stringParam("block").defaultValue("stone")
                                .suggestedValues("stone", "glass", "oak_planks", "redstone_block")
                                .description("Block to fill with").build())
                .metrics(
                        MetricSpec.scalar("blocksPerSecond").unit("blocks/s").higherIsBetter(true).primary()
                                .description("Blocks set per second of edit").build(),
                        MetricSpec.scalar("worstTickMs").unit("ms").higherIsBetter(false)
                                .description("Longest interval between two server ticks during the edit").build(),
                        MetricSpec.scalar("editMs").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("undoMs").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalarInt("blocks").build(),
                        MetricSpec.text("engine").build())
                .builder(ctx -> new FillTest(engine))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "WorldEdit fill"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return 300; }

    /**
     * The test writes blocks (API 1.4, VoxelBench 2.10.0): {@code /bench test} runs
     * it in a dedicated bench world, never in the players' world, even though the
     * edit is undone at the end. No {@code @Override} as long as the extension
     * compiles against API 1.3 (VoxelBench 2.9.0), which lacks this method: a
     * VoxelBench 2.10.0 calls it, a 2.9.0 ignores it, so the same jar serves both.
     */
    public boolean writesToWorld() { return true; }

    /**
     * With {@link #writesToWorld()}, the player is brought above the zone: it is
     * loaded, so the measurement does not include chunk loading.
     */
    @Override public boolean requiresPlayerPresence() { return true; }

    /** {@code stone} or {@code minecraft:stone}. */
    static String blockId(String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        return n.contains(":") ? n : "minecraft:" + n;
    }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        if (ctx.isRegionized()) {
            done.skipped("WorldEdit does not run on Folia.");
            return;
        }
        Engine e = engine.get();
        Map<String, Object> params = ctx.getParameters();
        int size = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "size", 64, 8, 128, ctx.getSender());
        String block = ParamHelpers.paramString(params, "block", "stone");
        BlockType type = BlockTypes.get(blockId(block));
        if (type == null) {
            done.failure("Unknown block '" + block + "'.");
            return;
        }

        Location zone = ctx.getTestZoneCenter();
        World world = zone.getWorld();
        Box box = Box.above(zone.getBlockX(), zone.getBlockY(), zone.getBlockZ(), size,
                world.getMinHeight(), world.getMaxHeight() - 1);
        com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(world);
        CuboidRegion region = new CuboidRegion(weWorld, BlockVector3.at(box.x0, box.y0, box.z0),
                BlockVector3.at(box.x1(), box.y1(), box.z1()));

        EditRunner.Edit edit = new EditRunner.Edit() {
            private EditSession session;

            @Override
            public long apply() throws Exception {
                session = EditRunner.newSession(weWorld);
                try {
                    int set = session.setBlocks(region, type.getDefaultState());
                    return set > 0 ? set : box.volume();
                } finally {
                    session.close();
                }
            }

            @Override
            public void undo() throws Exception {
                if (session == null) return;
                try (EditSession undo = EditRunner.newSession(weWorld)) {
                    session.undo(undo);
                }
            }
        };
        EditRunner r = new EditRunner(ctx, done, e, edit, t -> metrics(t, e));
        runner = r;
        r.start();
    }

    private static Map<String, Object> metrics(EditRunner.Timings t, Engine e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("blocksPerSecond", RichMetric.of(t.editMs > 0 ? t.changed / (t.editMs / 1e3) : Double.NaN)
                .unit("blocks/s").higherIsBetter(true).label("Blocks set per second").precision(0).build());
        m.put("worstTickMs", RichMetric.of(t.worstTickMs).unit("ms").higherIsBetter(false)
                .label("Longest server tick during the edit").precision(1).build());
        m.put("editMs", RichMetric.of(t.editMs).unit("ms").higherIsBetter(false).label("Edit time").precision(1).build());
        m.put("undoMs", RichMetric.of(t.undoMs).unit("ms").higherIsBetter(false).label("Undo time").precision(1).build());
        m.put("blocks", RichMetric.ofInt(t.changed).label("Blocks set").build());
        m.put("engine", e.label());
        return m;
    }

    @Override
    public void cleanup() {
        EditRunner r = runner;
        if (r != null) r.undoQuietly();
    }
}
