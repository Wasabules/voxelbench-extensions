package com.voxelbench.extensions.worldedit;

import com.voxelbench.api.TestRegistry;
import com.voxelbench.api.VoxelBenchAPI;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers the WorldEdit tests with VoxelBench, for WorldEdit and FastAsyncWorldEdit alike. */
public final class VoxelBenchWorldEdit extends JavaPlugin {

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
        Engine engine = Engine.detect(getServer().getPluginManager());
        getLogger().info("Edit engine: " + engine.label() + (engine.async ? " (edits off the server thread)" : ""));
        TestRegistry registry = api.getTestRegistry();
        registry.register(FillTest.descriptor(getDescription().getVersion(), () -> engine), this);
        registry.register(PasteTest.descriptor(getDescription().getVersion(), () -> engine), this);
    }
}
