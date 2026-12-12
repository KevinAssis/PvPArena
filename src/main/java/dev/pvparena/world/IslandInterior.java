package dev.pvparena.world;

import java.util.List;
import java.util.Random;

record IslandInterior(double frequency, double caveFrequency, double caveRoughness, Range floors, Range corridors, Range rooms,
                      int roomSpacing, double roomFrequency, int ladder, List<Ore> ores) {
    private static final int FLOOR_STEP = 5;
    private static final int FIRST_FLOOR_DEPTH = 4;
    private static final int SHAFT_X = 2;
    private static final int SHAFT_Z = 2;

    record Range(int min, int max, double deviation) {
        int sample(Random random) {
            return (int) Math.clamp(Math.round((min + (double) max) / 2 + random.nextGaussian() * deviation), min, max);
        }
    }

    record Ore(int block, double frequency, int spacing, int minRadius, int maxRadius) {
        boolean contains(long seed, int x, int y, int z) {
            long cell = hash(seed ^ block, Math.floorDiv(x, spacing), Math.floorDiv(y, spacing), Math.floorDiv(z, spacing));
            if (unit(cell) >= frequency) return false;
            int radius = minRadius + Math.floorMod(cell >>> 18, maxRadius - minRadius + 1);
            int travel = spacing - 2 * radius;
            int dx = Math.floorMod(x, spacing) - radius - Math.floorMod(cell >>> 8, travel);
            int dy = Math.floorMod(y, spacing) - radius - Math.floorMod(cell >>> 25, travel);
            int dz = Math.floorMod(z, spacing) - radius - Math.floorMod(cell >>> 39, travel);
            return dx * dx + 2 * dy * dy + dz * dz <= radius * radius;
        }
    }

    record Layout(long seed, boolean cave, int floors, int corridor, int room, int radius, int spacing,
                  double roomFrequency, int ladder, List<Ore> ores, double caveRoughness) {
        boolean isShaft(int x, int z) {
            return x == SHAFT_X && z == SHAFT_Z;
        }

        boolean nearShaft(int x, int z) {
            return Math.abs(x - SHAFT_X) <= 1 && Math.abs(z - SHAFT_Z) <= 1;
        }

        int shaftBottom() {
            return -FIRST_FLOOR_DEPTH - (floors - 1) * FLOOR_STEP + 1;
        }

        int arenaFloor(int requestedRadius, int thickness, Random random) {
            int start = random.nextInt(floors);
            for (int offset = 0; offset < floors; offset++) {
                int floor = (start + offset) % floors;
                int depth = FIRST_FLOOR_DEPTH + floor * FLOOR_STEP;
                int limit = (int) (radius * Math.sqrt(Math.max(0, 1 - (double) (depth + 2) / thickness))) - 1;
                if (limit >= requestedRadius) return -depth;
            }
            return 0;
        }

        boolean open(int x, int y, int z, int thickness) {
            int floor = Math.floorDiv(-y - 1, FLOOR_STEP);
            if (floor < 0 || floor >= floors) return false;
            int floorY = -FIRST_FLOOR_DEPTH - floor * FLOOR_STEP;
            if (y <= floorY || y > floorY + 3) return false;

            // O bloco abaixo do piso e as paredes externas continuam dentro do casco.
            int depth = -floorY + 2;
            int limit = (int) (radius * Math.sqrt(Math.max(0, 1 - (double) depth / thickness))) - 1;
            if (limit < 3) return false;
            if ((long) x * x + (long) z * z > (long) limit * limit) return false;
            if (x >= -3 && x <= 3 && z >= -3 && z <= 3) return true;

            int cellX = Math.floorDiv(x + spacing / 2, spacing);
            int cellZ = Math.floorDiv(z + spacing / 2, spacing);
            int localX = x - cellX * spacing;
            int localZ = z - cellZ * spacing;
            if (Math.hypot(cellX * spacing, cellZ * spacing) > limit - room / 2.0) return false;
            if (unit(hash(seed, cellX, floor, cellZ)) < roomFrequency || (cellX == 0 && cellZ == 0)) {
                boolean inRoom = cave
                    ? 4L * (localX * localX + localZ * localZ) <= (long) room * room
                    : 2 * Math.abs(localX) <= room && 2 * Math.abs(localZ) <= room;
                if (inRoom || (cave && caveRoughness > 0 && cavePocket(cellX, cellZ, localX, localZ, floor, y - floorY))) return true;
            }

            // Cada célula liga seu centro a uma célula mais próxima da origem.
            int nextX = Integer.signum(localX);
            int nextZ = Integer.signum(localZ);
            double offsetX = cave ? Math.sin(2 * Math.PI * localZ / spacing) : 0;
            double offsetZ = cave ? Math.sin(2 * Math.PI * localX / spacing) : 0;
            boolean eastWest = 2 * Math.abs(localZ - offsetZ) <= corridor && nextX != 0
                && (parentAxis(cellX, cellZ, floor) == -nextX
                    || (Math.hypot((cellX + nextX) * spacing, cellZ * spacing) <= limit - room / 2.0
                        && parentAxis(cellX + nextX, cellZ, floor) == nextX));
            boolean northSouth = 2 * Math.abs(localX - offsetX) <= corridor && nextZ != 0
                && (parentAxis(cellX, cellZ, floor) == -2 * nextZ
                    || (Math.hypot(cellX * spacing, (cellZ + nextZ) * spacing) <= limit - room / 2.0
                        && parentAxis(cellX, cellZ + nextZ, floor) == 2 * nextZ));
            return eastWest || northSouth || (2 * Math.abs(localX) <= corridor && 2 * Math.abs(localZ) <= corridor);
        }

        private boolean cavePocket(int cellX, int cellZ, int x, int z, int floor, int height) {
            long key = hash(seed ^ 0xD4C33A8F, cellX, floor, cellZ);
            double direction = unit(key) * Math.TAU;
            double width = Math.min((spacing - 2) / 2.0, room * (.26 + .13 * caveRoughness));
            double shift = room * (.23 + .12 * caveRoughness);
            double dx = x - Math.cos(direction) * shift;
            double dz = z - Math.sin(direction) * shift;
            double roof = height == 3 ? 0.76 : 1.0;
            double contour = width * roof * (1 + .18 * caveRoughness * Math.sin(3 * Math.atan2(dz, dx) + direction));
            return dx * dx + dz * dz <= contour * contour;
        }

        // O sinal representa a coordenada da célula. O deslocamento até o pai tem sinal oposto.
        private int parentAxis(int x, int z, int floor) {
            if (x == 0) return 2 * Integer.signum(z);
            if (z == 0 || (hash(seed, x, floor, z) & 1) == 0) return Integer.signum(x);
            return 2 * Integer.signum(z);
        }

        int solidBlock(int base, int x, int y, int z, int dx, int relativeY, int dz) {
            int core = radius - 3;
            if (relativeY < shaftBottom() - 3 || relativeY > -2 || dx * dx + dz * dz > core * core) {
                return base;
            }
            return oreBlock(base, ores, seed, x, y, z);
        }
    }

    static int oreBlock(int base, List<Ore> ores, long seed, int x, int y, int z) {
        for (Ore ore : ores) {
            if (ore.contains(seed, x, y, z)) return ore.block();
        }
        return base;
    }

    Layout layout(int seed, int centerX, int centerZ, int height, int radius, int thickness) {
        long key = hash(seed, centerX, height, centerZ);
        Random random = new Random(key);
        if (random.nextDouble() >= frequency || radius < 8 || thickness < 8) return null;
        int depthAtShaft = (int) (thickness * (1 - 16.0 / (radius * radius)));
        if (depthAtShaft < 7) return null;
        int availableFloors = 1 + (depthAtShaft - 7) / FLOOR_STEP;
        int count = Math.min(floors.sample(random), availableFloors);
        return new Layout(key, random.nextDouble() < caveFrequency, count, corridors.sample(random),
            rooms.sample(random), radius, roomSpacing, roomFrequency, ladder, ores, caveRoughness);
    }

    private static long hash(long seed, int x, int y, int z) {
        long bits = seed ^ (long) x * 0x9E3779B97F4A7C15L ^ (long) y * 0xC2B2AE3D27D4EB4FL ^ (long) z * 0x165667B19E3779F9L;
        bits = (bits ^ (bits >>> 30)) * 0xBF58476D1CE4E5B9L;
        bits = (bits ^ (bits >>> 27)) * 0x94D049BB133111EBL;
        return bits ^ (bits >>> 31);
    }

    private static double unit(long bits) {
        return (bits >>> 11) * 0x1.0p-53;
    }
}
