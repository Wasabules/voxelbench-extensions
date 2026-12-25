package com.voxelbench.extensions.vault;

import net.milkbowl.vault2.economy.Economy;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;

import java.util.UUID;

/** What VaultUnlocked adds to Vault. On a server that only has Vault, calling it throws a {@link LinkageError}. */
final class UnlockedAccounts {

    private UnlockedAccounts() {
    }

    /** @return whether an economy deleted this account */
    static boolean delete(ServicesManager services, String plugin, UUID player) {
        RegisteredServiceProvider<Economy> rsp = services.getRegistration(Economy.class);
        return rsp != null && rsp.getProvider().hasAccount(player) && rsp.getProvider().deleteAccount(plugin, player);
    }
}
