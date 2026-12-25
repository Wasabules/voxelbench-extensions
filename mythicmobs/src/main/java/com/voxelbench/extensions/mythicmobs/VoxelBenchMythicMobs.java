package com.voxelbench.extensions.mythicmobs;

import com.voxelbench.api.VoxelBenchAPI;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.MobExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers {@code mythicmobs.load} with VoxelBench, and the creatures its simulated players can meet. */
public final class VoxelBenchMythicMobs extends JavaPlugin {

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
        // MythicMobs loaded its creatures when it started (depend: before us): we suggest a few of them.
        MobExecutor executor = mobs();
        String[] suggested = executor == null ? new String[]{LoadTest.DEFAULT_MOB}
                : executor.getMobNames().stream().sorted().limit(8).toArray(String[]::new);
        api.getTestRegistry().register(LoadTest.descriptor(getDescription().getVersion(), this::mobs, this::mythicVersion, suggested), this);
        // Simulated players meet what extensions bring since VoxelBench 3.3.0. The class is not loaded before.
        if (api.getApiVersionStructured().isAtLeast(2, 1)) MythicCreatures.register(api, this::mobs, this);
    }

    private MobExecutor mobs() {
        Plugin p = getServer().getPluginManager().getPlugin("MythicMobs");
        return p != null && p.isEnabled() ? MythicBukkit.inst().getMobManager() : null;
    }

    private String mythicVersion() {
        Plugin p = getServer().getPluginManager().getPlugin("MythicMobs");
        return p == null ? "?" : "MythicMobs " + p.getDescription().getVersion();
    }
}
