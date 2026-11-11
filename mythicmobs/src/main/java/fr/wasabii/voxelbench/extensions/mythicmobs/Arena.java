package fr.wasabii.voxelbench.extensions.mythicmobs;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * The creatures' temporary pen: a floor and a low wall of barrier blocks
 * around the zone, at the zone's height. The bench zone is up in the air
 * (y = 100 in a flat world): without a floor, the creatures fell 160 blocks;
 * placed on the ground, they were more than 128 blocks from the player, and
 * Minecraft immediately despawns a monster that far away. Here they stay close
 * to the player, so they stay active. Barriers are placed ONLY on air, and
 * turned back into air at the end.
 */
final class Arena {

    /** The wall stops a jumping 2.4-block-tall creature (wither skeleton). */
    static final int WALL_HEIGHT = 3;

    private final List<Block> placed = new ArrayList<>();

    /** The floor: a disc of radius {@code radius + 1} around the zone. */
    static List<int[]> floorOffsets(int radius) {
        List<int[]> out = new ArrayList<>();
        int outer = radius + 1;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                if (Math.hypot(dx, dz) <= outer + 0.5) out.add(new int[]{dx, dz});
            }
        }
        return out;
    }

    /** The wall: the outer ring of the floor. */
    static List<int[]> wallOffsets(int radius) {
        int outer = radius + 1;
        List<int[]> out = new ArrayList<>();
        for (int[] o : floorOffsets(radius)) {
            if (Math.hypot(o[0], o[1]) > outer - 0.5) out.add(o);
        }
        return out;
    }

    /** Builds the pen around {@code centre}. On the thread that owns the zone. */
    void build(Location centre, int radius) {
        World w = centre.getWorld();
        int cx = centre.getBlockX();
        int cy = centre.getBlockY();
        int cz = centre.getBlockZ();
        for (int[] o : floorOffsets(radius)) place(w.getBlockAt(cx + o[0], cy - 1, cz + o[1]));
        for (int[] o : wallOffsets(radius)) {
            for (int h = 0; h < WALL_HEIGHT; h++) place(w.getBlockAt(cx + o[0], cy + h, cz + o[1]));
        }
    }

    private void place(Block b) {
        if (b.getType().isAir()) {
            b.setType(Material.BARRIER, false);
            placed.add(b);
        }
    }

    /** Turns each placed barrier back into air, if it is still there. */
    void restore() {
        for (Block b : placed) {
            if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false);
        }
        placed.clear();
    }
}
