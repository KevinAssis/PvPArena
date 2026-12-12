package dev.pvparena.world;

import java.util.List;

record IslandLighting(int regularSpacing, List<Integer> palette, int regionSize, double darkChance, double brightChance) {
    private long region(int seed, int x, int z) {
        return IslandScatter.mix(seed ^ 0x3C51D0, Math.floorDiv(x, regionSize), Math.floorDiv(z, regionSize), 0);
    }

    int spacing(int seed, int x, int z) {
        if (regionSize == 0 || regularSpacing == 0) return regularSpacing;
        double roll = (region(seed, x, z) >>> 11) * 0x1.0p-53;
        if (roll < darkChance) return 0;
        return roll < darkChance + brightChance ? Math.max(1, regularSpacing / 2) : regularSpacing;
    }

    int block(int seed, int x, int y, int z) {
        long local = IslandScatter.mix(y ^ 0xBA2F71, x, z, 0);
        if (regionSize > 0 && Math.floorMod(local >>> 11, 100) < 85) {
            return palette.get(Math.floorMod(region(seed, x, z), palette.size()));
        }
        return palette.get(Math.floorMod(local, palette.size()));
    }
}
