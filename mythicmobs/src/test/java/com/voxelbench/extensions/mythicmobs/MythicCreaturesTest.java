package com.voxelbench.extensions.mythicmobs;

import com.voxelbench.api.swarm.SwarmEntity;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MythicCreaturesTest {

    private final List<String> done = new ArrayList<>();
    private boolean refused;
    /** Whether MythicMobs takes the entity away itself. */
    private boolean removes = true;
    private boolean dead;
    private final Entity king = (Entity) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Entity.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "isDead":
                        return dead;
                    case "remove":
                        dead = true;
                        done.add("entity.remove");
                        return null;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });

    private final MythicCreatures creatures = new MythicCreatures(new MythicCreatures.Mobs() {
        @Override
        public boolean has(String name) {
            return name.equals("SkeletonKing");
        }

        @Override
        public Entity spawn(String name, Location at) {
            done.add("spawn " + name + " " + at.getX());
            return refused ? null : king;
        }

        @Override
        public void remove(Entity entity) {
            done.add("mythic.remove");
            dead = removes;
        }
    });

    @Test
    void aMobIsKnownByItsInternalName_capitalsIncluded() {
        assertNull(creatures.getEntity("Nobody"));
        assertNull(creatures.getEntity("skeletonking"));
        assertNull(creatures.getBlocks("SkeletonKing"));
        assertNull(creatures.getPreparation("SkeletonKing"));
    }

    @Test
    void itIsSpawnedWhereAsked_andMythicMobsForgetsIt() throws Exception {
        SwarmEntity entity = creatures.getEntity("SkeletonKing");
        assertSame(king, entity.spawn(new Location(null, 12, 1, 5)));
        entity.remove(king);
        assertEquals(List.of("spawn SkeletonKing 12.0", "mythic.remove"), done);
    }

    @Test
    void anEntityThatMythicMobsDoesNotKnowAnyLongerGoesToo() throws Exception {
        removes = false;
        creatures.getEntity("SkeletonKing").remove(king);
        assertEquals(List.of("mythic.remove", "entity.remove"), done);
    }

    @Test
    void aSpawnThatIsRefusedIsAFailure_notAMissingCreature() {
        refused = true;
        SwarmEntity entity = creatures.getEntity("SkeletonKing");
        assertThrows(IllegalStateException.class, () -> entity.spawn(new Location(null, 0, 0, 0)));
    }
}
