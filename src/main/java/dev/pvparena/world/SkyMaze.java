package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;

import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;
import dev.pvparena.world.IslandWorldGenerator.IslandKey;

record SkyMaze(int x, int y, int z, int cellSize, int cells, int floors, int doorway, long seed, boolean standalone,
               Design design) {
    record Design(int facade, double loops, boolean sideLadders, boolean galleries,
                  double parkourChance, boolean parkourGlider) {}
    record Ledge(int x, int y, int z, boolean prize) {}
    static final int FLOOR_HEIGHT = 5;
    private static final int WALKWAY = 2;

    int half() { return cells * cellSize / 2; }
    int extent() { return half() + WALKWAY; }
    int roof() { return y + floors * FLOOR_HEIGHT; }

    boolean covers(int bx, int bz, int padding) {
        return Math.abs(bx - x) <= extent() + padding && Math.abs(bz - z) <= extent() + padding;
    }

    void render(int worldSeed, GeneratedBlockChunk blocks, int startX, int startZ, int stone, int ladder,
                IslandLighting lighting, List<IslandInterior.Ore> ores, IslandWorldGenerator.Loot loot) {
        int outer = extent();
        for (int bx = Math.max(0, x - outer - startX); bx <= Math.min(ChunkUtil.SIZE_MINUS_1, x + outer - startX); bx++) {
            int dx = bx + startX - x;
            for (int bz = Math.max(0, z - outer - startZ); bz <= Math.min(ChunkUtil.SIZE_MINUS_1, z + outer - startZ); bz++) {
                int dz = bz + startZ - z;
                int lightSpacing = lighting.spacing(worldSeed, x + dx, z + dz);
                if (Math.abs(dx) > half() || Math.abs(dz) > half()) {
                    if (standalone || blocks.getBlock(bx, y, bz) == 0) {
                        blocks.setBlock(bx, y, bz, lit(dx, dz, lightSpacing) ? lighting.block(worldSeed, x + dx, y, z + dz) : stone, 0, 0);
                    }
                    clear(blocks, bx, y + 1, bz);
                    clear(blocks, bx, y + 2, bz);
                } else {
                    for (int by = y; by <= roof(); by++) {
                        int relative = by - y;
                        int floor = Math.min(floors - 1, relative / FLOOR_HEIGHT);
                        int level = relative % FLOOR_HEIGHT;
                        int block;
                        if (ladderAt(dx, dz) && relative > 0) block = ladder;
                        else if (relative > 0 && ladderSupportAt(dx, dz)) block = stone;
                        else if (level == 0) block = lit(dx, dz, lightSpacing) ? lighting.block(worldSeed, x + dx, by, z + dz) : stone;
                        else if (wall(dx, dz, floor)) block = IslandInterior.oreBlock(stone, ores, seed, x + dx, by, z + dz);
                        else if (level == 1 && loot != null) block = lootAt(dx, dz, floor, loot);
                        else block = 0;
                        if (block != 0) blocks.setBlock(bx, by, bz, block, 0, 0);
                        else clear(blocks, bx, by, bz);
                    }
                    if (ladderAt(dx, dz)) blocks.setBlock(bx, roof() + 1, bz, ladder, 0, 0);
                    if (ladderSupportAt(dx, dz)) blocks.setBlock(bx, roof() + 1, bz, stone, 0, 0);
                }
                if (design.facade() != 0) renderFacade(blocks, bx, bz, dx, dz);
            }
        }
        if (loot != null) renderParkour(blocks, startX, startZ, stone, loot);
    }

    List<Ledge> parkour() {
        if (design.parkourChance() <= 0 || half() < 12) return List.of();
        long key = IslandScatter.mix((int) seed ^ 0x7ABCF2, x, z, y);
        if ((key >>> 11) * 0x1.0p-53 >= design.parkourChance()) return List.of();
        int direction = Math.floorMod(key, 4);
        var ledges = new ArrayList<Ledge>(4);
        for (int i = 0; i < 4; i++) {
            int along = 2 + i * 3;
            int cross = i == 1 ? 1 : i == 2 ? -1 : 0;
            int dx = direction == 0 ? along : direction == 1 ? -along : cross;
            int dz = direction == 2 ? along : direction == 3 ? -along : cross;
            ledges.add(new Ledge(x + dx, roof() + i + 1, z + dz, i == 3));
        }
        return ledges;
    }

    private void renderParkour(GeneratedBlockChunk blocks, int startX, int startZ, int stone, IslandWorldGenerator.Loot loot) {
        for (var ledge : parkour()) {
            int dx = ledge.x() - startX;
            int dz = ledge.z() - startZ;
            int material = design.facade() == 0 ? stone : design.facade();
            for (int bx = Math.max(0, dx); bx <= Math.min(ChunkUtil.SIZE_MINUS_1, dx + 1); bx++) {
                for (int bz = Math.max(0, dz); bz <= Math.min(ChunkUtil.SIZE_MINUS_1, dz + 1); bz++) {
                    if (blocks.getBlock(bx, ledge.y(), bz) != 0) continue;
                    blocks.setBlock(bx, ledge.y(), bz, material, 0, 0);
                    if (ledge.prize() && bx == dx && bz == dz && blocks.getBlock(bx, ledge.y() + 1, bz) == 0) {
                        blocks.setBlock(bx, ledge.y() + 1, bz, design.parkourGlider() ? loot.gliderPot() : loot.pot(), 0, 0);
                    }
                }
            }
        }
    }

    private void renderFacade(GeneratedBlockChunk blocks, int bx, int bz, int dx, int dz) {
        int ax = Math.abs(dx), az = Math.abs(dz), edge = half();
        boolean corner = ax >= edge - 1 && az >= edge - 1 && ax <= edge + 1 && az <= edge + 1;
        boolean crest = (ax == edge && az <= edge) || (az == edge && ax <= edge);
        if (corner && (ax > edge || az > edge)) {
            for (int by = y + 1; by <= roof(); by++) blocks.setBlock(bx, by, bz, design.facade(), 0, 0);
        } else if ((ax == edge + 1 && az <= edge - 2) || (az == edge + 1 && ax <= edge - 2)) {
            int along = ax > edge ? dz : dx;
            if (Math.abs(along) > doorway && Math.floorMod(along, Math.max(6, cellSize)) == 0) {
                for (int by = y + 1; by < roof() - FLOOR_HEIGHT + 2; by++) blocks.setBlock(bx, by, bz, design.facade(), 0, 0);
            } else if (Math.abs(along) > doorway) {
                for (int by = y + FLOOR_HEIGHT; by <= roof(); by += FLOOR_HEIGHT) blocks.setBlock(bx, by, bz, design.facade(), 0, 0);
            }
        }
        if (corner || (crest && Math.floorMod(dx + dz, 3) != 0)) {
            blocks.setBlock(bx, roof() + 1, bz, design.facade(), 0, 0);
            if (corner) blocks.setBlock(bx, roof() + 2, bz, design.facade(), 0, 0);
        }
    }

    void addShafts(List<IslandWorldGenerator.Shaft> result) {
        result.add(new IslandWorldGenerator.Shaft(x, z, roof(), y + 1, roof() - FLOOR_HEIGHT + 1, y + 1));
        int corner = (cells / 2) * cellSize;
        if (ladderAt(corner, -corner)) {
            result.add(new IslandWorldGenerator.Shaft(x + corner, z - corner, roof(), y + 1, roof() - FLOOR_HEIGHT + 1, y + 1));
            result.add(new IslandWorldGenerator.Shaft(x - corner, z + corner, roof(), y + 1, roof() - FLOOR_HEIGHT + 1, y + 1));
        }
    }

    void addSpawns(List<Site> result, IslandKey island, int minX, int minZ, int maxX, int maxZ) {
        int step = Math.max(2, half() / 8);
        for (int floor = 0; floor < floors; floor++) {
            for (int dx = -half() + 1; dx < half(); dx += step) {
                for (int dz = -half() + 1; dz < half(); dz += step) {
                    if (x + dx < minX || x + dx > maxX || z + dz < minZ || z + dz > maxZ
                        || (dx == 0 && dz == -1) || ladderAt(dx, dz) || ladderSupportAt(dx, dz) || wall(dx, dz, floor)) continue;
                    result.add(new Site(x + dx, y + floor * FLOOR_HEIGHT + 1, z + dz, SiteKind.INTERIOR, island));
                }
            }
        }
    }

    boolean wall(int dx, int dz, int floor) {
        int edge = half();
        int relX = dx + edge, relZ = dz + edge;
        boolean xWall = relX % cellSize == 0;
        boolean zWall = relZ % cellSize == 0;
        if (xWall && zWall) return true;
        if (Math.abs(dx) == edge) return floor > 0 || Math.abs(dz) * 2 > doorway;
        if (Math.abs(dz) == edge) return floor > 0 || Math.abs(dx) * 2 > doorway;
        if (xWall) {
            if (gallery(dx, dz, floor)) return false;
            if (Math.abs(relZ % cellSize - cellSize / 2) * 2 >= doorway) return true;
            int right = relX / cellSize - cells / 2;
            int row = relZ / cellSize - cells / 2;
            return parent(right, row, floor) != -1 && parent(right - 1, row, floor) != 1
                && !extraDoor(right, row, floor, 0xC872);
        }
        if (zWall) {
            if (gallery(dz, dx, floor)) return false;
            if (Math.abs(relX % cellSize - cellSize / 2) * 2 >= doorway) return true;
            int col = relX / cellSize - cells / 2;
            int bottom = relZ / cellSize - cells / 2;
            return parent(col, bottom, floor) != -2 && parent(col, bottom - 1, floor) != 2
                && !extraDoor(col, bottom, floor, 0x69ED);
        }
        return false;
    }

    private boolean gallery(int boundary, int along, int floor) {
        return design.galleries() && cells >= 3 && floor % 2 == 0
            && Math.abs(boundary) * 2 == cellSize && Math.abs(along) < cellSize * 3 / 2;
    }

    private boolean extraDoor(int col, int row, int floor, int salt) {
        return design.loops() > 0
            && (IslandScatter.mix((int) seed ^ salt, col, row, floor) >>> 11) * 0x1.0p-53 < design.loops();
    }

    private int parent(int col, int row, int floor) {
        if (col == 0) return -2 * Integer.signum(row);
        if (row == 0 || (IslandScatter.mix((int) seed, col, row, floor) & 1) == 0) return -Integer.signum(col);
        return -2 * Integer.signum(row);
    }

    private int lootAt(int dx, int dz, int floor, IslandWorldGenerator.Loot loot) {
        if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) return 0;
        if ((dx + half()) % cellSize != 1 || (dz + half()) % cellSize != 1) return 0;
        long hash = IslandScatter.mix((int) seed, dx, dz, floor + 9);
        return (hash >>> 11) * 0x1.0p-53 < loot.frequency()
            ? loot.potFor(IslandScatter.mix((int) seed, dx, dz, ~floor)) : 0;
    }

    private boolean lit(int dx, int dz, int spacing) {
        if (spacing == 0) return false;
        return (Math.floorMod(dx, spacing) == 0 && Math.floorMod(dz, spacing) == 0)
            || (Math.floorMod(dx + half(), cellSize) == 2 && Math.floorMod(dz + half(), cellSize) == 2);
    }

    private boolean ladderAt(int dx, int dz) {
        if (dx == 0 && dz == 0) return true;
        int corner = (cells / 2) * cellSize;
        return design.sideLadders() && cells >= 3 && floors > 1 && Math.abs(dx) == corner && dz == -dx;
    }

    private boolean ladderSupportAt(int dx, int dz) { return ladderAt(dx, dz - 1); }

    private static void clear(GeneratedBlockChunk chunk, int x, int y, int z) {
        if (chunk.getBlock(x, y, z) != 0) chunk.setBlock(x, y, z, 0, 0, 0);
    }
}
