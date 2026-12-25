package com.voxelbench.extensions.vault;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StartingMoneyTest {

    private static final UUID VBS = UUID.nameUUIDFromBytes(new byte[]{1});

    /** A small bank behind Vault's interface. */
    private final Map<UUID, Double> accounts = new HashMap<>();
    private int decimals = 2;
    private boolean refuses;
    private boolean canDelete;
    private Economy economy = (Economy) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Economy.class},
            (proxy, method, args) -> {
                UUID id = args != null && args[0] instanceof OfflinePlayer ? ((OfflinePlayer) args[0]).getUniqueId() : null;
                switch (method.getName()) {
                    case "getName":
                        return "Bank";
                    case "fractionalDigits":
                        return decimals;
                    case "hasAccount":
                        return accounts.containsKey(id);
                    case "createPlayerAccount":
                        return accounts.putIfAbsent(id, 0.0) == null;
                    case "getBalance":
                        return accounts.get(id);
                    case "depositPlayer":
                    case "withdrawPlayer":
                        double amount = (double) args[1];
                        assertTrue(amount > 0, "economies refuse " + amount);
                        if (refuses) return new EconomyResponse(0, 0, ResponseType.FAILURE, "closed");
                        accounts.merge(id, method.getName().startsWith("d") ? amount : -amount, Double::sum);
                        return new EconomyResponse(amount, accounts.get(id), ResponseType.SUCCESS, null);
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
    private final Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getUniqueId")) return VBS;
                throw new UnsupportedOperationException(method.getName());
            });
    private final List<String> logged = new ArrayList<>();
    private final StartingMoney money = new StartingMoney(() -> economy, id -> canDelete && accounts.remove(id) != null, logger());

    private Logger logger() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                logged.add(r.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return logger;
    }

    /** Whatever the economy gives to newcomers. */
    @Test
    void theBalanceIsExactlyTheOneAsked() {
        for (Double before : new Double[]{null, 0.0, 100.0, 1000.0, 2500.5}) {
            accounts.clear();
            if (before != null) accounts.put(VBS, before);
            money.prepare(player, "1000");
            assertEquals(1000.0, accounts.get(VBS));
        }
    }

    @Test
    void whatIsLeftIsTakenBack_andTheAccountStaysOnlyIfItMust() {
        money.prepare(player, "1000");
        accounts.put(VBS, 12.5);
        money.undo(player);
        assertEquals(Map.of(VBS, 0.0), accounts);
        assertEquals(1, logged.size());
        assertTrue(logged.get(0).startsWith("Bank has no way to delete an account"));
        money.undo(player);
        assertEquals(1, logged.size(), "said once");

        canDelete = true;
        money.undo(player);
        assertEquals(Map.of(), accounts);
        money.undo(player);
        assertEquals(Map.of(), accounts, "nothing to undo, nothing created");
    }

    /** An economy that lets players owe: the next campaign must not start from there. */
    @Test
    void aDebtIsForgottenToo() {
        accounts.put(VBS, -40.0);
        money.undo(player);
        assertEquals(0.0, accounts.get(VBS));
    }

    /** VoxelBench ends the campaign on the first, and tries the second again at the next start. */
    @Test
    void aRefusalIsNotSwallowed() {
        refuses = true;
        assertEquals("Bank refused to deposit 1000.0: closed",
                assertThrows(IllegalStateException.class, () -> money.prepare(player, "1000")).getMessage());
        accounts.put(VBS, 5.0);
        assertThrows(IllegalStateException.class, () -> money.undo(player));
        economy = null;
        assertThrows(IllegalStateException.class, () -> money.prepare(player, "1000"));
        assertThrows(IllegalStateException.class, () -> money.undo(player));
    }

    @Test
    void anAmountIsCheckedBeforeAnyPlayerComes() {
        for (String fine : new String[]{"0", "1000", "2.5", "1000000000000", "10.00"}) assertNull(money.check(fine), fine);
        for (String wrong : new String[]{"", "-1", "much", "1e9", "NaN", "1000000000001", "1,5", " 5"}) {
            assertEquals("an amount from 0 to 1000000000000, not \"" + wrong + "\"", money.check(wrong));
        }
        assertEquals("Bank counts with 2 decimals at most, not 1.005", money.check("1.005"));
        decimals = 0;
        assertEquals("Bank counts with 0 decimals at most, not 2.5", money.check("2.5"));
        assertNull(money.check("10.0"));
        decimals = -1;
        assertNull(money.check("1.005"), "it counts as finely as one wants");
        economy = null;
        assertEquals("no economy plugin is registered with Vault", money.check("5"));
    }
}
