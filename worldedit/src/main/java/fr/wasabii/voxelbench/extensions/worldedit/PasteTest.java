package fr.wasabii.voxelbench.extensions.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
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
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code worldedit.paste}: a {@code //copy} of the cube centered on the ground of
 * the bench zone (terrain and structures included), a {@code //paste} next to it,
 * then its {@code //undo}. A paste writes varied blocks, with their states:
 * closer to a real build than a uniform fill.
 */
final class PasteTest implements BenchmarkTest {

    static final String ID = "worldedit.paste";

    private final Supplier<Engine> engine;
    private volatile EditRunner runner;

    PasteTest(Supplier<Engine> engine) {
        this.engine = engine;
    }

    static TestDescriptor descriptor(String version, Supplier<Engine> engine) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("WorldEdit paste")
                .description("Copies a cube centred on the ground of the bench zone with WorldEdit or FastAsyncWorldEdit (//copy), "
                        + "pastes it next to it (//paste), then undoes the paste. Reports pasted blocks per second, "
                        + "the copy time and the longest server tick during the edit.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("size").range(8, 96).defaultValue(48)
                                .description("Edge of the copied cube, in blocks (48: 110,592 blocks)").build())
                .metrics(
                        MetricSpec.scalar("blocksPerSecond").unit("blocks/s").higherIsBetter(true).primary()
                                .description("Blocks pasted per second of paste").build(),
                        MetricSpec.scalar("worstTickMs").unit("ms").higherIsBetter(false)
                                .description("Longest interval between two server ticks during the edit").build(),
                        MetricSpec.scalar("copyMs").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("pasteMs").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("undoMs").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalarInt("blocks").build(),
                        MetricSpec.text("engine").build())
                .builder(ctx -> new PasteTest(engine))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "WorldEdit paste"; }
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

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        if (ctx.isRegionized()) {
            done.skipped("WorldEdit does not run on Folia.");
            return;
        }
        Engine e = engine.get();
        int size = ParamHelpers.paramInt(ctx.getOwnerPlugin(), ctx.getParameters(), "size", 48, 8, 96, ctx.getSender());

        Location zone = ctx.getTestZoneCenter();
        World world = zone.getWorld();
        // Centered on the ground, not on the zone (up in the air in the bench world):
        // half terrain, half air, like a real build. Centered on the zone, the cube
        // copied nothing but air, and the measured throughput told us nothing.
        int ground = world.getHighestBlockYAt(zone.getBlockX(), zone.getBlockZ());
        Box source = Box.around(zone.getBlockX(), ground, zone.getBlockZ(), size,
                world.getMinHeight(), world.getMaxHeight() - 1);
        Box target = source.besideX();
        com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(world);
        CuboidRegion region = new CuboidRegion(weWorld, BlockVector3.at(source.x0, source.y0, source.z0),
                BlockVector3.at(source.x1(), source.y1(), source.z1()));

        double[] copyMs = {0};
        EditRunner.Edit edit = new EditRunner.Edit() {
            private EditSession paste;

            @Override
            public long apply() throws Exception {
                long c0 = System.nanoTime();
                BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
                try (EditSession copySession = EditRunner.newSession(weWorld)) {
                    ForwardExtentCopy copy = new ForwardExtentCopy(copySession, region, clipboard, region.getMinimumPoint());
                    copy.setCopyingEntities(false);
                    Operations.complete(copy);
                }
                copyMs[0] = (System.nanoTime() - c0) / 1e6;

                paste = EditRunner.newSession(weWorld);
                try {
                    Operations.complete(new ClipboardHolder(clipboard).createPaste(paste)
                            .to(BlockVector3.at(target.x0, target.y0, target.z0))
                            .ignoreAirBlocks(false)
                            .build());
                } finally {
                    paste.close();
                }
                return source.volume();
            }

            @Override
            public void undo() throws Exception {
                if (paste == null) return;
                try (EditSession undo = EditRunner.newSession(weWorld)) {
                    paste.undo(undo);
                }
            }
        };
        EditRunner r = new EditRunner(ctx, done, e, edit, t -> metrics(t, copyMs[0], e));
        runner = r;
        r.start();
    }

    private static Map<String, Object> metrics(EditRunner.Timings t, double copyMs, Engine e) {
        // The edit time covers the copy and the paste; the throughput only counts the paste.
        double pasteMs = Math.max(0, t.editMs - copyMs);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("blocksPerSecond", RichMetric.of(pasteMs > 0 ? t.changed / (pasteMs / 1e3) : Double.NaN)
                .unit("blocks/s").higherIsBetter(true).label("Blocks pasted per second").precision(0).build());
        m.put("worstTickMs", RichMetric.of(t.worstTickMs).unit("ms").higherIsBetter(false)
                .label("Longest server tick during the edit").precision(1).build());
        m.put("copyMs", RichMetric.of(copyMs).unit("ms").higherIsBetter(false).label("Copy time").precision(1).build());
        m.put("pasteMs", RichMetric.of(pasteMs).unit("ms").higherIsBetter(false).label("Paste time").precision(1).build());
        m.put("undoMs", RichMetric.of(t.undoMs).unit("ms").higherIsBetter(false).label("Undo time").precision(1).build());
        m.put("blocks", RichMetric.ofInt(t.changed).label("Blocks pasted").build());
        m.put("engine", e.label());
        return m;
    }

    @Override
    public void cleanup() {
        EditRunner r = runner;
        if (r != null) r.undoQuietly();
    }
}
