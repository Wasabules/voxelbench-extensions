package fr.wasabii.voxelbench.extensions.chunky;

import java.util.SplittableRandom;

/**
 * The test's arithmetic, without Bukkit or Chunky: the number of chunks in an
 * area, the time it would take at the measured rate, and the choice of an area
 * the server has most likely never generated.
 */
final class PregenMath {

    /** No closer than this to the border center: out where nobody goes, so nothing has been generated. */
    static final int MIN_DISTANCE = 20_000;

    static final int MAX_DISTANCE = 1_000_000;

    /** Margin left between the area and the world border. */
    static final int BORDER_MARGIN = 1_024;

    private PregenMath() {
    }

    /** Chunks in a square of radius {@code radiusBlocks}: (2 × ⌈r / 16⌉ + 1)², the way Chunky walks it. */
    static long squareChunks(int radiusBlocks) {
        long side = 2L * ((radiusBlocks + 15) / 16) + 1;
        return side * side;
    }

    /** Minutes to generate a square of radius {@code radiusBlocks} at {@code chunksPerSecond}. */
    static double etaMinutes(int radiusBlocks, double chunksPerSecond) {
        if (!(chunksPerSecond > 0)) return Double.NaN;
        return squareChunks(radiusBlocks) / chunksPerSecond / 60.0;
    }

    /** The chosen center, and whether it is far enough to be untouched. */
    static final class Area {
        final double x;
        final double z;
        final boolean fresh;

        Area(double x, double z, boolean fresh) {
            this.x = x;
            this.z = z;
            this.fresh = fresh;
        }
    }

    /**
     * A random center between {@link #MIN_DISTANCE} and the border (minus the
     * margin and the radius) away from the border center: each run lands
     * somewhere else, so on chunks that were never generated. A border too
     * small for that: its center, marked as not fresh (Chunky quickly skips
     * chunks that exist, so the measured rate is then not that of generation).
     */
    static Area chooseArea(double borderCenterX, double borderCenterZ, double borderSize, int radius, SplittableRandom random) {
        double reach = Math.min(MAX_DISTANCE, borderSize / 2 - radius - BORDER_MARGIN);
        if (reach < MIN_DISTANCE) return new Area(borderCenterX, borderCenterZ, false);
        double distance = MIN_DISTANCE + random.nextDouble() * (reach - MIN_DISTANCE);
        // Along one axis or the other, on either side: the area stays inside the border's square.
        double other = (random.nextDouble() * 2 - 1) * distance;
        boolean alongX = random.nextBoolean();
        double sign = random.nextBoolean() ? 1 : -1;
        double x = borderCenterX + (alongX ? sign * distance : other);
        double z = borderCenterZ + (alongX ? other : sign * distance);
        // Aligned on a chunk, so that two runs never half-overlap.
        return new Area(Math.floor(x / 16) * 16 + 8, Math.floor(z / 16) * 16 + 8, true);
    }
}
