package dev.pvparena.world;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;

final class IslandSupports {
    record Rules(double islandChance, double mazeChance, int stone, int brick, int trim) {
        boolean enabled() {
            return islandChance > 0 || mazeChance > 0;
        }

        boolean island(int seed, int x, int z, int layer) {
            return selected(IslandScatter.mix(seed ^ 0x46E1A8, x, z, layer), islandChance);
        }

        boolean maze(long key) {
            return selected(IslandScatter.mix((int) key ^ 0x713C5D, (int) (key >>> 32), 0, 0), mazeChance);
        }

        private static boolean selected(long key, double chance) {
            return (key >>> 11) * 0x1.0p-53 < chance;
        }
    }

    private record Pillar(int x, int z, int top, int width, long key, boolean built) {
        int reach() { return width + (built ? 1 : 3); }

        Slice at(int y) {
            int fromTop = top - y;
            if (built) {
                boolean band = y < 3 || fromTop <= 3 || fromTop % 14 <= 1;
                return new Slice(width + (band ? 1 : 0), 0, 0, 0, 0, band);
            }
            double phase = (key >>> 11) * 0x1.0p-53 * Math.TAU;
            double flare = Math.max(0, 1 - y / 19.0) + Math.max(0, 1 - fromTop / 19.0);
            double radius = width + .25 + flare * 1.25 + Math.sin(y * .12 + phase) * .45;
            return new Slice(reach(), Math.sin(y * .055 + phase) * .9, Math.cos(y * .047 + phase) * .9, radius, phase, false);
        }

        boolean overlaps(int minX, int minZ, int maxX, int maxZ) {
            return x - reach() <= maxX && x + reach() >= minX && z - reach() <= maxZ && z + reach() >= minZ;
        }
    }

    private record Slice(int reach, double leanX, double leanZ, double radius, double phase, boolean band) {
        boolean contains(int x, int z) {
            if (Math.abs(x) > reach || Math.abs(z) > reach) return false;
            if (radius == 0) return true;
            double dx = x - leanX, dz = z - leanZ;
            double uneven = radius + Math.sin(dx * 1.7 + dz * 1.3 + phase) * .35;
            return dx * dx + dz * dz <= uneven * uneven;
        }
    }

    private record Clearance(int x, int z, int bottom, int top, int radius) {}

    private final Rules rules;
    private final int startX;
    private final int startZ;
    private final BitSet reserved = new BitSet();
    private final List<Pillar> rock = new ArrayList<>();
    private final List<Pillar> masonry = new ArrayList<>();
    private final List<Clearance> clearances = new ArrayList<>();

    IslandSupports(Rules rules, int startX, int startZ) {
        this.rules = rules;
        this.startX = startX;
        this.startZ = startZ;
    }

    void island(int seed, int x, int z, int layer, int top, int radius) {
        rock.add(new Pillar(x, z, top, Math.clamp(radius / 9, 1, 6), IslandScatter.mix(seed, x, z, layer), false));
    }

    void reserveMaze(SkyMaze maze, boolean hasLoot) {
        int edge = maze.extent();
        int facade = maze.half() + 1;
        for (int x = min(maze.x() - edge, startX); x <= max(maze.x() + edge, startX); x++) {
            for (int z = min(maze.z() - edge, startZ); z <= max(maze.z() + edge, startZ); z++) {
                boolean shell = Math.abs(startX + x - maze.x()) <= facade && Math.abs(startZ + z - maze.z()) <= facade;
                reserve(x, z, maze.y(), shell ? maze.roof() + 4 : maze.y() + 3);
            }
        }
        if (hasLoot) {
            for (var ledge : maze.parkour()) {
                for (int x = min(ledge.x(), startX); x <= max(ledge.x() + 1, startX); x++) {
                    for (int z = min(ledge.z(), startZ); z <= max(ledge.z() + 1, startZ); z++) {
                        reserve(x, z, ledge.y(), ledge.y() + 3);
                    }
                }
            }
        }
    }

    void maze(SkyMaze maze) {
        if (!rules.maze(maze.seed())) return;
        int offset = maze.half() < 7 ? 0 : maze.half() - 2;
        int[] positions = offset == 0 ? new int[] {0} : new int[] {-offset, offset};
        int width = maze.half() < 7 ? 1 : Math.clamp(maze.half() / 10, 1, 3);
        for (int dx : positions) {
            for (int dz : positions) {
                masonry.add(new Pillar(maze.x() + dx, maze.z() + dz, maze.y(), width, 0, true));
            }
        }
    }

    void reserveZone(Arena zone, int headroom) {
        int radius = zone.radius();
        for (int x = min(zone.x() - radius, startX); x <= max(zone.x() + radius, startX); x++) {
            for (int z = min(zone.z() - radius, startZ); z <= max(zone.z() + radius, startZ); z++) {
                if (zone.containsColumn(startX + x, startZ + z)) reserve(x, z, zone.y(), zone.y() + headroom);
            }
        }
    }

    void reserveClearance(int x, int y, int z, int radius, int headroom) {
        int top = y + headroom - 1;
        clearances.add(new Clearance(x, z, y, top, radius));
        for (int bx = min(x - radius, startX); bx <= max(x + radius, startX); bx++) {
            for (int bz = min(z - radius, startZ); bz <= max(z + radius, startZ); bz++) {
                reserve(bx, bz, y, top);
            }
        }
    }

    boolean obstructsDecoration(int x, int y, int z, int reach, int height) {
        int top = y + height - 1;
        for (var space : clearances) {
            if (space.bottom() <= top && space.top() >= y && Math.abs(space.x() - x) <= space.radius() + reach
                && Math.abs(space.z() - z) <= space.radius() + reach) return true;
        }
        return overlapsDecoration(masonry, x, y, z, reach, top) || overlapsDecoration(rock, x, y, z, reach, top);
    }

    private static boolean overlapsDecoration(List<Pillar> pillars, int x, int y, int z, int reach, int top) {
        for (var pillar : pillars) {
            if (pillar.top() <= y || !pillar.overlaps(x - reach, z - reach, x + reach, z + reach)) continue;
            for (int by = y; by <= Math.min(top, pillar.top() - 1); by++) {
                var slice = pillar.at(by);
                for (int bx = x - reach; bx <= x + reach; bx++) {
                    for (int bz = z - reach; bz <= z + reach; bz++) {
                        if (slice.contains(bx - pillar.x(), bz - pillar.z())) return true;
                    }
                }
            }
        }
        return false;
    }

    void reserve(int x, int z, int bottom, int top) {
        int from = Math.max(0, bottom);
        int to = Math.min(ChunkUtil.HEIGHT_MINUS_1, top);
        if (from > to) return;
        int column = columnIndex(x, z);
        reserved.set(column + from, column + to + 1);
    }

    void render(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections) {
        for (Pillar pillar : masonry) renderPillar(blocks, sections, pillar);
        for (Pillar pillar : rock) renderPillar(blocks, sections, pillar);
    }

    private void renderPillar(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections, Pillar pillar) {
        if (!pillar.overlaps(startX, startZ, startX + ChunkUtil.SIZE_MINUS_1, startZ + ChunkUtil.SIZE_MINUS_1)) return;
        int top = Math.min(pillar.top(), ChunkUtil.HEIGHT);
        for (int y = 0; y < top; y++) {
            var slice = pillar.at(y);
            int block = pillar.built() ? slice.band() ? rules.trim() : rules.brick() : rules.stone();
            int reach = slice.reach();
            var fluid = sections[ChunkUtil.indexSection(y)].getComponent(FluidSection.getComponentType());
            for (int x = min(pillar.x() - reach, startX); x <= max(pillar.x() + reach, startX); x++) {
                for (int z = min(pillar.z() - reach, startZ); z <= max(pillar.z() + reach, startZ); z++) {
                    if (slice.contains(startX + x - pillar.x(), startZ + z - pillar.z())
                        && !reserved.get(columnIndex(x, z) + y) && blocks.getBlock(x, y, z) == 0
                        && (fluid == null || fluid.getFluidId(x, y & ChunkUtil.SIZE_MASK, z) == 0)) {
                        blocks.setBlock(x, y, z, block, 0, 0);
                    }
                }
            }
        }
    }

    private static int columnIndex(int x, int z) {
        return (z * ChunkUtil.SIZE + x) * ChunkUtil.HEIGHT;
    }

    private static int min(int world, int start) {
        return Math.max(0, world - start);
    }

    private static int max(int world, int start) {
        return Math.min(ChunkUtil.SIZE_MINUS_1, world - start);
    }
}
