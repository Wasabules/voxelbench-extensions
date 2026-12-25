package com.voxelbench.extensions.mythicmobs;

import com.voxelbench.api.VoxelBenchAPI;
import com.voxelbench.api.swarm.SwarmEntity;
import com.voxelbench.api.swarm.SwarmExtension;
import io.lumine.mythic.core.mobs.ActiveMob;
import io.lumine.mythic.core.mobs.MobExecutor;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.function.Supplier;

/**
 * MythicMobs creatures around simulated players: {@code extension: mythicmobs:<internal name>} in
 * a scenario of VoxelBench 3.3.0 and later.
 *
 * <p>This class names types of extension API 2.1: only touch it once that version is known to be
 * there, or an older VoxelBench fails to load it.
 */
final class MythicCreatures implements SwarmExtension {

    static final String ID = "mythicmobs";

    /** What we need of MythicMobs: one test replaces it. */
    interface Mobs {
        boolean has(String name);

        /** @return {@code null} if MythicMobs, or another plugin, refused it */
        Entity spawn(String name, Location at);

        void remove(Entity entity);
    }

    private final Mobs mobs;

    MythicCreatures(Mobs mobs) {
        this.mobs = mobs;
    }

    static void register(VoxelBenchAPI api, Supplier<MobExecutor> mobs, Plugin owner) {
        api.getSwarmRegistry().register(ID, new MythicCreatures(new Mobs() {
            @Override
            public boolean has(String name) {
                return executor().getMythicMob(name).isPresent();
            }

            @Override
            public Entity spawn(String name, Location at) {
                ActiveMob mob = executor().spawnMob(name, at);
                return mob == null || mob.getEntity() == null ? null : mob.getEntity().getBukkitEntity();
            }

            @Override
            public void remove(Entity entity) {
                executor().getActiveMob(entity.getUniqueId()).ifPresent(ActiveMob::remove);
            }

            private MobExecutor executor() {
                MobExecutor executor = mobs.get();
                if (executor == null) throw new IllegalStateException("MythicMobs is not running");
                return executor;
            }
        }), owner);
    }

    @Override
    public SwarmEntity getEntity(String name) {
        if (!mobs.has(name)) return null;
        return new SwarmEntity() {
            @Override
            public Entity spawn(Location at) {
                Entity entity = mobs.spawn(name, at);
                if (entity == null) {
                    throw new IllegalStateException("MythicMobs did not spawn " + name
                            + ": look for a condition of its own, or for a plugin that cancels spawns");
                }
                return entity;
            }

            /** MythicMobs forgets it too: its timers, its boss bar, its threat table. */
            @Override
            public void remove(Entity entity) {
                mobs.remove(entity);
                if (!entity.isDead()) entity.remove();
            }
        };
    }
}
