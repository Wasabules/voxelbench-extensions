package com.voxelbench.extensions.vault;

import com.voxelbench.api.VoxelBenchAPI;
import com.voxelbench.api.swarm.SwarmExtension;
import com.voxelbench.api.swarm.SwarmPreparation;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * What a simulated player has on its account when it starts: {@code prepare: [{extension: vault:money,
 * value: 1000}]} in a scenario of VoxelBench 3.3.0 and later.
 *
 * <p>This class names types of extension API 2.1: only touch it once that version is known to be
 * there, or an older VoxelBench fails to load it.
 */
final class StartingMoney implements SwarmPreparation {

    static final String ID = "vault";
    static final String NAME = "money";
    /** Below what a double counts to the cent. */
    static final BigDecimal MOST = new BigDecimal("1000000000000");

    private final Supplier<Economy> economy;
    private final Predicate<UUID> deleteAccount;
    private final Logger logger;
    private boolean toldThatAccountsStay;

    /** @param deleteAccount whether the economy deleted this account */
    StartingMoney(Supplier<Economy> economy, Predicate<UUID> deleteAccount, Logger logger) {
        this.economy = economy;
        this.deleteAccount = deleteAccount;
        this.logger = logger;
    }

    static void register(VoxelBenchAPI api, Supplier<Economy> economy, Predicate<UUID> deleteAccount, Plugin owner) {
        StartingMoney money = new StartingMoney(economy, deleteAccount, owner.getLogger());
        api.getSwarmRegistry().register(ID, new SwarmExtension() {
            @Override
            public SwarmPreparation getPreparation(String name) {
                return name.equals(NAME) ? money : null;
            }
        }, owner);
    }

    @Override
    public String check(String value) {
        BigDecimal amount = amount(value);
        if (amount == null) return "an amount from 0 to " + MOST.toPlainString() + ", not \"" + value + "\"";
        Economy eco = economy.get();
        if (eco == null) return "no economy plugin is registered with Vault";
        int decimals = eco.fractionalDigits();
        return decimals >= 0 && amount.stripTrailingZeros().scale() > decimals
                ? eco.getName() + " counts with " + decimals + " decimals at most, not " + value : null;
    }

    private static BigDecimal amount(String value) {
        // Before it is read: 1e999999999 is a number too.
        if (!value.matches("[0-9]{1,13}(\\.[0-9]{1,10})?")) return null;
        BigDecimal amount = new BigDecimal(value);
        return amount.compareTo(MOST) > 0 ? null : amount;
    }

    @Override
    public void prepare(Player player, String value) {
        Economy eco = economy();
        // Many economies already made one when the player joined, with a balance of their own.
        if (!eco.hasAccount(player)) eco.createPlayerAccount(player);
        bringTo(eco, player, amount(value).doubleValue());
    }

    /** Also called for a player that had nothing, or whose money was taken back already. */
    @Override
    public void undo(OfflinePlayer player) {
        Economy eco = economy();
        if (!eco.hasAccount(player)) return;
        bringTo(eco, player, 0);
        if (deleteAccount.test(player.getUniqueId()) || toldThatAccountsStay) return;
        toldThatAccountsStay = true;
        logger.info(eco.getName() + " has no way to delete an account through Vault: those of the simulated players"
                + " are emptied, and stay in it.");
    }

    private Economy economy() {
        Economy eco = economy.get();
        // VoxelBench tries again at the next start.
        if (eco == null) throw new IllegalStateException("no economy plugin is registered with Vault");
        return eco;
    }

    private static void bringTo(Economy eco, OfflinePlayer player, double wanted) {
        double missing = wanted - eco.getBalance(player);
        if (missing == 0) return;
        EconomyResponse r = missing > 0 ? eco.depositPlayer(player, missing) : eco.withdrawPlayer(player, -missing);
        if (r == null || !r.transactionSuccess()) {
            throw new IllegalStateException(eco.getName() + " refused to " + (missing > 0 ? "deposit " : "withdraw ")
                    + Math.abs(missing) + (r == null || r.errorMessage == null ? "" : ": " + r.errorMessage));
        }
    }
}
