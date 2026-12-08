package com.voxelbench.extensions.coreprotect;

import com.voxelbench.api.TestRegistry;
import com.voxelbench.api.VoxelBenchAPI;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers the CoreProtect tests with VoxelBench. */
public final class VoxelBenchCoreProtect extends JavaPlugin {

    /** API v10 (CoreProtect 22): the one this plugin is compiled against. */
    static final int MIN_API_VERSION = 10;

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
        registry.register(LookupTest.descriptor(getDescription().getVersion(), this::coreProtect, this::storage), this);
        registry.register(LoggingTest.descriptor(getDescription().getVersion(), this::coreProtect, this::storage), this);
    }

    /** CoreProtect's API, looked up on every run; null if CoreProtect is missing, disabled or too old. */
    CoreProtectAPI coreProtect() {
        Plugin p = getServer().getPluginManager().getPlugin("CoreProtect");
        if (!(p instanceof CoreProtect) || !p.isEnabled()) return null;
        CoreProtectAPI cp = ((CoreProtect) p).getAPI();
        if (cp == null || !cp.isEnabled() || cp.APIVersion() < MIN_API_VERSION) return null;
        return cp;
    }

    /** The storage configured in CoreProtect: the first thing to check when a lookup is slow. */
    String storage() {
        Plugin p = getServer().getPluginManager().getPlugin("CoreProtect");
        if (p == null) return "unknown";
        return p.getConfig().getBoolean("use-mysql", false) ? "MySQL" : "SQLite";
    }
}
