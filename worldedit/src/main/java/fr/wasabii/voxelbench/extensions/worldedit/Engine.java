package fr.wasabii.voxelbench.extensions.worldedit;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/**
 * The installed edit engine. Same API, two ways of working:
 * WorldEdit applies an edit on the server thread, all at once;
 * FastAsyncWorldEdit processes it on its own threads and applies it in batches.
 */
final class Engine {

    final String name;
    final String version;
    /** True for FAWE: the edit runs from a thread of our own, never from the server thread. */
    final boolean async;

    Engine(String name, String version, boolean async) {
        this.name = name;
        this.version = version;
        this.async = async;
    }

    static Engine detect(PluginManager pm) {
        Plugin fawe = pm.getPlugin("FastAsyncWorldEdit");
        if (fawe != null && fawe.isEnabled()) {
            return new Engine("FastAsyncWorldEdit", fawe.getDescription().getVersion(), true);
        }
        Plugin we = pm.getPlugin("WorldEdit");
        return new Engine("WorldEdit", we == null ? "?" : we.getDescription().getVersion(), false);
    }

    String label() {
        return name + " " + version;
    }
}
