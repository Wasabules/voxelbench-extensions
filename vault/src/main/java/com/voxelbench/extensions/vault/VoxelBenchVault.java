package com.voxelbench.extensions.vault;

import com.voxelbench.api.TestRegistry;
import com.voxelbench.api.VoxelBenchAPI;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Registers the Vault tests with VoxelBench. The providers (economy,
 * permissions) are looked up on EVERY run, not at startup: an economy plugin
 * may register after us, or be reloaded.
 */
public final class VoxelBenchVault extends JavaPlugin {

    @Override
    public void onEnable() {
        VoxelBenchAPI api = VoxelBenchAPI.getInstance();
        // Built against extension API 2.x (VoxelBench 3.0.0 and later). On VoxelBench 2.x
        // (API 1.x) the line above already fails: com.voxelbench.api does not exist there.
        // This check stops a later major version, which may have broken the API.
        if (!api.getApiVersionStructured().isAtLeast(2, 0)) {
            getLogger().warning("VoxelBench " + api.getPluginVersion() + " has extension API " + api.getApiVersion()
                    + ": this extension needs API 2.x (VoxelBench 3.0.0 or later). Look for a newer version of the extension.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        TestRegistry registry = api.getTestRegistry();
        registry.register(EconomyTest.descriptor(getDescription().getVersion(), this::economy), this);
        registry.register(PermissionTest.descriptor(getDescription().getVersion(), this::permission), this);
    }

    private Economy economy() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        return rsp == null ? null : rsp.getProvider();
    }

    private Permission permission() {
        RegisteredServiceProvider<Permission> rsp = getServer().getServicesManager().getRegistration(Permission.class);
        return rsp == null ? null : rsp.getProvider();
    }
}
