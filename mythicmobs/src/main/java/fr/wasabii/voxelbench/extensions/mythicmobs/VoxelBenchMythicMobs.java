package fr.wasabii.voxelbench.extensions.mythicmobs;

import fr.wasabii.voxelBench.api.VoxelBenchAPI;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.MobExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers {@code mythicmobs.load} with VoxelBench. */
public final class VoxelBenchMythicMobs extends JavaPlugin {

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
        // MythicMobs loaded its creatures when it started (depend: before us): we suggest a few of them.
        MobExecutor executor = mobs();
        String[] suggested = executor == null ? new String[]{LoadTest.DEFAULT_MOB}
                : executor.getMobNames().stream().sorted().limit(8).toArray(String[]::new);
        api.getTestRegistry().register(LoadTest.descriptor(getDescription().getVersion(), this::mobs, this::mythicVersion, suggested), this);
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
