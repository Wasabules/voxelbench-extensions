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
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code vault.economy}: the cost, on the server thread, of the economy calls
 * a plugin makes through Vault: {@code getBalance} and {@code has} on real
 * accounts, and, only with {@code write=true}, a deposit then a withdrawal on
 * a dedicated test account (net balance of zero).
 */
final class EconomyTest implements BenchmarkTest {

    static final String ID = "vault.economy";

    /** The test account: a UUID derived from a fixed name, the same on every run, so only one account is ever created. */
    static final UUID TEST_ACCOUNT = UUID.nameUUIDFromBytes("VoxelBench:#voxelbench".getBytes(StandardCharsets.UTF_8));

    /** Calls per tick: enough to measure quickly, too few to freeze the tick. */
    static final int CALLS_PER_TICK = 256;

    static final double AMOUNT = 1.0;

    private final Supplier<Economy> economy;
    private volatile Run run;

    EconomyTest(Supplier<Economy> economy) {
        this.economy = economy;
    }

    static TestDescriptor descriptor(String version, Supplier<Economy> economy) {
        return TestDescriptor.builder()
                .id(ID)
                .displayName("Vault economy")
                .description("Times the economy calls plugins make through Vault (getBalance, has) on real accounts, "
                        + "on the server thread. With write=true it also deposits then withdraws on a dedicated "
                        + "#voxelbench test account, leaving its balance unchanged.")
                .category(TestCategory.EXTENSION)
                .author("VoxelBench")
                .version(version)
                .params(
                        ParamSpec.intParam("accounts").range(1, 500).defaultValue(50)
                                .description("Player accounts to read: online players first, then offline ones").build(),
                        ParamSpec.intParam("rounds").range(1, 200).defaultValue(20)
                                .description("Read passes over those accounts").build(),
                        ParamSpec.booleanParam("write").defaultValue(false)
                                .description("Also time deposits and withdrawals on the #voxelbench test account (net zero)").build(),
                        ParamSpec.intParam("writes").range(1, 1000).defaultValue(100)
                                .description("Deposit/withdraw pairs when write=true").build())
                .metrics(
                        MetricSpec.scalar("readCallsPerSecond").unit("calls/s").higherIsBetter(true).primary()
                                .description("Read calls per second of server-thread time").build(),
                        MetricSpec.scalar("readLatencyP50").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("readLatencyP99").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("writeLatencyP50").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalar("writeLatencyP99").unit("µs").higherIsBetter(false).build(),
                        MetricSpec.scalarInt("accounts").build(),
                        MetricSpec.text("provider").build(),
                        MetricSpec.flag("balanceRestored").build(),
                        MetricSpec.text("writeNote").build())
                .builder(ctx -> new EconomyTest(economy))
                .build();
    }

    @Override public String getId() { return ID; }
    @Override public String getDisplayName() { return "Vault economy"; }
    @Override public TestCategory getCategory() { return TestCategory.EXTENSION; }
    @Override public int getTimeoutSeconds() { return 180; }

    @Override
    public void run(BenchmarkContext ctx, Consumer<TestResult> callback) {
        TestCompletion done = TestCompletion.of(ctx, callback);
        Economy eco = economy.get();
        if (eco == null) {
            done.skipped("No economy plugin is registered with Vault (EssentialsX, CMI, ...).");
            return;
        }
        Map<String, Object> params = ctx.getParameters();
        int accounts = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "accounts", 50, 1, 500, ctx.getSender());
        int rounds = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "rounds", 20, 1, 200, ctx.getSender());
        boolean write = ParamHelpers.paramBoolean(params, "write", false);
        int writes = ParamHelpers.paramInt(ctx.getOwnerPlugin(), params, "writes", 100, 1, 1000, ctx.getSender());

        List<OfflinePlayer> targets = pickAccounts(eco, accounts);
        if (targets.isEmpty() && !write) {
            done.skipped("No player account to read. Run it with a player online, or with write=true to use a test account.");
            return;
        }
        run = new Run(ctx, done, eco, targets, rounds, write ? writes : 0);
        run.start();
    }

    /** Timeout or abandoned run: the engine calls cleanup() on the server thread. */
    @Override
    public void cleanup() {
        Run r = run;
        if (r != null) r.restoreBalance();
    }

    /**
     * The accounts to read: online players first (the hottest), then offline
     * players who have an account. We query no more than two offline
     * candidates per wanted account: {@code hasAccount} may load one file per
     * player.
     */
    private static List<OfflinePlayer> pickAccounts(Economy eco, int wanted) {
        List<OfflinePlayer> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (out.size() >= wanted) return out;
            if (seen.add(p.getUniqueId()) && eco.hasAccount(p)) out.add(p);
        }
        int budget = wanted * 2;
        for (OfflinePlayer p : Bukkit.getOfflinePlayers()) {
            if (out.size() >= wanted || budget-- <= 0) break;
            if (seen.add(p.getUniqueId()) && eco.hasAccount(p)) out.add(p);
        }
        return out;
    }

    /** One run: reads, then writes if requested, one slice per tick. */
    private static final class Run {
        private enum Phase { READ, WRITE_SETUP, WRITE, WRITE_END, DONE }

        private final BenchmarkContext ctx;
        private final TestCompletion done;
        private final Economy eco;
        private final List<OfflinePlayer> targets;
        private final int totalReads;
        private final int writePairs;
        private final long[] reads;
        private final long[] writes;
        private final long startNs = System.nanoTime();

        private Phase phase = Phase.READ;
        private int readCount;
        private int writeCount;
        private OfflinePlayer testAccount;
        private double balanceBefore;
        /** A successful deposit waiting for its withdrawal. */
        private boolean depositPending;
        private Boolean balanceRestored;
        private String writeNote;

        Run(BenchmarkContext ctx, TestCompletion done, Economy eco, List<OfflinePlayer> targets, int rounds, int writePairs) {
            this.ctx = ctx;
            this.done = done;
            this.eco = eco;
            this.targets = targets;
            this.totalReads = targets.size() * rounds * 2;
            this.writePairs = writePairs;
            this.reads = new long[totalReads];
            this.writes = new long[writePairs * 2];
        }

        void start() {
            TickLoop.run(ctx, ctx.getTestZoneCenter(), this::step, this::finish,
                    () -> {
                        restoreBalance();
                        done.failure("stopped");
                    },
                    e -> {
                        restoreBalance();
                        done.failure("The economy provider threw " + e.getClass().getSimpleName() + ": " + e.getMessage());
                    });
        }

        /** Stopped in the middle of the writes: take back the pending deposit, for a net balance of zero. */
        void restoreBalance() {
            if (depositPending && testAccount != null) {
                depositPending = false;
                try {
                    eco.withdrawPlayer(testAccount, AMOUNT);
                } catch (RuntimeException ignored) {
                    // The provider just failed: nothing more to try here.
                }
            }
        }

        private boolean step() {
            for (int budget = CALLS_PER_TICK; budget > 0; budget--) {
                switch (phase) {
                    case READ:
                        if (readCount >= totalReads) {
                            phase = writePairs > 0 ? Phase.WRITE_SETUP : Phase.DONE;
                            break;
                        }
                        OfflinePlayer p = targets.get((readCount / 2) % targets.size());
                        long t0 = System.nanoTime();
                        if ((readCount & 1) == 0) eco.getBalance(p); else eco.has(p, AMOUNT);
                        reads[readCount++] = System.nanoTime() - t0;
                        break;
                    case WRITE_SETUP:
                        testAccount = Bukkit.getOfflinePlayer(TEST_ACCOUNT);
                        if (!eco.hasAccount(testAccount) && !eco.createPlayerAccount(testAccount)) {
                            writeNote = eco.getName() + " refused to create the #voxelbench test account; writes were not timed.";
                            phase = Phase.DONE;
                            break;
                        }
                        balanceBefore = eco.getBalance(testAccount);
                        phase = Phase.WRITE;
                        break;
                    case WRITE:
                        if (writeCount >= writes.length) {
                            phase = Phase.WRITE_END;
                            break;
                        }
                        boolean deposit = (writeCount & 1) == 0;
                        long w0 = System.nanoTime();
                        EconomyResponse r = deposit ? eco.depositPlayer(testAccount, AMOUNT) : eco.withdrawPlayer(testAccount, AMOUNT);
                        writes[writeCount++] = System.nanoTime() - w0;
                        if (r == null || !r.transactionSuccess()) {
                            writeNote = (deposit ? "Deposit" : "Withdrawal") + " refused by " + eco.getName()
                                    + (r == null || r.errorMessage == null ? "" : ": " + r.errorMessage);
                            phase = Phase.WRITE_END;
                        } else {
                            depositPending = deposit;
                        }
                        break;
                    case WRITE_END:
                        if (depositPending) {
                            // A deposit went through but its withdrawal was refused: one last
                            // attempt, not timed, for a net balance of zero.
                            eco.withdrawPlayer(testAccount, AMOUNT);
                            depositPending = false;
                        }
                        balanceRestored = Math.abs(eco.getBalance(testAccount) - balanceBefore) < 1e-6;
                        phase = Phase.DONE;
                        break;
                    case DONE:
                    default:
                        return false;
                }
            }
            return true;
        }

        private void finish() {
            double seconds = (System.nanoTime() - startNs) / 1e9;
            Map<String, Object> metrics = new LinkedHashMap<>();
            if (readCount > 0) {
                LatencyStats r = new LatencyStats(reads, readCount);
                metrics.put("readCallsPerSecond", RichMetric.of(r.callsPerSecond()).unit("calls/s")
                        .higherIsBetter(true).label("Read calls per second").precision(0).build());
                metrics.put("readLatencyP50", RichMetric.of(r.percentileMicros(50)).unit("µs")
                        .higherIsBetter(false).label("Read latency p50").precision(1).build());
                metrics.put("readLatencyP99", RichMetric.of(r.percentileMicros(99)).unit("µs")
                        .higherIsBetter(false).label("Read latency p99").precision(1).build());
            }
            if (writeCount > 0) {
                LatencyStats w = new LatencyStats(writes, writeCount);
                metrics.put("writeLatencyP50", RichMetric.of(w.percentileMicros(50)).unit("µs")
                        .higherIsBetter(false).label("Write latency p50").precision(1).build());
                metrics.put("writeLatencyP99", RichMetric.of(w.percentileMicros(99)).unit("µs")
                        .higherIsBetter(false).label("Write latency p99").precision(1).build());
            }
            metrics.put("accounts", RichMetric.ofInt(targets.size()).label("Accounts read").build());
            metrics.put("provider", eco.getName());
            if (balanceRestored != null) metrics.put("balanceRestored", balanceRestored);
            if (writeNote != null) metrics.put("writeNote", writeNote);
            done.success(seconds, metrics);
        }
    }
}
