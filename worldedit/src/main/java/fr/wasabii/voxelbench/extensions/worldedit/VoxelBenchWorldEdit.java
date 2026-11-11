package fr.wasabii.voxelbench.extensions.worldedit;

import fr.wasabii.voxelBench.api.TestRegistry;
import fr.wasabii.voxelBench.api.VoxelBenchAPI;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers the WorldEdit tests with VoxelBench, for WorldEdit and FastAsyncWorldEdit alike. */
public final class VoxelBenchWorldEdit extends JavaPlugin {

    @Override
    public void onEnable() {
        VoxelBenchAPI api = VoxelBenchAPI.getInstance();
        // API 1.4 (VoxelBench 2.10.0) runs a test that declares writesToWorld() in a
        // benchmark world. Older versions ignore the declaration and would run these
        // tests in the player's world: refuse them rather than build there.
        if (!api.getApiVersionStructured().isAtLeast(1, 4)) {
            getLogger().warning("VoxelBench " + api.getPluginVersion()
                    + " is too old for this extension (needs API 1.4, VoxelBench 2.10.0 or later):"
                    + " its tests write to the world, and older versions would run them in the player's world.");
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
