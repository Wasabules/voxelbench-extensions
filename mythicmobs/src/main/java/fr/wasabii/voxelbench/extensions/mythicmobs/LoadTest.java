package fr.wasabii.voxelbench.extensions.mythicmobs;

import fr.wasabii.voxelBench.api.BenchmarkContext;
import fr.wasabii.voxelBench.api.BenchmarkTest;
import fr.wasabii.voxelBench.api.BuildContext;
import fr.wasabii.voxelBench.api.MetricSpec;
import fr.wasabii.voxelBench.api.ParamHelpers;
import fr.wasabii.voxelBench.api.ParamSpec;
import fr.wasabii.voxelBench.api.RichMetric;
import fr.wasabii.voxelBench.api.TestCategory;
import fr.wasabii.voxelBench.api.TestCompletion;
import fr.wasabii.voxelBench.api.TestDescriptor;
import fr.wasabii.voxelBench.api.TestResult;
import io.lumine.mythic.api.adapters.AbstractEntity;
import io.lumine.mythic.core.mobs.ActiveMob;
import io.lumine.mythic.core.mobs.MobExecutor;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * {@code mythicmobs.load}: the load of N MythicMobs creatures of a given type
 * (their AI, their skills, their triggers) kept for D seconds in a barrier pen
 * around the bench zone ({@link Arena}), then removed, pen included. VoxelBench
 * measures the test's MSPT; this test reports the TPS and the worst tick of the
 * hold window alone, and the cost of one spawn. The bench player is in
 * spectator mode: the creatures do not target the player.
 */
final class LoadTest implements BenchmarkTest {

    static final String ID = "mythicmobs.load";

    /** Shipped with the MythicMobs examples. */
    static final String DEFAULT_MOB = "SkeletalKnight";

    static final int DEFAULT_DURATION = 30;

    private final Supplier<MobExecutor> mobs;
    private final Supplier<String> mythicVersion;
    private final int timeoutSeconds;
    private final Map<Location, List<ActiveMob>> spawned = new ConcurrentHashMap<>();
    private final Map<Location, Arena> arenas = new ConcurrentHashMap<>();

    LoadTest(Supplier<MobExecutor> mobs, Supplier<String> mythicVersion, int timeoutSeconds) {
        this.mobs = mobs;
        this.mythicVersion = mythicVersion;
        this.timeoutSeconds = timeoutSeconds;
    }

    static TestDescriptor descriptor(String version, Supplier<MobExecutor> mobs, Supplier<String> mythicVersion, String[] suggestedMobs) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("MythicMobs load")
                .description("Spawns a number of MythicMobs creatures of one type in a temporary barrier pen around "
                        + "the bench zone, next to the player, keeps them for a while and removes them, pen included. "
                        + "Reports the tick rate and the longest tick while they are there, and the cost of one spawn.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.stringParam("mob").defaultValue(DEFAULT_MOB).suggestedValues(suggestedMobs)
                                .description("MythicMobs mob type").build(),
                        ParamSpec.intParam("count").range(1, 1_000).defaultValue(100)
                                .description("Creatures spawned").build(),
                        ParamSpec.intParam("duration").range(5, 300).defaultValue(DEFAULT_DURATION)
                                .description("Seconds the creatures are kept").build(),
                        ParamSpec.intParam("radius").range(4, 48).defaultValue(12)
                                .description("Radius of the spawn disc around each zone, in blocks").build())
                .metrics(
                        MetricSpec.scalar("ticksPerSecond").unit("TPS").higherIsBetter(true).primary()
                                .description("Server ticks per second while the creatures are there").build(),
                        MetricSpec.scalar("worstTickMs").unit("ms").higherIsBetter(false)
                                .description("Longest interval between two ticks while the creatures are there").build(),
                        MetricSpec.scalar("spawnMsPerMob").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalarInt("spawned").build(),
                        MetricSpec.scalarInt("aliveAtEnd").build(),
                        MetricSpec.scalarInt("notRemoved").build(),
                        MetricSpec.text("mob").build(),
                        MetricSpec.text("mythicMobs").build())
                .builder(ctx -> new LoadTest(mobs, mythicVersion, timeoutFor(durationOf(ctx))))
                .build();
    }

    private static int durationOf(BuildContext ctx) {
        Object v = ctx.getParameters().get("duration");
        int d = DEFAULT_DURATION;
        if (v instanceof Number) d = ((Number) v).intValue();
        else if (v instanceof String) {
            try {
                d = Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException ignored) {
                d = DEFAULT_DURATION;
            }
        }
        return Math.max(5, Math.min(300, d));
    }

    /** The hold time, plus two minutes to spawn and remove. */
    static int timeoutFor(int duration) {
        return duration + 120;
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "MythicMobs load"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return timeoutSeconds; }

    /**
     * The test spawns creatures and builds a pen (API 1.4, VoxelBench 2.10.0):
     * {@code /bench test} runs it in a dedicated bench world. No
     * {@code @Override} as long as the extension compiles against API 1.3
     * (2.9.0), which lacks this method: a 2.10.0 calls it, a 2.9.0 ignores it.
     */
    public boolean writesToWorld() { return true; }

    /**
     * Creatures only live (AI, skills) near a player: with
     * {@link #writesToWorld()}, the player is brought above the zone, then
     * taken back. On VoxelBench 2.9.0, nobody is brought over and the
     * creatures, spawned far from any player, are removed immediately: the test
     * reports it (aliveAtEnd at 0).
     */
    @Override public boolean requiresPlayerPresence() { return true; }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        MobExecutor executor = mobs.get();
        if (executor == null) {
            done.skipped("MythicMobs is not enabled.");
            return;
        }
        Map<String, Object> params = ctx.getParameters();
        String mob = ParamHelpers.paramString(params, "mob", DEFAULT_MOB);
        int count = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "count", 100, 1, 1_000, ctx.getSender());
        int duration = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "duration", DEFAULT_DURATION, 5, 300, ctx.getSender());
        int radius = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "radius", 12, 4, 48, ctx.getSender());
        if (executor.getMythicMob(mob).isEmpty()) {
            String some = executor.getMobNames().stream().sorted().limit(10).collect(Collectors.joining(", "));
            done.failure("Unknown MythicMobs mob '" + mob + "'." + (some.isEmpty() ? "" : " Some available: " + some + "."));
            return;
        }

        List<Location> zones = ctx.getZones();
        Location main = zones.get(0);
        AtomicLong spawnNs = new AtomicLong();
        AtomicInteger spawnCount = new AtomicInteger();
        ctx.forEachZone(zone -> {
            int n = SpawnLayout.share(count, zones.size(), Math.max(0, zones.indexOf(zone)));
            List<ActiveMob> list = new ArrayList<>(n);
            Arena arena = new Arena();
            arena.build(zone, radius);
            arenas.put(zone, arena);
            for (double[] o : SpawnLayout.offsets(n, radius)) {
                Location at = zone.clone().add(o[0], 0, o[1]);
                long t0 = System.nanoTime();
                ActiveMob am = executor.spawnMob(mob, at);
                spawnNs.addAndGet(System.nanoTime() - t0);
                spawnCount.incrementAndGet();
                if (am != null) list.add(am);
            }
            spawned.put(zone, list);
        }, () -> hold(ctx, done, main, mob, duration, spawnNs.get(), spawnCount.get()));
    }

    private void hold(BenchmarkContext ctx, TestCompletion done, Location main, String mob, int duration,
                      long spawnNs, int attempts) {
        int alive = spawned.values().stream().mapToInt(List::size).sum();
        if (alive == 0) {
            done.failure("MythicMobs did not spawn any '" + mob + "' (check its conditions and the spawn area).");
            return;
        }
        TickRateProbe probe = new TickRateProbe(ctx, main);
        probe.start();
        int[] elapsed = {0};
        Runnable[] second = new Runnable[1];
        second[0] = () -> {
            if (ctx.isStopRequested()) {
                probe.stop();
                removeAll(ctx, () -> done.failure("stopped"), new int[1], new int[1]);
                return;
            }
            if (++elapsed[0] < duration) {
                ctx.runInZoneLater(main, second[0], 20);
                return;
            }
            probe.stop();
            int[] stillAlive = {0};
            int[] notRemoved = {0};
            removeAll(ctx, () -> finish(done, probe, mob, duration, spawnNs, attempts, alive, stillAlive[0], notRemoved[0]),
                    stillAlive, notRemoved);
        };
        ctx.runInZoneLater(main, second[0], 20);
    }

    /** Counts the living creatures and removes everything, zone by zone, on each zone's thread. */
    private void removeAll(BenchmarkContext ctx, Runnable then, int[] stillAlive, int[] notRemoved) {
        AtomicInteger alive = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        ctx.forEachZone(zone -> {
            List<ActiveMob> list = spawned.remove(zone);
            if (list != null) {
                for (ActiveMob am : list) {
                    if (isAlive(am)) alive.incrementAndGet();
                    if (!removeQuietly(am)) failed.incrementAndGet();
                }
            }
            Arena arena = arenas.remove(zone);
            if (arena != null) arena.restore();
        }, () -> {
            stillAlive[0] = alive.get();
            notRemoved[0] = failed.get();
            then.run();
        });
    }

    private static boolean isAlive(ActiveMob am) {
        try {
            AbstractEntity e = am.getEntity();
            return !am.isDead() && e != null && e.isValid();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * On Folia, a creature that wandered into another region cannot be removed
     * from here: we count it, without failing the test for it.
     */
    private static boolean removeQuietly(ActiveMob am) {
        try {
            am.remove();
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void finish(TestCompletion done, TickRateProbe probe, String mob, int duration, long spawnNs, int attempts,
                        int spawnedCount, int aliveAtEnd, int notRemoved) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticksPerSecond", RichMetric.of(Math.min(20.0, probe.ticksPerSecond())).unit("TPS").higherIsBetter(true)
                .label("Tick rate with the creatures").precision(2).build());
        m.put("worstTickMs", RichMetric.of(probe.worstMillis()).unit("ms").higherIsBetter(false)
                .label("Longest tick with the creatures").precision(1).build());
        m.put("spawnMsPerMob", RichMetric.of(attempts == 0 ? 0 : spawnNs / 1e6 / attempts).unit("ms").higherIsBetter(false)
                .label("Time per spawn").precision(3).build());
        m.put("spawned", RichMetric.ofInt(spawnedCount).label("Creatures spawned").build());
        m.put("aliveAtEnd", RichMetric.ofInt(aliveAtEnd).label("Still alive at the end").build());
        m.put("notRemoved", RichMetric.ofInt(notRemoved).label("Not removed").build());
        m.put("mob", mob);
        m.put("mythicMobs", mythicVersion.get());
        done.success(duration, m);
    }

    /** Timeout or abandoned run: remove whatever is left. */
    @Override
    public void cleanup() {
        for (List<ActiveMob> list : spawned.values()) {
            for (ActiveMob am : list) removeQuietly(am);
        }
        spawned.clear();
        for (Arena arena : arenas.values()) {
            try {
                arena.restore();
            } catch (RuntimeException ignored) {
                // On Folia, outside the pen's region: the pen goes away with the dedicated bench world.
            }
        }
        arenas.clear();
    }
}
