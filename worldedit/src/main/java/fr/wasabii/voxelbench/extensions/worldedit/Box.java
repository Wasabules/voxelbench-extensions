package fr.wasabii.voxelbench.extensions.worldedit;

/**
 * A cube of blocks, coordinates inclusive. The tests' geometry, without
 * WorldEdit or Bukkit: the area filled above the bench zone, and the
 * destination of a paste, placed next to its source.
 */
final class Box {

    /** Gap between a source and the copy pasted next to it. */
    static final int PASTE_GAP = 8;

    final int x0;
    final int y0;
    final int z0;
    final int size;

    Box(int x0, int y0, int z0, int size) {
        this.x0 = x0;
        this.y0 = y0;
        this.z0 = z0;
        this.size = size;
    }

    int x1() { return x0 + size - 1; }
    int y1() { return y0 + size - 1; }
    int z1() { return z0 + size - 1; }

    long volume() {
        return (long) size * size * size;
    }

    /** The edge length that fits between {@code minY} and {@code maxY}: never more than the world's height. */
    static int fit(int size, int minY, int maxY) {
        return Math.max(1, Math.min(size, maxY - minY + 1));
    }

    /**
     * Centered on the zone in X and Z, placed slightly above it (to fill air,
     * not the bench structure), moved down if it goes past the top of the world.
     */
    static Box above(int zx, int zy, int zz, int size, int minY, int maxY) {
        int s = fit(size, minY, maxY);
        int y = Math.max(minY, Math.min(zy + 2, maxY - s + 1));
        return new Box(zx - s / 2, y, zz - s / 2, s);
    }

    /** Centered on the zone, within the world's limits: the source of a paste. */
    static Box around(int zx, int zy, int zz, int size, int minY, int maxY) {
        int s = fit(size, minY, maxY);
        int y = Math.max(minY, Math.min(zy - s / 2, maxY - s + 1));
        return new Box(zx - s / 2, y, zz - s / 2, s);
    }

    /** Where the copy goes: next to it, along X, at the same height. */
    Box besideX() {
        return new Box(x1() + 1 + PASTE_GAP, y0, z0, size);
    }
}
