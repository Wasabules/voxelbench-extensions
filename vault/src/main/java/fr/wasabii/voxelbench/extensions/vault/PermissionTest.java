package fr.wasabii.voxelbench.extensions.vault;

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
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code vault.permissions}: the cost of permission checks through Vault, the
 * hot path of almost every plugin, called on every command and often on every
 * tick. On online players, on the server thread; with {@code offline=true},
 * lookups of offline players as well, on a separate thread, because the
 * provider then reads its storage.
 */
final class PermissionTest implements BenchmarkTest {

    static final String ID = "vault.permissions";

    /** Common nodes, including one that no server grants: the worst case of a full resolution. */
    static final String[] NODES = {
            "voxelbench.extensions.probe",
            "minecraft.command.gamemode",
            "essentials.home",
            "worldedit.wand",
    };

    static final int CHECKS_PER_TICK = 512;

    /** One group lookup every GROUP_EVERY checks. */
    static final int GROUP_EVERY = 10;

    private final Supplier<Permission> permission;

    PermissionTest(Supplier<Permission> permission) {
        this.permission = permission;
    }

    static TestDescriptor descriptor(String version, Supplier<Permission> permission) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("Vault permissions")
                .description("Times permission checks and primary-group lookups through Vault for online players, "
                        + "on the server thread. With offline=true it also times lookups for offline players, "
                        + "which make the permission plugin read its storage, on a separate thread.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("checks").range(100, 200_000).defaultValue(5_000)
                                .description("Permission checks on online players").build(),
                        ParamSpec.booleanParam("offline").defaultValue(false)
                                .description("Also time lookups for offline players (reads the permission storage)").build(),
                        ParamSpec.intParam("offlineLookups").range(1, 500).defaultValue(50)
                                .description("Offline players looked up when offline=true").build())
                .metrics(
                        MetricSpec.scalar("checksPerSecond").unit("checks/s").higherIsBetter(true).primary()
                                .description("Permission checks per second of server-thread time").build(),
                        MetricSpec.scalar("checkLatencyP50").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("checkLatencyP99").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("groupLatencyP50").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("offlineLatencyP50").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalar("offlineLatencyP99").unit("ms").higherIsBetter(false).build(),
                        MetricSpec.scalarInt("players").build(),
                        MetricSpec.text("provider").build(),
                        MetricSpec.text("note").build())
                .builder(ctx -> new PermissionTest(permission))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "Vault permissions"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return 180; }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        Permission perms = permission.get();
        if (perms == null) {
            done.skipped("No permission plugin is registered with Vault (LuckPerms, ...).");
            return;
        }
        Map<String, Object> params = ctx.getParameters();
        int checks = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "checks", 5_000, 100, 200_000, ctx.getSender());
        boolean offline = ParamHelpers.paramBoolean(params, "offline", false);
        int offlineLookups = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "offlineLookups", 50, 1, 500, ctx.getSender());

        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (online.isEmpty() && !offline) {
            done.skipped("Needs at least one online player (the bench player counts), or offline=true.");
            return;
        }
        List<OfflinePlayer> offlinePlayers = offline ? pickOffline(offlineLookups) : List.of();
        new Run(ctx, done, perms, online, online.isEmpty() ? 0 : checks, offlinePlayers).start();
    }

    private static List<OfflinePlayer> pickOffline(int wanted) {
        List<OfflinePlayer> out = new ArrayList<>();
        for (OfflinePlayer p : Bukkit.getOfflinePlayers()) {
            if (out.size() >= wanted) break;
            if (!p.isOnline()) out.add(p);
        }
        return out;
    }

    private static final class Run {
        private final BenchmarkContext ctx;
        private final TestCompletion done;
        private final Permission perms;
        private final List<Player> online;
        private final List<OfflinePlayer> offline;
        private final long[] checks;
        private final long[] groups;
        private final long[] offlineLookups;
        private final long startNs = System.nanoTime();
        private int checkCount;
        private int groupCount;
        private int offlineCount;
        private String note;

        Run(BenchmarkContext ctx, TestCompletion done, Permission perms, List<Player> online, int checks,
            List<OfflinePlayer> offline) {
            this.ctx = ctx;
            this.done = done;
            this.perms = perms;
            this.online = online;
            this.offline = offline;
            this.checks = new long[checks];
            this.groups = new long[checks / GROUP_EVERY + 1];
            this.offlineLookups = new long[offline.size()];
        }

        void start() {
            TickLoop.run(ctx, ctx.getTestZoneCenter(), this::step, this::afterOnline,
                    () -> done.failure("stopped"),
                    e -> done.failure("The permission provider threw " + e.getClass().getSimpleName() + ": " + e.getMessage()));
        }

        private boolean step() {
            for (int budget = CHECKS_PER_TICK; budget > 0 && checkCount < checks.length; budget--) {
                Player p = online.get(checkCount % online.size());
                // A player who left during the run: skip them, without timing anything.
                if (!p.isOnline()) {
                    checks[checkCount++] = -1;
                    continue;
                }
                String node = NODES[checkCount % NODES.length];
                long t0 = System.nanoTime();
                perms.playerHas(p, node);
                checks[checkCount++] = System.nanoTime() - t0;
                if (checkCount % GROUP_EVERY == 0) {
                    long g0 = System.nanoTime();
                    perms.getPrimaryGroup(p);
                    groups[groupCount++] = System.nanoTime() - g0;
                }
            }
            return checkCount < checks.length;
        }

        /** The offline lookups, on a thread of our own: the provider reads its storage. */
        private void afterOnline() {
            if (offline.isEmpty()) {
                finish();
                return;
            }
            Thread worker = new Thread(() -> {
                try {
                    for (OfflinePlayer p : offline) {
                        if (ctx.isStopRequested()) {
                            done.failure("stopped");
                            return;
                        }
                        String node = NODES[offlineCount % NODES.length];
                        long t0 = System.nanoTime();
                        perms.playerHas((String) null, p, node);
                        offlineLookups[offlineCount++] = System.nanoTime() - t0;
                    }
                } catch (RuntimeException e) {
                    note = "Offline lookups stopped: " + e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                finish();
            }, "VoxelBench-Vault offline lookups");
            worker.setDaemon(true);
            worker.start();
        }

        private void finish() {
            double seconds = (System.nanoTime() - startNs) / 1e9;
            Map<String, Object> metrics = new LinkedHashMap<>();
            int timed = 0;
            for (int i = 0; i < checkCount; i++) if (checks[i] >= 0) checks[timed++] = checks[i];
            if (timed > 0) {
                LatencyStats c = new LatencyStats(checks, timed);
                metrics.put("checksPerSecond", RichMetric.of(c.callsPerSecond()).unit("checks/s")
                        .higherIsBetter(true).label("Permission checks per second").precision(0).build());
                metrics.put("checkLatencyP50", RichMetric.of(c.percentileMicros(50)).unit("µs")
                        .higherIsBetter(false).label("Check latency p50").precision(2).build());
                metrics.put("checkLatencyP99", RichMetric.of(c.percentileMicros(99)).unit("µs")
                        .higherIsBetter(false).label("Check latency p99").precision(2).build());
            }
            if (groupCount > 0) {
                LatencyStats g = new LatencyStats(groups, groupCount);
                metrics.put("groupLatencyP50", RichMetric.of(g.percentileMicros(50)).unit("µs")
                        .higherIsBetter(false).label("Primary group lookup p50").precision(2).build());
            }
            if (offlineCount > 0) {
                LatencyStats o = new LatencyStats(offlineLookups, offlineCount);
                metrics.put("offlineLatencyP50", RichMetric.of(o.percentileMillis(50)).unit("ms")
                        .higherIsBetter(false).label("Offline lookup p50").precision(2).build());
                metrics.put("offlineLatencyP99", RichMetric.of(o.percentileMillis(99)).unit("ms")
                        .higherIsBetter(false).label("Offline lookup p99").precision(2).build());
            }
            metrics.put("players", RichMetric.ofInt(online.size()).label("Online players checked").build());
            metrics.put("provider", perms.getName());
            if (note != null) metrics.put("note", note);
            if (timed == 0 && offlineCount == 0) {
                done.skipped("No permission check could be timed (no online player stayed, no offline player found).");
                return;
            }
            done.success(seconds, metrics);
        }
    }
}
