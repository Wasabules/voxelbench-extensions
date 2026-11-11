package fr.wasabii.voxelbench.extensions.mythicmobs;

import java.util.ArrayList;
import java.util.List;

/**
 * Where to spawn the creatures: a sunflower spiral (golden angle) in a disc.
 * Even density whatever the count, no stacking in the center, and the same
 * placement from one run to the next, so two runs measure the same thing.
 */
final class SpawnLayout {

    static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    private SpawnLayout() {
    }

    /** {@code count} {x, z} offsets in a disc of radius {@code radius}, centered on 0. */
    static List<double[]> offsets(int count, double radius) {
        List<double[]> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double r = radius * Math.sqrt((i + 0.5) / count);
            double theta = i * GOLDEN_ANGLE;
            out.add(new double[]{r * Math.cos(theta), r * Math.sin(theta)});
        }
        return out;
    }

    /** The share of zone {@code index} when {@code total} creatures are spread over {@code zones} zones. */
    static int share(int total, int zones, int index) {
        return total / zones + (index < total % zones ? 1 : 0);
    }
}
