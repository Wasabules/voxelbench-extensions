package fr.wasabii.voxelbench.extensions.coreprotect;

import fr.wasabii.voxelBench.api.TestRegistry;
import fr.wasabii.voxelBench.api.VoxelBenchAPI;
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
        if (!api.getApiVersionStructured().isAtLeast(1, 3)) {
            getLogger().warning("VoxelBench " + api.getPluginVersion()
                    + " is too old for this extension (needs API 1.3, VoxelBench 2.9.0 or later).");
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
