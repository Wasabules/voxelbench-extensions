package fr.wasabii.voxelbench.extensions.chunky;

import fr.wasabii.voxelBench.api.VoxelBenchAPI;
import org.bukkit.plugin.java.JavaPlugin;
import org.popcraft.chunky.api.ChunkyAPI;

/** Registers {@code chunky.pregen} with VoxelBench. */
public final class VoxelBenchChunky extends JavaPlugin {

    private ChunkyBridge bridge;

    @Override
    public void onEnable() {
        VoxelBenchAPI api = VoxelBenchAPI.getInstance();
        if (!api.getApiVersionStructured().isAtLeast(1, 3)) {
            getLogger().warning("VoxelBench " + api.getPluginVersion()
                    + " is too old for this extension (needs API 1.3, VoxelBench 2.9.0 or later).");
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
