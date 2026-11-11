package fr.wasabii.voxelbench.extensions.vault;

import fr.wasabii.voxelBench.api.TestRegistry;
import fr.wasabii.voxelBench.api.VoxelBenchAPI;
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
        if (!api.getApiVersionStructured().isAtLeast(1, 3)) {
            getLogger().warning("VoxelBench " + api.getPluginVersion()
                    + " is too old for this extension (needs API 1.3, VoxelBench 2.9.0 or later).");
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
