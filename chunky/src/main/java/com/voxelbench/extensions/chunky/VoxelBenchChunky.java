package com.voxelbench.extensions.chunky;

import com.voxelbench.api.VoxelBenchAPI;
import org.bukkit.plugin.java.JavaPlugin;
import org.popcraft.chunky.api.ChunkyAPI;

/** Registers {@code chunky.pregen} with VoxelBench. */
public final class VoxelBenchChunky extends JavaPlugin {

    private ChunkyBridge bridge;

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
        // Chunky registers its API as a Bukkit service when it starts (depend: it starts before us).
        ChunkyAPI chunky = getServer().getServicesManager().load(ChunkyAPI.class);
        if (chunky == null) {
            getLogger().warning("Chunky's API is not available: update Chunky.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        bridge = new ChunkyBridge(chunky);
        api.getTestRegistry().register(PregenTest.descriptor(getDescription().getVersion(), () -> bridge), this);
    }

    @Override
    public void onDisable() {
        // A task started by a run in progress must not outlive the plugin.
        ChunkyBridge b = bridge;
        if (b != null) {
            PregenRun r = b.active();
            if (r != null && r.abort()) b.chunky().cancelTask(r.world());
        }
        bridge = null;
    }
}
