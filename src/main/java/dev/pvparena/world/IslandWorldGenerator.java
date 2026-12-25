package dev.pvparena.world;

import com.hypixel.hytale.builtin.augmentblocks.AugmentBlock;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;

import com.hypixel.hytale.server.core.work.WorkItem;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.function.Predicate;


import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedEntityChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenTimingsCollector;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

import dev.pvparena.util.L10n;

record IslandWorldGenerator(int spacing, double frequency, int minRadius, int maxRadius,
                            int minY, int maxY, int layers, int thickness, int bridgeWidth,
                            int baseBlock, int surfaceBlock, int bridgeBlock, int environment,
                            int tint, Trees trees, IslandInterior interiors, Arenas arenas, List<WorkshopConfig.Bench> benches,
                            boolean connectLayers, boolean connectIslands, double shape, Starter starter, Loot loot,
                            PotionLoot potions, IslandScatter scatter, Water water, Surface surface, BridgeStairs stairs,
                            IslandMobility.Settings mobility, IslandFauna.Rules fauna,
                            IslandRouteMarkers.Options landmarks, Trails trails, HookAnchors anchors,
                            NativeIslandBiomes biomes, IslandSupports.Rules supportRules) implements IWorldGen {
    record HookAnchors(double chance, double islandChance, int spacing, int block) {}
    record Trails(double chance, int gap, int sign) {}
    record Arenas(double frequency, double underground, IslandInterior.Range radius, int block) {}
    record Trees(int spacing, double frequency, int trunk, int leaves, NativeTrees nativeTrees) {}
    record Starter(double frequency, int bush, int rubble, int cache) {}
    record Loot(double frequency, int pot, double gliderChance, int gliderPot) {
        int potFor(long seed) {
            return new SplittableRandom(seed).nextDouble() < gliderChance ? gliderPot : pot;
        }
    }
    private record Island(int y, int radius) {}
    private record Workshop(Arena zone, WorkshopConfig.Bench bench) {}
    record Reservoir(double frequency, int source, byte level, double fallChance, int flowing, byte flowingLevel) {}
    record Water(int bottomLevel, double rampChance, int rampMaxRise, Reservoir water, Reservoir lava) {
        int source() { return water.source(); }
    }
    record Surface(double mazeFrequency, double mazeOnlyFrequency, SkyMaze.Design mazeDesign, IslandLighting lighting,
                   double rockFrequency, int clearance, double fruitBushFrequency, int fruitBush) {}
    private record Plot(int x, int z, int layer, Island land, int cellX, int cellZ, IslandScatter.Spot spot) {}
    private record Lake(int x, int z, int y, int radius, int depth, Reservoir reservoir) {
        boolean covers(int bx, int bz, int margin) {
            int dx = bx - x, dz = bz - z, reach = radius + margin;
            return dx * dx + dz * dz <= reach * reach;
        }

        int floor(int bx, int bz) {
            int dx = bx - x, dz = bz - z;
            double edge = (double) (dx * dx + dz * dz) / (radius * radius);
            return y - Math.max(1, (int) Math.round(depth * (1 - edge)));
        }
    }
    private record Features(Arena arena, Workshop workshop, Lake lake, IslandInterior.Layout interior, SkyMaze maze) {}
    private record RescueRamp(int x, int y, int z, int dx, int dz, int rise) {}

    @Override
    public WorldGenTimingsCollector getTimings() {
        return null;
    }

    @Override
    public Transform[] getSpawnPoints(int seed) {
        if (scatter != null) return new Transform[] {new Transform(0.5, scatter.origin(seed).y() + 1, 0.5)};
        return new Transform[] {new Transform(axisCenter(seed, 0, true) + 0.5, island(seed, 0, 0, 0).y() + 1, axisCenter(seed, 0, false) + 0.5)};
    }

    void validateBiomes(int seed) throws WorldGenLoadException {
        if (biomes != null) biomes.validate(seed, (int) getSpawnPoints(seed)[0].getPosition().y());
    }

    @Override
    public WorkItem<GeneratedChunk> generate(int seed, long index, int chunkX, int chunkZ) {
        return new WorkItem<>() {
            @Override protected GeneratedChunk run() {
                return buildChunk(seed, index, chunkX, chunkZ);
            }
        };
    }

    GeneratedChunk buildChunk(int seed, long index, int chunkX, int chunkZ) {
        GeneratedBlockChunk blocks = new GeneratedBlockChunk(index, chunkX, chunkZ);
        int startX = chunkX * ChunkUtil.SIZE;
        int startZ = chunkZ * ChunkUtil.SIZE;
        int endX = startX + ChunkUtil.SIZE - 1;
        int endZ = startZ + ChunkUtil.SIZE - 1;
        for (int x = 0; x < ChunkUtil.SIZE; x++) {
            for (int z = 0; z < ChunkUtil.SIZE; z++) {
                if (environment != 0) blocks.setEnvironmentColumn(x, z, environment);
                blocks.setTint(x, z, tint);
            }
        }

        var biomeColumns = biomes == null ? null : biomes.sample(seed, startX, startZ);
        var sections = GeneratedChunk.makeSections();
        var generated = new GeneratedChunk(blocks, new GeneratedEntityChunk(), sections);
        var supports = supportRules.enabled() ? planSupports(seed, startX, startZ, endX, endZ) : null;
        if (scatter != null) {
            generateNatural(seed, generated, startX, startZ, endX, endZ, biomeColumns, supports);
        } else {
            generateLegacy(seed, generated, startX, startZ, endX, endZ, biomeColumns, supports);
        }
        renderSpillways(seed, blocks, sections, startX, startZ, endX, endZ);
        renderRescueRamps(seed, blocks, startX, startZ, endX, endZ, supports);
        renderStations(seed, blocks, startX, startZ, endX, endZ);
        renderTrails(seed, blocks, startX, startZ, endX, endZ, supports);
        renderIslandHookAnchors(seed, blocks, startX, startZ, endX, endZ, supports);
        if (supports != null) supports.render(blocks, sections);
        fillBottomWater(blocks, sections);
        if (biomeColumns != null) biomeColumns.apply(blocks);
        return generated;
    }

    private IslandSupports planSupports(int seed, int startX, int startZ, int endX, int endZ) {
        var supports = new IslandSupports(supportRules, startX, startZ);
        // A tree that crosses a chunk boundary must use the same collision decision on both sides.
        int reach = trees.nativeTrees() == null ? 2 : trees.nativeTrees().reach();
        int margin = trees.frequency() > 0 ? 2 * reach + 2 : 2;
        for (Plot plot : plots(seed, startX - margin, startZ - margin, endX + margin, endZ + margin)) {
            int x = plot.x(), z = plot.z(), y = plot.land().y(), radius = plot.land().radius();
            boolean rock = supportRules.island(seed, x, z, plot.layer());
            if (!rock && supportRules.mazeChance() == 0) continue;
            SkyMaze maze = null;
            if (mazeOnly(seed, x, z, plot.layer(), radius) || supportRules.mazeChance() > 0) {
                var arena = plotArena(seed, plot);
                maze = skyMaze(seed, plot, arena, plotWorkshop(seed, plot, arena));
                if (maze != null) supports.maze(maze);
            }
            if (rock && (maze == null || !maze.standalone())) {
                supports.island(seed, x, z, plot.layer(), y, radius);
            }
        }
        var spawn = getSpawnPoints(seed)[0].getPosition();
        supports.reserveClearance((int) Math.floor(spawn.x()), (int) Math.floor(spawn.y()), (int) Math.floor(spawn.z()), 1, 3);
        if (mobility.pad() != 0 && mobility.frequency() > 0) {
            int stationRadius = mobility.launch() ? 2 : 1;
            int headroom = mobility.launch() ? Math.max(6, (int) Math.ceil(mobility.upward())) : 6;
            for (Site site : stationsInBox(seed, startX - margin, startZ - margin, endX + margin, endZ + margin)) {
                supports.reserveClearance(site.x(), site.y(), site.z(), stationRadius, headroom);
            }
        }
        return supports;
    }

    private void generateLegacy(int seed, GeneratedChunk generated, int startX, int startZ, int endX, int endZ,
                                NativeIslandBiomes.Chunk biomeColumns, IslandSupports supports) {
        var blocks = generated.getBlockChunk();
        var sections = generated.getSections();
        int firstCellX = Math.floorDiv(startX - searchRadius(), spacing);
        int firstCellZ = Math.floorDiv(startZ - searchRadius(), spacing);
        int lastCellX = Math.floorDiv(endX + searchRadius(), spacing);
        int lastCellZ = Math.floorDiv(endZ + searchRadius(), spacing);
        var ponds = new ArrayList<Lake>();
        var mazes = new ArrayList<SkyMaze>();
        for (int layer = 0; layer < layers; layer++) {
            for (int cellX = firstCellX; cellX <= lastCellX; cellX++) {
                for (int cellZ = firstCellZ; cellZ <= lastCellZ; cellZ++) {
                    Island here = island(seed, cellX, cellZ, layer);
                    if (here == null) continue;
                    int centerX = axisCenter(seed, cellX, true);
                    int centerZ = axisCenter(seed, cellZ, false);
                    Island east = island(seed, cellX + 1, cellZ, layer);
                    Island south = island(seed, cellX, cellZ + 1, layer);
                    if (east != null) {
                        bridgeLegacy(seed, blocks, startX, startZ, centerX, centerZ,
                            axisCenter(seed, cellX + 1, true), centerZ, here, east, layer, true, supports);
                    }
                    if (south != null) {
                        bridgeLegacy(seed, blocks, startX, startZ, centerX, centerZ,
                            centerX, axisCenter(seed, cellZ + 1, false), here, south, layer, false, supports);
                    }
                    Features f = features(seed, new Plot(centerX, centerZ, layer, here, cellX, cellZ, null));
                    if (f.maze() != null) mazes.add(f.maze());
                    if (f.maze() != null && f.maze().standalone()) continue;
                    if (f.lake() != null) ponds.add(f.lake());
                    fillIsland(blocks, startX, startZ, centerX, centerZ, here, f.interior(), f.arena(), f.workshop(), f.lake(), seed, biomeColumns, supports);
                    if (f.workshop() != null) placeBench(seed, generated, startX, startZ, f.workshop());
                    if (trees.frequency() > 0) {
                        plantTrees(blocks, sections, startX, startZ, centerX, centerZ, here, seed, layer, f.arena(), f.workshop(), f.lake(), f.maze(), supports);
                    }
                }
            }
        }
        if (connectLayers && layers > 1) {
            for (int cellX = firstCellX; cellX <= lastCellX; cellX++) {
                for (int cellZ = firstCellZ; cellZ <= lastCellZ; cellZ++) {
                    connectLayers(blocks, seed, cellX, cellZ, startX, startZ, supports);
                }
            }
        }
        for (SkyMaze maze : mazes) drawMaze(seed, blocks, startX, startZ, maze, supports);
        for (Lake lake : ponds) fillLake(blocks, sections, startX, startZ, lake);
    }

    private List<Plot> plots(int seed, int minX, int minZ, int maxX, int maxZ) {
        if (scatter != null) {
            return scatter.intersecting(seed, minX, minZ, maxX, maxZ, 0).stream().map(spot ->
                new Plot(spot.x(), spot.z(), spot.layer(), new Island(spot.y(), spot.radius()), 0, 0, spot)).toList();
        }
        List<Plot> result = new ArrayList<>();
        int reach = searchRadius();
        for (int layer = 0; layer < layers; layer++) {
            for (int x = Math.floorDiv(minX - reach, spacing); x <= Math.floorDiv(maxX + reach, spacing); x++) {
                for (int z = Math.floorDiv(minZ - reach, spacing); z <= Math.floorDiv(maxZ + reach, spacing); z++) {
                    Island land = island(seed, x, z, layer);
                    if (land != null) result.add(new Plot(axisCenter(seed, x, true), axisCenter(seed, z, false),
                        layer, land, x, z, null));
                }
            }
        }
        return result;
    }

    private Features features(int seed, Plot plot) {
        var arena = plotArena(seed, plot);
        var workshop = plotWorkshop(seed, plot, arena);
        var maze = skyMaze(seed, plot, arena, workshop);
        if (maze != null && maze.standalone()) return new Features(null, null, null, null, maze);
        var interior = interiors.layout(seed, plot.x(), plot.z(), plot.land().y(), plot.land().radius(), thickness);
        Lake lake = lake(seed, plot.x(), plot.z(), plot.land(), arena, workshop);
        if (lake != null && maze != null && maze.covers(lake.x(), lake.z(), lake.radius() + 1)) lake = null;
        return new Features(arena, workshop, lake, interior, maze);
    }

    List<Site> stations(int seed, int x, int z, int range) {
        return stationsInBox(seed, x - range, z - range, x + range, z + range);
    }

    private List<Site> stationsInBox(int seed, int minX, int minZ, int maxX, int maxZ) {
        var stations = new ArrayList<Site>();
        for (Plot plot : plots(seed, minX, minZ, maxX, maxZ)) {
            long key = IslandScatter.mix(seed ^ 0x41A8E, plot.x(), plot.z(), plot.layer());
            if ((key >>> 11) * 0x1.0p-53 >= mobility.frequency() || plot.land().radius() < 8) continue;
            var features = features(seed, plot);
            if (features.maze() != null && features.maze().standalone()) continue;
            int offset = Math.max(4, plot.land().radius() / 2);
            for (int i = 0; i < 4; i++) {
                int side = Math.floorMod(key + i, 4);
                int x = plot.x() + (side == 0 ? offset : side == 1 ? -offset : 0);
                int z = plot.z() + (side == 2 ? offset : side == 3 ? -offset : 0);
                int floor = plot.land().y();
                if (floor + 6 >= ChunkUtil.HEIGHT
                    || (water != null && floor <= water.bottomLevel())
                    || (features.arena() != null && features.arena().containsColumn(x, z))
                    || (features.workshop() != null && features.workshop().zone().containsColumn(x, z))
                    || (features.lake() != null && features.lake().covers(x, z, 2))
                    || (features.maze() != null && features.maze().covers(x, z, 2))) continue;
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                    stations.add(new Site(x, floor + 1, z, SiteKind.PLAIN));
                }
                break;
            }
        }
        return stations;
    }

    private void renderStations(int seed, GeneratedBlockChunk blocks, int startX, int startZ, int endX, int endZ) {
        if (mobility.pad() == 0 || mobility.frequency() == 0) return;
        var protectedArenas = arenasIntersecting(seed, startX, startZ, endX, endZ);
        for (Site station : stationsInBox(seed, startX, startZ, endX, endZ)) {
            int x = station.x() - startX;
            int z = station.z() - startZ;
            if (blocks.getBlock(x, station.y() - 1, z) == 0) continue;
            if (protectedArenas.stream().anyMatch(a -> a.containsBlock(station.x(), station.y() - 1, station.z()))
                || anyWorkshop(seed, station.x(), station.z(), station.x(), station.z(),
                    zone -> zone.containsBlock(station.x(), station.y() - 1, station.z()))) continue;
            boolean clear = true;
            for (int y = station.y(); y < station.y() + 6; y++) clear &= blocks.getBlock(x, y, z) == 0;
            if (!clear) continue;
            blocks.setBlock(x, station.y() - 1, z, mobility.pad(), 0, 0);
        }
    }

    private void renderTrails(int seed, GeneratedBlockChunk blocks, int startX, int startZ, int endX, int endZ,
                              IslandSupports supports) {
        if (trails.sign() != 0) {
            var spawn = getSpawnPoints(seed)[0].getPosition();
            placeGuidepost(blocks, startX, startZ, (int) Math.floor(spawn.x()) + 3,
                (int) Math.floor(spawn.y()), (int) Math.floor(spawn.z()));
            anyWorkshop(seed, startX - 64, startZ - 64, endX + 64, endZ + 64, zone -> {
                int offset = zone.radius() - 1;
                placeGuidepost(blocks, startX, startZ, zone.x() + offset, zone.y() + 1, zone.z());
                return false;
            });
        }
        if (trails.chance() == 0) return;

        int reach = 2 * maxRadius + trails.gap();
        var lands = plots(seed, startX - reach, startZ - reach, endX + reach, endZ + reach);
        for (Plot from : lands) {
            long key = IslandScatter.mix(seed ^ 0xAB4E1, from.x(), from.z(), from.layer());
            if ((key >>> 11) * 0x1.0p-53 >= trails.chance()
                || mazeOnly(seed, from.x(), from.z(), from.layer(), from.land().radius())) continue;
            var nearby = plots(seed, from.x() - reach, from.z() - reach, from.x() + reach, from.z() + reach);
            var to = nearby.stream().filter(spot -> suitableShortcut(seed, from, spot))
                .min(Comparator.comparingDouble(spot -> trailGap(from, spot))).orElse(null);
            if (to != null) drawShortcut(seed, blocks, startX, startZ, from, to, supports);
        }
    }

    private void placeGuidepost(GeneratedBlockChunk blocks, int startX, int startZ, int wx, int y, int wz) {
        int x = wx - startX, z = wz - startZ;
        if (!inColumn(x, z) || y <= 0 || y + 1 >= ChunkUtil.HEIGHT) return;
        if (blocks.getBlock(x, y - 1, z) != 0 && blocks.getBlock(x, y, z) == 0 && blocks.getBlock(x, y + 1, z) == 0) {
            blocks.setBlock(x, y, z, trails.sign(), 0, 0);
        }
    }

    private boolean suitableShortcut(int seed, Plot from, Plot to) {
        if (from.layer() != to.layer() || (to.x() < from.x() || (to.x() == from.x() && to.z() <= from.z()))) return false;
        if (mazeOnly(seed, to.x(), to.z(), to.layer(), to.land().radius())) return false;
        double gap = trailGap(from, to);
        if (gap < 9 || gap > trails.gap() || Math.abs(from.land().y() - to.land().y()) > gap / 4) return false;
        if (scatter != null) {
            return scatter.gap(seed, from.spot(), to.spot()) >= 5
                && (!(connectIslands || connectLayers) || !scatter.neighbours(seed, from.spot(), connectIslands).contains(to.spot()));
        }
        return Math.abs(from.cellX() - to.cellX()) + Math.abs(from.cellZ() - to.cellZ()) > 1;
    }

    private static double trailGap(Plot from, Plot to) {
        return Math.hypot((double) to.x() - from.x(), (double) to.z() - from.z()) - from.land().radius() - to.land().radius();
    }

    private void drawShortcut(int seed, GeneratedBlockChunk blocks, int startX, int startZ, Plot from, Plot to,
                              IslandSupports supports) {
        double dx = (double) to.x() - from.x(), dz = (double) to.z() - from.z();
        double length = Math.hypot(dx, dz);
        double first = Math.max(0, from.land().radius() - 3), last = length - Math.max(0, to.land().radius() - 3);
        int stages = (int) Math.ceil((last - first) / 3.8);
        for (int i = 0; i <= stages; i++) {
            double fraction = (double) i / stages;
            double position = (first + (last - first) * fraction) / length;
            int centerX = (int) Math.round(from.x() + dx * position), centerZ = (int) Math.round(from.z() + dz * position);
            int y = (int) Math.round(from.land().y() + (to.land().y() - from.land().y()) * fraction);
            for (int ox = 0; ox < 2; ox++) for (int oz = 0; oz < 2; oz++) {
                int wx = centerX + ox, wz = centerZ + oz;
                int x = wx - startX, z = wz - startZ;
                if (!inColumn(x, z) || y + 2 >= ChunkUtil.HEIGHT || blocks.getBlock(x, y, z) != 0
                    || blocks.getBlock(x, y + 1, z) != 0 || blocks.getBlock(x, y + 2, z) != 0
                    || isProtected(seed, wx, y, wz)) continue;
                blocks.setBlock(x, y, z, bridgeBlock, 0, 0);
                if (supports != null) supports.reserve(x, z, y, y + 3);
            }
        }
    }

    private RescueRamp rescueRamp(int seed, Plot plot) {
        int rise = plot.land().y() - water.bottomLevel();
        if (rise < 1 || rise > water.rampMaxRise()) return null;
        long key = IslandScatter.mix(seed ^ 0x3DCD6, plot.x(), plot.z(), plot.layer());
        if ((key >>> 11) * 0x1.0p-53 >= water.rampChance()) return null;
        var features = features(seed, plot);
        if (features.maze() != null && features.maze().standalone()) return null;
        int radius = plot.land().radius();
        for (int side = 0; side < 4; side++) {
            int direction = Math.floorMod(key + side, 4);
            int dx = direction == 0 ? 1 : direction == 1 ? -1 : 0;
            int dz = direction == 2 ? 1 : direction == 3 ? -1 : 0;
            int edge = radius / 2;
            int limit = scatter == null ? radius + shoreline() : scatter.extent(radius);
            while (edge < limit && edge + 1 <= (scatter == null
                ? outerRadius(plot.land(), dx * (edge + 1), dz * (edge + 1), plot.x(), plot.z(), seed)
                : scatter.outline(seed, plot.x(), plot.z(), radius, dx * (edge + 1), dz * (edge + 1)))) edge++;
            int x = plot.x() + dx * edge, z = plot.z() + dz * edge;
            if ((features.arena() != null && features.arena().containsColumn(x, z))
                || (features.workshop() != null && features.workshop().zone().containsColumn(x, z))
                || (features.lake() != null && features.lake().covers(x, z, 2))
                || (features.maze() != null && features.maze().covers(x, z, 2))) continue;
            return new RescueRamp(x, plot.land().y(), z, dx, dz, rise);
        }
        return null;
    }

    private void renderRescueRamps(int seed, GeneratedBlockChunk blocks, int startX, int startZ, int endX, int endZ,
                                   IslandSupports supports) {
        if (water == null || water.bottomLevel() < 0 || water.rampChance() == 0) return;
        int reach = 2 * water.rampMaxRise() + 4;
        var zones = new ArrayList<>(arenasIntersecting(seed, startX, startZ, endX, endZ));
        anyWorkshop(seed, startX, startZ, endX, endZ, zone -> { zones.add(zone); return false; });
        for (var plot : plots(seed, startX - reach, startZ - reach, endX + reach, endZ + reach)) {
            var ramp = rescueRamp(seed, plot);
            if (ramp == null) continue;
            for (int i = 0; i <= 2 * ramp.rise() + 2; i++) {
                int y = ramp.y() - Math.min(ramp.rise(), i / 2);
                int rotation = stairs != null && i % 2 == 1 && i < 2 * ramp.rise()
                    ? stairs.rotation(ramp.dx() != 0, ramp.dx() + ramp.dz() < 0) : -1;
                for (int lane = -1; lane <= 1; lane++) {
                    int wx = ramp.x() + ramp.dx() * i + ramp.dz() * lane;
                    int wz = ramp.z() + ramp.dz() * i + ramp.dx() * lane;
                    int x = wx - startX, z = wz - startZ;
                    if (!inColumn(x, z) || y + 2 >= ChunkUtil.HEIGHT || blocks.getBlock(x, y, z) != 0
                        || blocks.getBlock(x, y + 1, z) != 0 || blocks.getBlock(x, y + 2, z) != 0) continue;
                    if (zones.stream().anyMatch(zone -> zone.containsBlock(wx, y, wz))) continue;
                    setBridgeDeck(blocks, x, y, z, rotation, supports);
                }
            }
        }
    }

    private boolean mazeOnly(int seed, int x, int z, int layer, int radius) {
        if ((x == 0 && z == 0) || radius < 10 || surface.mazeOnlyFrequency() == 0) return false;
        long id = IslandScatter.mix(seed ^ 0x8FAA1D, x, z, layer);
        return (id >>> 11) * 0x1.0p-53 < surface.mazeOnlyFrequency();
    }

    private SkyMaze skyMaze(int seed, Plot plot, Arena arena, Workshop workshop) {
        int landRadius = plot.land().radius();
        if (landRadius < 10 || (surface.mazeFrequency() == 0 && surface.mazeOnlyFrequency() == 0)) return null;
        boolean standalone = mazeOnly(seed, plot.x(), plot.z(), plot.layer(), landRadius);
        long id = IslandScatter.mix(seed ^ 0xC6A4, plot.x(), plot.z(), plot.layer());
        var random = new Random(id);
        if (!standalone && random.nextDouble() >= surface.mazeFrequency()) return null;

        int maxHalf = Math.max(6, (int) Math.floor(landRadius * (standalone ? .68 : .33)) - 2);
        int room = interiors.rooms().sample(random);
        int cell = Math.clamp(room + 1, 4, Math.min(20, maxHalf / 2 + 2));
        cell -= cell % 2;
        int cells = Math.max(1, 2 * maxHalf / cell);
        if (cells % 2 == 0) cells--;
        int height = maxY - minY + 1;
        int roofLimit = plot.layer() == layers - 1 ? ChunkUtil.HEIGHT - 3
            : Math.min(ChunkUtil.HEIGHT - 3, minY + (plot.layer() + 1) * height / layers + surface.clearance() - 4);
        var design = surface.mazeDesign();
        int parkourHeadroom = design.parkourChance() > 0 && loot != null ? 5 : 0;
        int floors = Math.min(interiors.floors().sample(random), (roofLimit - plot.land().y() - parkourHeadroom) / SkyMaze.FLOOR_HEIGHT);
        if (floors < 1) return null;
        int doorway = Math.clamp(interiors.corridors().sample(random), 1, cell - 1);
        int x = plot.x(), z = plot.z();
        if (standalone) return new SkyMaze(x, plot.land().y(), z, cell, cells, floors, doorway, id, true, surface.mazeDesign());

        int first = random.nextInt(4);
        for (int size = cells; size >= 3; size -= 2) {
            int extent = size * cell / 2 + 2;
            int offset = landRadius - (int) Math.ceil(Math.hypot(extent, extent)) - 1;
            if (offset <= extent) continue;
            for (int i = 0; i < 4; i++) {
                int direction = (first + i) % 4;
                int bx = x + (direction == 0 ? offset : direction == 1 ? -offset : 0);
                int bz = z + (direction == 2 ? offset : direction == 3 ? -offset : 0);
                var maze = new SkyMaze(bx, plot.land().y(), bz, cell, size, floors, doorway, id, false, surface.mazeDesign());
                if (Math.hypot(Math.abs(bx - x) + maze.extent(), Math.abs(bz - z) + maze.extent()) > landRadius) continue;
                if (maze.covers(x, z, 1) || maze.covers(x + 2, z + 2, 1)) continue;
                if (arena != null && maze.covers(arena.x(), arena.z(), arena.radius() + 1)) continue;
                if (workshop != null && maze.covers(workshop.zone().x(), workshop.zone().z(), workshop.zone().radius() + 1)) continue;
                if (scatter != null && !clearOfOtherIslands(seed, plot, bx, bz, maze.extent())) continue;
                return maze;
            }
        }
        return null;
    }

    private void drawMaze(int seed, GeneratedBlockChunk blocks, int startX, int startZ, SkyMaze maze, IslandSupports supports) {
        if (supports != null) supports.reserveMaze(maze, loot != null);
        maze.render(seed, blocks, startX, startZ, baseBlock, interiors.ladder(), surface.lighting(), interiors.ores(), loot);
    }

    private Arena plotArena(int seed, Plot plot) {
        if (mazeOnly(seed, plot.x(), plot.z(), plot.layer(), plot.land().radius())) return null;
        Arena arena = arena(seed, plot.x(), plot.z(), plot.land());
        return arena == null || plot.spot() == null || clearOfOtherIslands(seed, plot, arena.x(), arena.z(), arena.radius())
            ? arena : null;
    }

    private boolean clearOfOtherIslands(int seed, Plot plot, int x, int z, int radius) {
        return scatter.intersecting(seed, x - radius, z - radius, x + radius, z + radius, 0).stream()
            .noneMatch(other -> other.layer() == plot.layer() && !other.equals(plot.spot())
                && Math.hypot((double) x - other.x(), (double) z - other.z()) <= radius + scatter.extent(other.radius()));
    }

    private Workshop plotWorkshop(int seed, Plot plot, Arena arena) {
        if (benches.isEmpty() || mazeOnly(seed, plot.x(), plot.z(), plot.layer(), plot.land().radius())) return null;
        if (plot.spot() == null) return workshop(seed, plot.cellX(), plot.cellZ(), plot.layer(), plot.land(), arena);

        Workshop own = naturalWorkshop(seed, plot, arena);
        if (own == null || own.bench().distance() == 0) return own;
        Arena zone = own.zone();
        int distance = own.bench().distance();
        for (Plot other : plots(seed, zone.x() - distance, zone.z() - distance, zone.x() + distance, zone.z() + distance)) {
            if (other.spot().priority() <= plot.spot().priority()) continue;
            Workshop neighbour = naturalWorkshop(seed, other, plotArena(seed, other));
            if (neighbour != null && neighbour.bench().block() == own.bench().block()) {
                Arena a = neighbour.zone();
                double horizontal = Math.hypot((double) a.x() - zone.x(), (double) a.z() - zone.z());
                if (Math.hypot(horizontal, (double) a.y() - zone.y()) < distance) return null;
            }
        }
        return own;
    }

    private Workshop naturalWorkshop(int seed, Plot plot, Arena arena) {
        if (mazeOnly(seed, plot.x(), plot.z(), plot.layer(), plot.land().radius())) return null;
        var random = new SplittableRandom(IslandScatter.mix(seed ^ 0x71158C, plot.x(), plot.z(), plot.layer()));
        int first = random.nextInt(benches.size());
        for (int i = 0; i < benches.size(); i++) {
            var bench = benches.get((first + i) % benches.size());
            int offset = plot.land().radius() - bench.radius() - 1;
            if (offset < bench.radius() + 3 || random.nextDouble() >= bench.frequency()) continue;
            double heading = random.nextDouble(2 * Math.PI);
            for (int direction = 0; direction < 4; direction++, heading += Math.PI / 2) {
                int x = plot.x() + (int) Math.round(Math.cos(heading) * offset);
                int z = plot.z() + (int) Math.round(Math.sin(heading) * offset);
                Arena zone = new Arena(x, plot.land().y(), z, bench.radius());
                if ((arena == null || !zone.overlaps(arena)) && clearOfOtherIslands(seed, plot, x, z, bench.radius())) {
                    return new Workshop(zone, bench);
                }
            }
        }
        return null;
    }

    private Lake lake(int seed, int cx, int cz, Island land, Arena arena, Workshop workshop) {
        if (water == null || land.radius() < 11 || thickness < 7) return null;
        var random = new SplittableRandom(IslandScatter.mix(seed ^ 0x259DB2, cx, cz, land.y()));
        boolean hot = random.nextDouble() >= water.water().frequency();
        Reservoir reservoir = hot ? water.lava() : water.water();
        if (reservoir == null || (hot && random.nextDouble() >= reservoir.frequency())) return null;
        int radius = Math.clamp(land.radius() / (hot ? 7 : 5), 3, hot ? 7 : 18);
        int safety = hot ? 11 : 2;
        int distance = Math.max(radius + 3, (int) (land.radius() * .48));
        int depth = Math.min(4, Math.max(2, thickness / 5));
        double angle = random.nextDouble(2 * Math.PI);
        for (int attempt = 0; attempt < 8; attempt++, angle += Math.PI / 4) {
            int x = cx + (int) Math.round(distance * Math.cos(angle));
            int z = cz + (int) Math.round(distance * Math.sin(angle));
            var pond = new Lake(x, z, land.y(), radius, depth, reservoir);
            if (pond.covers(cx, cz, 1) || pond.covers(cx + 2, cz + 2, 1)
                || (arena != null && pond.covers(arena.x(), arena.z(), arena.radius() + safety))
                || (workshop != null && pond.covers(workshop.zone().x(), workshop.zone().z(), workshop.zone().radius() + safety))) continue;
            if (hot && (land.y() <= water.bottomLevel() + 1
                || isNearZone(seed, x, z, x, z, radius + safety))) continue;
            if (scatter != null && scatter.intersecting(seed, x - radius, z - radius, x + radius, z + radius, 0).stream()
                .anyMatch(other -> (other.x() != cx || other.z() != cz) && Math.abs(other.y() - land.y()) < thickness
                    && pond.covers(other.x(), other.z(), scatter.extent(other.radius()) + 1))) continue;
            return pond;
        }
        return null;
    }

    private void fillLake(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections, int startX, int startZ, Lake lake) {
        for (int x = Math.max(0, lake.x() - lake.radius() - startX); x <= Math.min(31, lake.x() + lake.radius() - startX); x++) {
            for (int z = Math.max(0, lake.z() - lake.radius() - startZ); z <= Math.min(31, lake.z() + lake.radius() - startZ); z++) {
                if (!lake.covers(startX + x, startZ + z, 0)) continue;
                for (int y = lake.floor(startX + x, startZ + z) + 1; y <= lake.y(); y++) {
                    if (blocks.getBlock(x, y, z) != 0) continue;
                    setLiquid(fluidSection(sections[ChunkUtil.indexSection(y)]), x, y, z, lake.reservoir());
                }
            }
        }
    }

    private void fillBottomWater(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections) {
        if (water == null || water.bottomLevel() < 0) return;
        for (int bottom = 0; bottom <= water.bottomLevel(); bottom += ChunkUtil.SIZE) {
            int top = Math.min(water.bottomLevel(), bottom + ChunkUtil.SIZE_MINUS_1);
            var fluids = fluidSection(sections[ChunkUtil.indexSection(bottom)]);
            var solids = blocks.getSection(bottom);
            for (int y = bottom; y <= top; y++) {
                for (int z = 0; z < ChunkUtil.SIZE; z++) {
                    for (int x = 0; x < ChunkUtil.SIZE; x++) {
                        if (solids == null || solids.getBlock(x, y, z) == 0) setLiquid(fluids, x, y, z, water.water());
                    }
                }
            }
        }
    }

    private void renderSpillways(int seed, GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections,
                                  int startX, int startZ, int endX, int endZ) {
        if (water == null || (water.water().fallChance() == 0 && (water.lava() == null || water.lava().fallChance() == 0))) return;
        for (var plot : plots(seed, startX - 2, startZ - 2, endX + 2, endZ + 2)) {
            long key = IslandScatter.mix(seed ^ 0x5EE40, plot.x(), plot.z(), plot.layer());
            var features = features(seed, plot);
            var pond = features.lake();
            if (pond == null || (key >>> 11) * 0x1.0p-53 >= pond.reservoir().fallChance()) continue;
            int ox = pond.x() - plot.x(), oz = pond.z() - plot.z();
            int dx = Math.abs(ox) >= Math.abs(oz) ? Integer.signum(ox) : 0;
            int dz = dx == 0 ? Integer.signum(oz) : 0;
            int length = pond.radius();
            int reach = plot.land().radius() * 2 + shoreline() + 2;
            for (; length <= reach; length++) {
                int rx = ox + dx * length, rz = oz + dz * length;
                int outline = scatter == null ? outerRadius(plot.land(), rx, rz, plot.x(), plot.z(), seed)
                    : scatter.outline(seed, plot.x(), plot.z(), plot.land().radius(), rx, rz);
                if ((double) rx * rx + (double) rz * rz > (double) outline * outline) break;
            }
            if (length > reach) continue;
            int outletX = pond.x() + dx * length, outletZ = pond.z() + dz * length;
            int minX = Math.min(outletX, pond.x()), minZ = Math.min(outletZ, pond.z());
            int maxX = Math.max(outletX, pond.x()), maxZ = Math.max(outletZ, pond.z());
            if (maxX < startX || minX > endX || maxZ < startZ || minZ > endZ) continue;
            if (isNearZone(seed, minX, minZ, maxX, maxZ, pond.reservoir() == water.lava() ? 11 : 7)) continue;
            var maze = features.maze();
            if (maze != null && maze.covers(Math.clamp(maze.x(), minX, maxX), Math.clamp(maze.z(), minZ, maxZ), 0)) continue;
            for (int i = pond.radius(); i <= length; i++) {
                int x = pond.x() + dx * i - startX, z = pond.z() + dz * i - startZ;
                if (!inColumn(x, z)) continue;
                int y = pond.y();
                if (i < length) {
                    // Lower only the natural surface, leaving structure blocks and the terrain below the spillway intact.
                    for (int cut = y; cut <= Math.min(y + 7, ChunkUtil.HEIGHT_MINUS_1); cut++) {
                        int block = blocks.getBlock(x, cut, z);
                        if (block == baseBlock || block == surfaceBlock || surface.lighting().palette().contains(block)) {
                            blocks.setBlock(x, cut, z, 0, 0, 0);
                        }
                    }
                }
                if (blocks.getBlock(x, y, z) != 0) continue;
                setLiquid(fluidSection(sections[ChunkUtil.indexSection(y)]), x, y, z, pond.reservoir());
                if (i < length) continue;
                for (int fall = y - 1; fall > Math.max(-1, water.bottomLevel()); fall--) {
                    if (blocks.getBlock(x, fall, z) != 0) break;
                    fluidSection(sections[ChunkUtil.indexSection(fall)]).setFluid(
                        x, fall & ChunkUtil.SIZE_MASK, z, pond.reservoir().flowing(), pond.reservoir().flowingLevel());
                }
            }
        }
    }

    private boolean isNearZone(int seed, int minX, int minZ, int maxX, int maxZ, int margin) {
        int x0 = minX - margin, z0 = minZ - margin, x1 = maxX + margin, z1 = maxZ + margin;
        return !arenasIntersecting(seed, x0, z0, x1, z1).isEmpty()
            || anyWorkshop(seed, x0, z0, x1, z1,
                zone -> zone.containsColumn(Math.clamp(zone.x(), x0, x1), Math.clamp(zone.z(), z0, z1)));
    }

    private static FluidSection fluidSection(Holder<ChunkStore> section) {
        var fluid = section.getComponent(FluidSection.getComponentType());
        if (fluid == null) {
            fluid = new FluidSection();
            section.addComponent(FluidSection.getComponentType(), fluid);
        }
        return fluid;
    }

    private static void setLiquid(FluidSection fluids, int x, int y, int z, Reservoir reservoir) {
        fluids.setFluid(x, y & ChunkUtil.SIZE_MASK, z, reservoir.source(), reservoir.level());
    }

    private void generateNatural(int seed, GeneratedChunk generated, int startX, int startZ, int endX, int endZ,
                                 NativeIslandBiomes.Chunk biomeColumns, IslandSupports supports) {
        var blocks = generated.getBlockChunk();
        var sections = generated.getSections();
        var lands = new ArrayList<>(plots(seed, startX, startZ, endX, endZ));
        lands.sort(Comparator.comparingInt((Plot p) -> p.land().y()).thenComparingLong(p -> p.spot().priority()));
        var features = lands.stream().map(plot -> features(seed, plot)).toList();
        for (int i = 0; i < lands.size(); i++) {
            Plot plot = lands.get(i);
            Features f = features.get(i);
            if (f.maze() != null && f.maze().standalone()) continue;
            fillIsland(blocks, startX, startZ, plot.x(), plot.z(), plot.land(), f.interior(), f.arena(), f.workshop(), f.lake(), seed, biomeColumns, supports);
        }
        for (int i = 0; i < lands.size(); i++) {
            Plot plot = lands.get(i);
            Features f = features.get(i);
            if (f.maze() != null) drawMaze(seed, blocks, startX, startZ, f.maze(), supports);
            if (f.maze() != null && f.maze().standalone()) continue;
            if (f.workshop() != null) placeBench(seed, generated, startX, startZ, f.workshop());
            if (trees.frequency() > 0) {
                plantTrees(blocks, sections, startX, startZ, plot.x(), plot.z(), plot.land(), seed, plot.layer(), f.arena(), f.workshop(), f.lake(), f.maze(), supports);
            }
        }
        if (connectLayers || connectIslands) {
            for (var spot : scatter.intersecting(seed, startX, startZ, endX, endZ, scatter.bridgeRange())) {
                for (var link : scatter.links(seed, spot, connectIslands)) {
                    drawBridge(seed, blocks, startX, startZ, link, features, supports);
                }
            }
        }
        for (Features f : features) {
            if (f.lake() != null) fillLake(blocks, sections, startX, startZ, f.lake());
        }
    }

    private void drawBridge(int seed, GeneratedBlockChunk blocks, int startX, int startZ, IslandScatter.Link link,
                            List<Features> features, IslandSupports supports) {
        var from = link.from();
        var to = link.to();
        double dx = (double) to.x() - from.x(), dz = (double) to.z() - from.z();
        double length = Math.hypot(dx, dz);
        // Extend both ends a few blocks onto the terrain, even when the chord is diagonal.
        double first = bridgeLanding(seed, from, dx, dz, length);
        double last = 1 - bridgeLanding(seed, to, dx, dz, length);
        if (last <= first) return;
        int x0 = (int) Math.round(from.x() + dx * first), z0 = (int) Math.round(from.z() + dz * first);
        int x1 = (int) Math.round(from.x() + dx * last), z1 = (int) Math.round(from.z() + dz * last);
        boolean east = Math.abs(x1 - x0) >= Math.abs(z1 - z0);
        int along0 = east ? x0 : z0, along1 = east ? x1 : z1;
        int cross0 = east ? z0 : x0, cross1 = east ? z1 : x1;
        int base = east ? startX : startZ;
        int start = Math.max(Math.min(along0, along1), base);
        int end = Math.min(Math.max(along0, along1), base + ChunkUtil.SIZE_MINUS_1);
        if (start > end || along0 == along1) return;
        int width = Math.max(1, bridgeWidth);
        boolean useAnchors = hookBridge(seed, x0, z0, from.y());
        int firstAnchor = Math.min(along0, along1) + 4;
        int lastAnchor = Math.max(along0, along1) - 4;
        for (int along = start; along <= end; along++) {
            double part = (double) (along - along0) / (along1 - along0);
            int cross = (int) Math.round(cross0 + (cross1 - cross0) * part);
            double previousPart = (double) (Math.max(Math.min(along0, along1), along - 1) - along0) / (along1 - along0);
            int prevCross = (int) Math.round(cross0 + (cross1 - cross0) * previousPart);
            int y = bridgeY(along, along0, along1, from.y(), to.y());
            int rotation = stairRotation(east, y, bridgeY(along - 1, along0, along1, from.y(), to.y()),
                bridgeY(along + 1, along0, along1, from.y(), to.y()));
            for (int lane = Math.min(prevCross, cross) - width / 2; lane < Math.max(prevCross, cross) + width - width / 2; lane++) {
                int wx = east ? along : lane, wz = east ? lane : along;
                int x = wx - startX, z = wz - startZ;
                if (!inColumn(x, z)) continue;
                boolean reserved = features.stream().anyMatch(f -> (f.arena() != null && f.arena().containsBlock(wx, y, wz))
                    || (f.workshop() != null && f.workshop().zone().containsBlock(wx, y, wz)));
                if (reserved) continue;
                int deck = blocks.getBlock(x, y, z);
                boolean preserve = features.stream().anyMatch(f -> (f.arena() != null && f.arena().containsColumn(wx, wz))
                    || (f.workshop() != null && f.workshop().zone().containsColumn(wx, wz))
                    || (f.maze() != null && f.maze().covers(wx, wz, 0))
                    || (f.lake() != null && f.lake().covers(wx, wz, 0)));
                if (!preserve && (deck == 0 || deck == baseBlock || deck == surfaceBlock)) {
                    for (int head = y + 1; head <= y + 2 && head < ChunkUtil.HEIGHT; head++) {
                        int obstacle = blocks.getBlock(x, head, z);
                        if (obstacle == baseBlock || obstacle == surfaceBlock) blocks.setBlock(x, head, z, 0, 0, 0);
                    }
                }
                if (deck == 0 || (!preserve && (deck == baseBlock || deck == surfaceBlock))) {
                    setBridgeDeck(blocks, x, y, z, rotation, supports);
                }
            }
            if (useAnchors && along >= firstAnchor && along <= lastAnchor
                && (along - firstAnchor) % anchors.spacing() == 0) {
                placeHookAnchor(seed, blocks, startX, startZ, east, along, Math.max(prevCross, cross) + width - width / 2, y);
            }
        }
    }

    private boolean hookBridge(int seed, int x, int z, int y) {
        return anchors != null && new SplittableRandom(IslandScatter.mix(seed ^ 0x82DE1, x, z, y)).nextDouble() < anchors.chance();
    }

    private void placeHookAnchor(int seed, GeneratedBlockChunk blocks, int startX, int startZ, boolean east,
                                 int along, int side, int y) {
        int wx = east ? along : side, wz = east ? side : along;
        placeHookPost(seed, blocks, startX, startZ, wx, wz, y);
    }

    private boolean placeHookPost(int seed, GeneratedBlockChunk blocks, int startX, int startZ, int wx, int wz, int y) {
        int x = wx - startX, z = wz - startZ;
        if (!inColumn(x, z) || y + 3 >= ChunkUtil.HEIGHT) return false;
        for (int height = y; height <= y + 3; height++) {
            if (blocks.getBlock(x, height, z) != 0 || isProtected(seed, wx, height, wz)) return false;
        }
        blocks.setBlock(x, y, z, bridgeBlock, 0, 0);
        blocks.setBlock(x, y + 1, z, bridgeBlock, 0, 0);
        blocks.setBlock(x, y + 2, z, bridgeBlock, 0, 0);
        blocks.setBlock(x, y + 3, z, anchors.block(), 0, 0);
        return true;
    }

    private void renderIslandHookAnchors(int seed, GeneratedBlockChunk blocks, int startX, int startZ, int endX, int endZ,
                                         IslandSupports supports) {
        if (anchors == null || anchors.islandChance() == 0) return;
        for (var plot : plots(seed, startX, startZ, endX, endZ)) {
            int radius = plot.land().radius();
            long key = IslandScatter.mix(seed ^ 0x5236C7, plot.x(), plot.z(), plot.layer());
            if (radius < 8 || (key >>> 11) * 0x1.0p-53 >= anchors.islandChance()) continue;
            var f = features(seed, plot);
            var maze = f.maze();
            boolean standalone = maze != null && maze.standalone();
            int count = Math.clamp(radius / 4, 4, 8);
            for (int n = 0; n < count; n++) {
                double angle = Math.TAU * (n + .5) / count;
                double cos = Math.cos(angle), sin = Math.sin(angle);
                int edge = standalone ? (int) Math.floor(maze.extent() / Math.max(Math.abs(cos), Math.abs(sin)))
                    : edgeDistance(seed, plot, cos, sin);
                int dx = (int) Math.round(cos * Math.max(1, edge - 1));
                int dz = (int) Math.round(sin * Math.max(1, edge - 1));
                int wx = plot.x() + dx, wz = plot.z() + dz;
                int x = wx - startX, z = wz - startZ;
                if (!inColumn(x, z) || (f.lake() != null && f.lake().covers(wx, wz, 2))) continue;
                int y = standalone ? maze.y() : surfaceHeight(plot.land(), wx, wz, dx, dz, f.arena(), f.workshop());
                if (blocks.getBlock(x, y, z) == 0 || blocks.getBlock(x, y, z) == mobility.pad()
                    || isNearZone(seed, wx, wz, wx, wz, 2)) continue;
                if (placeHookPost(seed, blocks, startX, startZ, wx, wz, y + 1) && supports != null) {
                    supports.reserve(x, z, y + 1, y + 5);
                }
            }
        }
    }

    private int edgeDistance(int seed, Plot plot, double cos, double sin) {
        int radius = plot.land().radius();
        int limit = scatter == null ? radius + shoreline() : scatter.extent(radius);
        for (int distance = limit; distance >= radius; distance--) {
            int dx = (int) Math.round(cos * distance), dz = (int) Math.round(sin * distance);
            int outline = scatter == null ? outerRadius(plot.land(), dx, dz, plot.x(), plot.z(), seed)
                : scatter.outline(seed, plot.x(), plot.z(), radius, dx, dz);
            if (Math.hypot(dx, dz) <= outline) return distance;
        }
        return radius - 1;
    }

    private double bridgeLanding(int seed, IslandScatter.Spot end, double dx, double dz, double length) {
        if (mazeOnly(seed, end.x(), end.z(), end.layer(), end.radius())) {
            var plot = new Plot(end.x(), end.z(), end.layer(), new Island(end.y(), end.radius()), 0, 0, end);
            SkyMaze maze = skyMaze(seed, plot, null, null);
            if (maze != null) return (maze.half() + 1) / Math.max(Math.abs(dx), Math.abs(dz));
        }
        return Math.max(0, end.radius() - 4) / length;
    }

    boolean isolated(int seed, Site site) {
        List<Plot> possible = plots(seed, site.x(), site.z(), site.x(), site.z());
        for (Plot plot : possible) {
            if (site.y() > plot.land().y() + 5) {
                var f = features(seed, plot);
                if (f.maze() == null || site.y() > f.maze().roof() + 1 || !f.maze().covers(site.x(), site.z(), 0)) continue;
            }
            if (site.y() < plot.land().y() - thickness) continue;
            int dx = site.x() - plot.x(), dz = site.z() - plot.z();
            int extent = scatter == null ? outerRadius(plot.land(), dx, dz, plot.x(), plot.z(), seed)
                : scatter.outline(seed, plot.x(), plot.z(), plot.land().radius(), dx, dz);
            if ((long) dx * dx + (long) dz * dz > (long) extent * extent) continue;
            if (scatter != null) {
                if (bridgedGroup(seed, plot.spot())) return false;
            } else {
                int x = plot.cellX(), z = plot.cellZ(), layer = plot.layer();
                if (island(seed, x - 1, z, layer) != null || island(seed, x + 1, z, layer) != null
                    || island(seed, x, z - 1, layer) != null || island(seed, x, z + 1, layer) != null) return false;
                if (connectLayers) {
                    for (int other = 0; other < layers; other++) {
                        if (other != layer && island(seed, x, z, other) != null) return false;
                    }
                }
            }
        }
        return true;
    }

    private record BotRoute(IslandScatter.Spot spot, IslandScatter.Spot first, double cost, double priority) {}

    record Waypoint(Vector3dc point, IslandScatter.Link link) {}

    Vector3dc botWaypoint(int seed, Vector3dc position, Vector3dc target) {
        var route = botRoute(seed, position, target, Set.of(), null);
        return route == null ? null : route.point();
    }

    Waypoint botRoute(int seed, Vector3dc position, Vector3dc target, Set<IslandScatter.Link> closed,
                      IslandScatter.Link crossing) {
        if (scatter == null || !(connectIslands || connectLayers)) return null;
        if (crossing != null && !closed.contains(crossing) && onBridge(seed, position, crossing)) {
            return bridgeWaypoint(seed, position, crossing);
        }
        var origin = closestPlot(seed, position);
        var destination = closestPlot(seed, target);
        if (origin == null || destination == null || origin.equals(destination)) return null;
        if (sharedGround(scatter, seed, origin, position, destination, target)) return null;
        var next = routeBetween(scatter, seed, connectIslands, origin, destination, closed, 48).first();
        return next == null ? null : bridgeWaypoint(seed, position, new IslandScatter.Link(origin, next));
    }

    private static BotRoute routeBetween(IslandScatter scatter, int seed, boolean connectIslands,
                                         IslandScatter.Spot origin, IslandScatter.Spot destination,
                                         Set<IslandScatter.Link> closed, int limit) {
        var queue = new java.util.PriorityQueue<>(Comparator.comparingDouble(BotRoute::priority));
        var costs = new java.util.HashMap<IslandScatter.Spot, Double>();
        costs.put(origin, 0.0);
        queue.add(new BotRoute(origin, null, 0, routeDistance(origin, destination)));
        BotRoute closest = queue.peek();
        for (int visited = 0; visited < limit && !queue.isEmpty(); visited++) {
            var route = queue.remove();
            if (route.cost() > costs.get(route.spot())) continue;
            if (routeDistance(route.spot(), destination) < routeDistance(closest.spot(), destination)) closest = route;
            if (route.spot().equals(destination)) break;
            for (var next : scatter.neighbours(seed, route.spot(), connectIslands)) {
                if (closed.contains(new IslandScatter.Link(route.spot(), next))
                    || closed.contains(new IslandScatter.Link(next, route.spot()))) continue;
                double cost = route.cost() + routeDistance(route.spot(), next);
                if (cost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) continue;
                costs.put(next, cost);
                queue.add(new BotRoute(next, route.first() == null ? next : route.first(), cost,
                    cost + routeDistance(next, destination)));
            }
        }
        return closest;
    }

    // Estimate only the extra walk forced by the island graph. The endpoints can be close to
    // the shores, so discount both offsets from the island centers. Never request terrain here.
    static double bridgeDetour(IslandScatter scatter, int seed, boolean connectIslands, Site station, Vector3dc goal) {
        if (scatter == null) return 0;
        var point = new Vector3d(station.x() + .5, station.y(), station.z() + .5);
        var start = closestPlot(scatter, seed, point);
        var end = closestPlot(scatter, seed, goal);
        if (start == null || end == null || start.equals(end)) return 0;
        var route = routeBetween(scatter, seed, connectIslands, start, end, Set.of(), 12);
        if (!route.spot().equals(end)) return 0;
        double offsets = Math.hypot(point.x - start.x() - .5, point.z - start.z() - .5)
            + Math.hypot(goal.x() - end.x() - .5, goal.z() - end.z() - .5);
        return Math.max(0, route.cost() - offsets - point.distance(goal) - Math.abs(point.y - goal.y()));
    }

    private boolean onBridge(int seed, Vector3dc position, IslandScatter.Link link) {
        var from = link.from();
        var to = link.to();
        if (scatter.merged(seed, from, to)) return false;
        double dx = (double) to.x() - from.x(), dz = (double) to.z() - from.z();
        double length = Math.hypot(dx, dz);
        double first = bridgeLanding(seed, from, dx, dz, length);
        double last = 1 - bridgeLanding(seed, to, dx, dz, length);
        if (last <= first) return false;
        double along = ((position.x() - from.x()-.5) * dx + (position.z() - from.z()-.5) * dz) / (length * length);
        double cross = Math.abs((position.x() - from.x()-.5) * dz - (position.z() - from.z()-.5) * dx) / length;
        double height = from.y() + 1 + (to.y() - from.y()) * Math.clamp((along - first) / (last - first), 0, 1);
        return along >= first - 1 / length && along < last + 2 / length && cross <= 3 && Math.abs(position.y() - height) < 2.5;
    }

    private Waypoint bridgeWaypoint(int seed, Vector3dc position, IslandScatter.Link link) {
        var origin = link.from();
        var next = link.to();
        if (scatter.merged(seed, origin, next)) return new Waypoint(new Vector3d(next.x() + .5, next.y() + 1, next.z() + .5), link);
        double dx = (double) next.x() - origin.x(), dz = (double) next.z() - origin.z();
        double length = Math.hypot(dx, dz);
        double first = bridgeLanding(seed, origin, dx, dz, length);
        double last = 1 - bridgeLanding(seed, next, dx, dz, length);
        if (last <= first) return null;
        double along = ((position.x() - origin.x()) * dx + (position.z() - origin.z()) * dz) / (length * length);
        double cross = Math.abs((position.x() - origin.x()) * dz - (position.z() - origin.z()) * dx) / length;
        double landing = first + (last - first) * Math.clamp((along - first) / (last - first), 0, 1);
        double deckY = origin.y() + 1 + (next.y() - origin.y()) * (landing - first) / (last - first);
        if (along < first - 3 / length || cross > 4 || Math.abs(position.y() - deckY) > 4) {
            return new Waypoint(new Vector3d(origin.x() + dx * first + .5, origin.y() + 1, origin.z() + dz * first + .5), link);
        }
        double step = Math.min(Math.min(1, last + 4 / length), Math.max(first, along) + 10 / length);
        return new Waypoint(new Vector3d(origin.x() + dx * step + .5,
            origin.y() + 1 + (next.y() - origin.y()) * (Math.min(last, step) - first) / (last - first),
            origin.z() + dz * step + .5), link);
    }

    private IslandScatter.Spot closestPlot(int seed, Vector3dc position) {
        return closestPlot(scatter, seed, position);
    }

    static boolean sharedGround(IslandScatter scatter, int seed, IslandScatter.Spot from, Vector3dc position,
                                IslandScatter.Spot to, Vector3dc goal) {
        // Both ends can already lie on a single disk in a group of merged islands.
        return scatter.merged(seed, from, to) && (insidePlot(from, goal) || insidePlot(to, position));
    }

    private static boolean insidePlot(IslandScatter.Spot plot, Vector3dc position) {
        return Math.abs(position.y() - plot.y() - 1) <= 3
            && Math.hypot(position.x() - plot.x() - .5, position.z() - plot.z() - .5) < plot.radius();
    }

    static IslandScatter.Spot closestPlot(IslandScatter scatter, int seed, Vector3dc position) {
        int x = (int) Math.floor(position.x()), z = (int) Math.floor(position.z());
        return scatter.intersecting(seed, x - 32, z - 32, x + 32, z + 32, 0).stream()
            .min(Comparator.comparingDouble((IslandScatter.Spot spot) ->
                Math.max(0, Math.hypot(position.x() - spot.x(), position.z() - spot.z()) - spot.radius())
                    + Math.abs(position.y() - (spot.y() + 1)) * 2)
                // The next waypoint is the center of a merged plot. At that center it
                // must become the origin even if an earlier plot overlaps the same block.
                .thenComparingDouble(spot -> position.distanceSquared(spot.x() + .5, spot.y() + 1, spot.z() + .5)))
            .orElse(null);
    }

    private static double routeDistance(IslandScatter.Spot a, IslandScatter.Spot b) {
        return Math.hypot(a.x() - (double) b.x(), a.z() - (double) b.z()) + Math.abs(a.y() - b.y());
    }

    private boolean bridgedGroup(int seed, IslandScatter.Spot origin) {
        var pending = new ArrayDeque<IslandScatter.Spot>();
        var seen = new HashSet<IslandScatter.Spot>();
        pending.add(origin);
        seen.add(origin);
        while (!pending.isEmpty()) {
            var from = pending.removeFirst();
            for (var to : scatter.neighbours(seed, from, connectIslands)) {
                if (!scatter.merged(seed, from, to)) return true;
                if (seen.add(to)) pending.addLast(to);
            }
        }
        return false;
    }

    private Island island(int seed, int cellX, int cellZ, int layer) {
        long key = (long) cellX * 0x9E3779B97F4A7C15L ^ (long) cellZ * 0xC2B2AE3D27D4EB4FL
            ^ (long) layer * 0x165667B19E3779F9L ^ seed;
        SplittableRandom random = new SplittableRandom(key);
        boolean spawn = cellX == 0 && cellZ == 0 && layer == 0;
        if (random.nextDouble() >= frequency && !spawn && !keepConnection(seed, cellX, cellZ, layer)) return null;
        int heights = maxY - minY + 1;
        int low = minY + layer * heights / layers;
        int high = minY + (layer + 1) * heights / layers - 1;
        if (layer > 0) {
            int overhead = trees.nativeTrees() == null ? 0 : trees.nativeTrees().height();
            low += thickness + Math.max(trees.frequency() > 0 || !benches.isEmpty() ? 9 : 3, overhead + 1)
                + (shape > 0 ? 3 : 0);
        }
        int center = (low + high) / 2;
        int spread = Math.min((high - low) / 2, (spacing - 2 * maxRadius - 4) / 2);
        if (shape == 0) return new Island(center + random.nextInt(-spread, spread + 1), random.nextInt(minRadius, maxRadius + 1));

        int gap = spacing - 2 * (maxRadius + shoreline() + centerOffset()) - 4;
        int amplitude = Math.min((high - low) / 2, 3 * gap);
        double phase = new SplittableRandom(seed ^ (layer * 271L)).nextDouble(2 * Math.PI);
        double drift = (Math.sin(cellX / 5.0 + phase) + Math.cos(cellZ / 5.0 - phase)) / 2;
        int variation = Math.min((high - low) / 2 - amplitude, gap / 5);
        return new Island(center + (int) Math.round(drift * amplitude) + random.nextInt(-variation, variation + 1),
            random.nextInt(minRadius, maxRadius + 1));
    }

    private boolean keepConnection(int seed, int x, int z, int layer) {
        if (!connectIslands || frequency == 0) return false;
        int grid = (int) Math.round(Math.clamp(4 / frequency, 5, 18));
        int column = Math.floorMod(x, grid);
        if (column == 0 || Math.floorMod(z, grid) == 0) return true;
        // Connect candidates to the nearest column of the backbone without crossing the void.
        int step = column <= grid / 2 ? 1 : -1;
        int end = step > 0 ? grid / 2 : grid / 2 + 1;
        for (int offset = column + step; step > 0 ? offset <= end : offset >= end; offset += step) {
            int distantX = x + offset - column;
            long key = (long) distantX * 0x9E3779B97F4A7C15L ^ (long) z * 0xC2B2AE3D27D4EB4FL
                ^ (long) layer * 0x165667B19E3779F9L ^ seed;
            if (new SplittableRandom(key).nextDouble() < frequency) return true;
        }
        return false;
    }

    private int shoreline() {
        return (int) Math.min(Math.ceil(6 * shape), (spacing - 2 * maxRadius - 8) / 4);
    }

    private int centerOffset() {
        return (int) Math.floor(shape * (spacing - 2 * (maxRadius + shoreline()) - 8) / 2);
    }

    private int searchRadius() {
        return maxRadius + shoreline() + centerOffset();
    }

    private int axisCenter(int seed, int cell, boolean east) {
        int offset = centerOffset();
        if (offset == 0 || cell == 0) return cell * spacing;
        long salt = east ? 0x64D4E17961AE1F5BL : 0x27A8DADEEBD15143L;
        return cell * spacing + new SplittableRandom(seed ^ salt * cell).nextInt(-offset, offset + 1);
    }

    private int outerRadius(Island island, int dx, int dz, int centerX, int centerZ, int seed) {
        int extra = shoreline();
        if (extra == 0) return island.radius();
        double theta = Math.atan2(dz, dx);
        double phase = (seed * 0.007 + centerX * 0.037 + centerZ * 0.021) % (2 * Math.PI);
        double lobes = 0.5 + 0.29 * Math.sin(3 * theta + phase) + 0.21 * Math.cos(5 * theta - phase);
        return island.radius() + (int) Math.round(lobes * Math.min(extra, Math.max(1, island.radius() / 4)));
    }

    private int surfaceHeight(Island island, int x, int z, int dx, int dz, Arena arena, Workshop workshop) {
        if (Math.abs(dx) <= bridgeWidth + 2 || Math.abs(dz) <= bridgeWidth + 2
            || dx * dx + dz * dz >= (island.radius() - 3) * (island.radius() - 3)
            || (arena != null && arena.containsColumn(x, z))
            || (workshop != null && workshop.zone().containsColumn(x, z))) return island.y();
        return island.y() + (int) Math.round(3 * shape * Math.max(0, Math.sin(x * 0.28) * Math.cos(z * 0.24)))
            + rockHeight(x, z, island.y());
    }

    private int rockHeight(int x, int z, int y) {
        if (surface.rockFrequency() == 0) return 0;
        int step = 8;
        long key = IslandScatter.mix(0x19AD5 ^ y, Math.floorDiv(x, step), Math.floorDiv(z, step), 0);
        if ((key >>> 11) * 0x1.0p-53 >= surface.rockFrequency()) return 0;
        int localX = Math.floorMod(x, step) - 2 - Math.floorMod(key >>> 8, 4);
        int localZ = Math.floorMod(z, step) - 2 - Math.floorMod(key >>> 13, 4);
        int radius = 1 + Math.floorMod(key >>> 18, 3);
        int distance = localX * localX + localZ * localZ;
        return distance > radius * radius ? 0 : 1 + Math.round(3f * (1f - (float) distance / (radius * radius)));
    }

    private static boolean lightAt(int x, int z, int level, int spacing) {
        if (spacing == 0) return false;
        long key = IslandScatter.mix(0xA4CD2 ^ level, Math.floorDiv(x, spacing), Math.floorDiv(z, spacing), 0);
        return Math.floorMod(x, spacing) == Math.floorMod(key, spacing)
            && Math.floorMod(z, spacing) == Math.floorMod(key >>> 12, spacing);
    }

    private Arena arena(int seed, int centerX, int centerZ, Island island) {
        if (arenas.frequency() == 0) return null;
        long key = seed ^ (long) centerX * 0xA0761D6478BD642FL ^ (long) centerZ * 0xE7037ED1A0B428DBL
            ^ (long) island.y() * 0x8EBC6AF09C88C6E3L;
        Random random = new Random(key);
        if (random.nextDouble() >= arenas.frequency()) return null;
        int requestedRadius = arenas.radius().sample(random);
        if (random.nextDouble() < arenas.underground()) {
            var interior = interiors.layout(seed, centerX, centerZ, island.y(), island.radius(), thickness);
            if (interior != null) {
                int floor = interior.arenaFloor(requestedRadius, thickness, random);
                if (floor < 0) return new Arena(centerX, island.y() + floor, centerZ, requestedRadius);
            }
        }
        int limit = (island.radius() - 3) / 2;
        if (limit < arenas.radius().min()) return null;
        int radius = Math.min(limit, requestedRadius);
        int offset = Math.min(island.radius() - radius, radius + 3);
        return switch (random.nextInt(4)) {
            case 0 -> new Arena(centerX + offset, island.y(), centerZ, radius);
            case 1 -> new Arena(centerX - offset, island.y(), centerZ, radius);
            case 2 -> new Arena(centerX, island.y(), centerZ + offset, radius);
            default -> new Arena(centerX, island.y(), centerZ - offset, radius);
        };
    }

    List<String> preview(int seed, com.hypixel.hytale.server.core.universe.PlayerRef viewer) {
        List<String> lines = new ArrayList<>();
        int[][] counts = new int[7][7];
        int occupied = 0, arenaCount = 0, benchCount = 0, lakeCount = 0, mazeCount = 0, standaloneCount = 0;
        int supportedIslands = 0, supportedMazes = 0;
        int low = maxY, high = minY;
        int half = spacing / 2;
        for (Plot plot : plots(seed, -3 * spacing - half, -3 * spacing - half, 4 * spacing - half - 1, 4 * spacing - half - 1)) {
            int x = Math.floorDiv(plot.x() + half, spacing) + 3;
            int z = Math.floorDiv(plot.z() + half, spacing) + 3;
            if (x < 0 || z < 0 || x >= 7 || z >= 7) continue;
            counts[z][x]++;
            occupied++;
            low = Math.min(low, plot.land().y());
            high = Math.max(high, plot.land().y());
            Features f = features(seed, plot);
            if (f.arena() != null) arenaCount++;
            if (f.workshop() != null) benchCount++;
            if (f.lake() != null) lakeCount++;
            if (f.maze() != null && f.maze().standalone()) standaloneCount++;
            else if (f.maze() != null) mazeCount++;
            if (f.maze() != null && supportRules.maze(f.maze().seed())) supportedMazes++;
            if ((f.maze() == null || !f.maze().standalone()) && supportRules.island(seed, plot.x(), plot.z(), plot.layer())) {
                supportedIslands++;
            }
        }
        for (int[] countsInRow : counts) {
            var row = new StringBuilder();
            for (int count : countsInRow) row.append(count == 0 ? "·" : count).append("    ");
            lines.add(row.toString().stripTrailing());
        }
        lines.add(L10n.text(viewer, "pvp.terrain.preview.land", occupied, arenaCount, benchCount, lakeCount));
        lines.add(L10n.text(viewer, "pvp.terrain.preview.mazes", mazeCount, standaloneCount, low, high));
        lines.add(L10n.text(viewer, "pvp.terrain.preview.supports", supportedIslands, supportedMazes));
        return lines;
    }

    enum SiteKind { ARENA, WORKSHOP, PLAIN, INTERIOR }
    record IslandKey(int x, int z, int layer) {}
    record Site(int x, int y, int z, SiteKind kind, IslandKey island) {
        Site(int x, int y, int z, SiteKind kind) {
            this(x, y, z, kind, null);
        }
    }

    record Shaft(int x, int z, int top, int bottom, int firstFloor, int outside) {
        Shaft(int x, int z, int top, int bottom) {
            this(x, z, top, bottom, top - IslandInterior.FIRST_FLOOR_DEPTH + 1, top + 1);
        }

        boolean needsExit(double y) {
            return y >= bottom - 1 && y <= top + 2 && Math.abs(y - outside) > 2;
        }
    }

    List<Shaft> botShafts(int seed, Vector3dc position) {
        int x = (int) Math.floor(position.x()), z = (int) Math.floor(position.z());
        var result = new ArrayList<Shaft>();
        for (var plot : plots(seed, x - 30, z - 30, x + 30, z + 30)) {
            var features = features(seed, plot);
            var maze = features.maze();
            if (maze != null && maze.covers(x, z, 5) && position.y() >= maze.y() - 2 && position.y() <= maze.roof() + 3) {
                maze.addShafts(result);
            }
            var interior = features.interior();
            if (interior == null || Math.abs(position.y() - plot.land().y()) > thickness + 3) continue;
            result.add(new Shaft(plot.x() + IslandInterior.SHAFT_X, plot.z() + IslandInterior.SHAFT_Z,
                plot.land().y(), plot.land().y() + interior.shaftBottom()));
        }
        return result;
    }

    List<Site> starterSites(int seed, Vector3dc position) {
        if (starter == null) return List.of();
        int x = (int) Math.floor(position.x()), z = (int) Math.floor(position.z());
        var sites = new ArrayList<Site>();
        for (var plot : plots(seed, x - 80, z - 80, x + 80, z + 80)) {
            var features = features(seed, plot);
            var maze = features.maze();
            if (maze != null && maze.standalone()) continue;
            var land = plot.land();
            for (int wx = plot.x() - land.radius(); wx <= plot.x() + land.radius(); wx++) {
                int dx = wx - plot.x();
                if (Math.floorMod(wx, 5) != 1 || Math.abs(dx) <= bridgeWidth) continue;
                for (int wz = plot.z() - land.radius(); wz <= plot.z() + land.radius(); wz++) {
                    int dz = wz - plot.z();
                    if (Math.floorMod(wz, 5) != 1 || Math.abs(dz) <= bridgeWidth
                        || dx * dx + dz * dz >= land.radius() * land.radius()
                        || (maze != null && maze.covers(wx, wz, 1))
                        || (features.arena() != null && features.arena().containsColumn(wx, wz))
                        || (features.workshop() != null && features.workshop().zone().containsColumn(wx, wz))
                        || (features.lake() != null && features.lake().covers(wx, wz, 0))) continue;
                    if (Math.floorMod(Math.floorDiv(wx, 5) + Math.floorDiv(wz, 5), 4) != 0) continue;
                    int y = surfaceHeight(land, wx, wz, dx, dz, features.arena(), features.workshop());
                    if (starterDecoration(seed, wx, wz, y) == starter.cache()) {
                        var site = new Site(wx, y + 1, wz, SiteKind.PLAIN);
                        if (IslandSpawns.distanceSquared(site, position) <= 80 * 80) sites.add(site);
                    }
                }
            }
        }
        sites.sort(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, position)));
        return sites;
    }

    List<Site> prospectingSites(int seed, Vector3dc position, boolean preferMaze, boolean needPot) {
        int x = (int) Math.floor(position.x()), z = (int) Math.floor(position.z());
        var sites = new ArrayList<Site>();
        var mazeSites = new HashSet<Site>();
        int range = needPot ? 150 : 104;
        for (var plot : plots(seed, x - range, z - range, x + range, z + range)) {
            var features = features(seed, plot);
            var maze = features.maze();
            if (maze != null) {
                int first = sites.size();
                int inside = Math.max(1, maze.half() - 1);
                for (int side : new int[] {-inside, inside}) {
                    sites.add(new Site(maze.x() + side, maze.y() + 1, maze.z(), SiteKind.INTERIOR));
                    sites.add(new Site(maze.x(), maze.y() + 1, maze.z() + side, SiteKind.INTERIOR));
                }
                if (maze.covers(x, z, 12)) {
                    var island = new IslandKey(plot.x(), plot.z(), plot.layer());
                    maze.addSpawns(sites, island, x - 14, z - 14, x + 14, z + 14);
                }
                if (preferMaze) mazeSites.addAll(sites.subList(first, sites.size()));
            }
            var interior = features.interior();
            if (interior == null) continue;
            int floor = (int) Math.floor(position.y()) - plot.land().y();
            int shaftX = plot.x() + IslandInterior.SHAFT_X, shaftZ = plot.z() + IslandInterior.SHAFT_Z;
            double shaftDistance = position.distanceSquared(shaftX, plot.land().y(), shaftZ);
            if (shaftDistance > 13 * 13 && floor > 0) {
                sites.add(new Site(shaftX - 1, plot.land().y() + 1, shaftZ, SiteKind.PLAIN));
                continue;
            }
            for (int depth = -IslandInterior.FIRST_FLOOR_DEPTH + 1; depth >= interior.shaftBottom(); depth -= IslandInterior.FLOOR_STEP) {
                if (floor <= 0 && Math.abs(floor - depth) > IslandInterior.FLOOR_STEP + 1) continue;
                if (Math.abs(floor - depth) <= 1) {
                    addSideRooms(sites, interior, plot.x(), plot.land().y(), plot.z(), x, depth, z, thickness);
                }
                for (int offset : new int[] {-16, -12, -8, -4, 4, 8, 12, 16}) {
                    if (interior.open(offset, depth, 0, thickness))
                        sites.add(new Site(plot.x() + offset, plot.land().y() + depth, plot.z(), SiteKind.INTERIOR));
                    if (interior.open(0, depth, offset, thickness))
                        sites.add(new Site(plot.x(), plot.land().y() + depth, plot.z() + offset, SiteKind.INTERIOR));
                }
            }
        }
        sites.removeIf(site -> IslandSpawns.distanceSquared(site, position) > (needPot && mazeSites.contains(site) ? 150 * 150 : 108 * 108));
        sites.sort(Comparator.comparing((Site site) -> needPot && !mazeSites.contains(site))
            .thenComparingDouble(site -> BotSearch.prospectCost(site, position, mazeSites.contains(site))));
        return sites;
    }

    // Follow the four corridors of the current room. The layout describes the floor plan,
    // never the ore or loot contents. The caller still checks the actual standing position.
    static void addSideRooms(List<Site> sites, IslandInterior.Layout interior, int cx, int surface, int cz,
                             int x, int depth, int z, int thickness) {
        if (!interior.open(x - cx, depth, z - cz, thickness)) return;
        int step = interior.spacing();
        int roomX = Math.floorDiv(x - cx + step / 2, step) * step;
        int roomZ = Math.floorDiv(z - cz + step / 2, step) * step;
        for (int i = 0; i < 4; i++) {
            int dx = i == 0 ? step : i == 1 ? -step : 0;
            int dz = i == 2 ? step : i == 3 ? -step : 0;
            int nextX = roomX + dx, nextZ = roomZ + dz;
            if (!interior.open(roomX + dx / 2, depth, roomZ + dz / 2, thickness)
                || !interior.open(nextX, depth, nextZ, thickness)) continue;
            sites.add(new Site(cx + nextX, surface + depth, cz + nextZ, SiteKind.INTERIOR));
        }
    }

    List<Site> spawnSites(int seed, double x, double z, int range) {
        List<Site> result = new ArrayList<>();
        int bx0 = (int) Math.floor(x), bz0 = (int) Math.floor(z);
        for (Plot plot : plots(seed, bx0 - range, bz0 - range, bx0 + range, bz0 + range)) {
            int cx = plot.x(), cz = plot.z();
            var island = new IslandKey(cx, cz, plot.layer());
            Island land = plot.land();
            Features features = features(seed, plot);
            if (features.maze() != null) {
                features.maze().addSpawns(result, island, bx0 - range, bz0 - range, bx0 + range, bz0 + range);
                if (features.maze().standalone()) continue;
            }
            Arena arena = features.arena();
            Workshop workshop = features.workshop();
            var interior = features.interior();
            if (arena != null) addZoneSites(result, arena, SiteKind.ARENA, island);
            if (workshop != null) addZoneSites(result, workshop.zone(), SiteKind.WORKSHOP, island);
            int radius = land.radius() - 2;
            int step = Math.max(3, radius / 12);
            for (int dx = -radius; dx <= radius; dx += step) {
                for (int dz = -radius; dz <= radius; dz += step) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    int bx = cx + dx, bz = cz + dz;
                    if (Math.abs(bx - x) > range || Math.abs(bz - z) > range) continue;
                    boolean onArena = arena != null && arena.y() == land.y() && arena.containsColumn(bx, bz);
                    if (!onArena && (workshop == null || !workshop.zone().containsColumn(bx, bz))
                        && (features.lake() == null || !features.lake().covers(bx, bz, 0))
                        && (features.maze() == null || !features.maze().covers(bx, bz, 0))) {
                        int height = surfaceHeight(land, bx, bz, dx, dz, arena, workshop);
                        result.add(new Site(bx, height + 1, bz, SiteKind.PLAIN, island));
                    }
                    if (interior == null) continue;
                    for (int y = -3; y >= interior.shaftBottom(); y -= 5) {
                        if (interior.open(dx, y, dz, thickness)
                            && (arena == null || !arena.containsBlock(bx, land.y() + y, bz))) {
                            result.add(new Site(bx, land.y() + y, bz, SiteKind.INTERIOR, island));
                        }
                    }
                }
            }
        }
        return result;
    }

    private static void addZoneSites(List<Site> sites, Arena zone, SiteKind kind, IslandKey island) {
        int edge = zone.radius() - 1;
        for (int dx = -edge; dx <= edge; dx += 2) {
            for (int dz = -edge; dz <= edge; dz += 2) {
                if (dx * dx + dz * dz <= edge * edge) {
                    sites.add(new Site(zone.x() + dx, zone.y() + 1, zone.z() + dz, kind, island));
                }
            }
        }
    }

    List<Arena> arenasInChunk(int seed, int chunkX, int chunkZ) {
        int startX = chunkX * ChunkUtil.SIZE;
        int startZ = chunkZ * ChunkUtil.SIZE;
        return arenasIntersecting(seed, startX, startZ, startX + ChunkUtil.SIZE_MINUS_1, startZ + ChunkUtil.SIZE_MINUS_1);
    }

    boolean isProtected(int seed, int x, int y, int z) {
        return arenasIntersecting(seed, x, z, x, z).stream().anyMatch(a -> a.containsBlock(x, y, z))
            || anyWorkshop(seed, x, z, x, z, a -> a.containsBlock(x, y, z));
    }

    boolean isInWorkshop(int seed, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        return anyWorkshop(seed, bx, bz, bx, bz, a -> a.containsPosition(x, y, z));
    }

    List<Arena> workshopsCenteredInChunk(int seed, int chunkX, int chunkZ) {
        int x = chunkX * ChunkUtil.SIZE;
        int z = chunkZ * ChunkUtil.SIZE;
        List<Arena> locations = new ArrayList<>();
        anyWorkshop(seed, x, z, x + ChunkUtil.SIZE_MINUS_1, z + ChunkUtil.SIZE_MINUS_1, area -> {
            if ((area.x() >> ChunkUtil.BITS) == chunkX && (area.z() >> ChunkUtil.BITS) == chunkZ) locations.add(area);
            return false;
        });
        return locations;
    }

    // Resolve distant map landmarks in one pass through the plots. This never loads chunks.
    record WorkshopHint(Arena site, String bench, int tier) {}

    private static int workshopTierIndex(int seed, Workshop workshop) {
        var zone = workshop.zone();
        return Math.floorMod(IslandScatter.mix(seed ^ 0x9437A2, zone.x(), zone.z(), zone.y()), workshop.bench().tiers().size());
    }

    List<WorkshopHint> workshopHints(int seed, Vector3dc origin, int range) {
        int x = (int) Math.floor(origin.x()), z = (int) Math.floor(origin.z());
        var hints = new ArrayList<WorkshopHint>();
        for (var plot : plots(seed, x - range, z - range, x + range, z + range)) {
            var workshop = plotWorkshop(seed, plot, plotArena(seed, plot));
            if (workshop == null) continue;
            var a = workshop.zone();
            if (origin.distanceSquared(a.x(), a.y(), a.z()) > (double) range * range) continue;
            var bench = BlockType.getAssetMap().getAsset(workshop.bench().block()).getBench();
            if (bench != null) hints.add(new WorkshopHint(a, bench.getId(),
                workshop.bench().minTier() + workshopTierIndex(seed, workshop)));
        }
        hints.sort(Comparator.comparingDouble(h -> origin.distanceSquared(h.site.x(), h.site.y(), h.site.z())));
        return hints;
    }

    int workshopBlock(int seed, Arena location) {
        int x = location.x(), z = location.z();
        for (Plot plot : plots(seed, x, z, x, z)) {
            Workshop workshop = plotWorkshop(seed, plot, plotArena(seed, plot));
            if (workshop != null && workshop.zone().equals(location)) return workshop.bench().block();
        }
        return -1;
    }

    private boolean anyWorkshop(int seed, int startX, int startZ, int endX, int endZ, Predicate<Arena> contains) {
        if (benches.isEmpty()) return false;
        for (Plot plot : plots(seed, startX, startZ, endX, endZ)) {
            Workshop workshop = plotWorkshop(seed, plot, plotArena(seed, plot));
            if (workshop != null && contains.test(workshop.zone())) return true;
        }
        return false;
    }

    private Workshop workshop(int seed, int cellX, int cellZ, int layer, Island island, Arena arena) {
        int centerX = axisCenter(seed, cellX, true);
        int centerZ = axisCenter(seed, cellZ, false);
        for (WorkshopConfig.Bench bench : benches) {
            int offset = island.radius() - bench.radius();
            if (offset < bench.radius() + 3) continue;

            int grid = Math.max(1, (int) Math.ceilDiv((long) bench.distance() + 2L * searchRadius(), spacing));
            Random rule = new Random(seed ^ ((long) bench.id().hashCode() * 0xA0761D6478BD642FL));
            int phaseX = rule.nextInt(grid);
            int phaseZ = rule.nextInt(grid);
            if (Math.floorMod(cellX, grid) != phaseX || Math.floorMod(cellZ, grid) != phaseZ) continue;
            Random random = new Random(rule.nextLong() ^ ((long) cellX * 0x9E3779B97F4A7C15L)
                ^ ((long) cellZ * 0xC2B2AE3D27D4EB4FL));
            if (random.nextInt(layers) != layer || random.nextDouble() >= bench.frequency()) continue;

            int first = random.nextInt(4);
            for (int choice = 0; choice < 4; choice++) {
                int direction = (first + choice) % 4;
                int x = centerX + (direction == 0 ? offset : direction == 1 ? -offset : 0);
                int z = centerZ + (direction == 2 ? offset : direction == 3 ? -offset : 0);
                Arena zone = new Arena(x, island.y(), z, bench.radius());
                if (arena != null && zone.overlaps(arena)) continue;
                boolean overlapsOtherArena = false;
                for (int other = 0; other < layers; other++) {
                    if (other == layer) continue;
                    Island otherIsland = island(seed, cellX, cellZ, other);
                    Arena otherArena = otherIsland == null ? null : arena(seed, centerX, centerZ, otherIsland);
                    if (otherArena != null && zone.overlaps(otherArena)) {
                        overlapsOtherArena = true;
                        break;
                    }
                }
                if (!overlapsOtherArena) return new Workshop(zone, bench);
            }
        }
        return null;
    }

    private void placeBench(int seed, GeneratedChunk generated, int startX, int startZ, Workshop workshop) {
        Arena zone = workshop.zone();
        var bench = workshop.bench();
        int tierIndex = workshopTierIndex(seed, workshop);
        int tier = bench.minTier() + tierIndex;
        placeWorkshopPart(generated, startX, startZ, zone, bench.tiers().get(tierIndex), tier,
            tier > 1 || !bench.companions().isEmpty());
        for (var part : bench.companions()) {
            placeWorkshopPart(generated, startX, startZ, zone, part, 1, part.augmentLevel() > 0);
        }
    }

    private static void placeWorkshopPart(GeneratedChunk generated, int startX, int startZ, Arena zone,
                                          WorkshopConfig.Part part, int tier, boolean needsState) {
        var prototype = part.base().getBlockEntity();
        int block = BlockType.getAssetMap().getIndex(part.type().getId());
        for (var cell : part.cells()) {
            int x = zone.x() - startX + part.dx() + cell.x;
            int y = zone.y() + 1 + cell.y;
            int z = zone.z() - startZ + part.dz() + cell.z;
            if (!inColumn(x, z)) continue;
            generated.getBlockChunk().setBlock(x, y, z, block, 0, FillerBlockUtil.pack(cell.x, cell.y, cell.z));
            if ((cell.x | cell.y | cell.z) != 0 || !needsState) continue;
            var holder = prototype == null ? ChunkStore.REGISTRY.newHolder() : prototype.clone();
            if (tier > 1) holder.ensureAndGetComponent(BenchBlock.getComponentType()).setTierLevel(tier);
            if (part.augmentLevel() > 0) {
                holder.ensureAndGetComponent(AugmentBlock.getComponentType()).setCurrentLevel(part.augmentLevel());
            }
            generated.setState(x, y, z, holder);
        }
    }

    private List<Arena> arenasIntersecting(int seed, int startX, int startZ, int endX, int endZ) {
        if (arenas.frequency() == 0) return List.of();
        List<Arena> result = new ArrayList<>();
        for (Plot plot : plots(seed, startX, startZ, endX, endZ)) {
            Arena arena = plotArena(seed, plot);
            if (arena != null && arena.containsColumn(Math.clamp(arena.x(), startX, endX),
                Math.clamp(arena.z(), startZ, endZ))) result.add(arena);
        }
        return result;
    }

    private void fillIsland(GeneratedBlockChunk blocks, int startX, int startZ, int centerX, int centerZ,
                            Island island, IslandInterior.Layout interior, Arena arena, Workshop workshop, Lake lake, int seed,
                            NativeIslandBiomes.Chunk biomeColumns, IslandSupports supports) {
        int radius = island.radius();
        int extent = scatter == null ? radius + shoreline() : scatter.extent(radius);
        int radiusSquared = radius * radius;
        if (supports != null) {
            if (arena != null && arena.y() == island.y()) supports.reserveZone(arena, Math.max(3, arena.radius()));
            if (workshop != null) supports.reserveZone(workshop.zone(), Math.max(3, workshop.bench().height() + 2));
        }
        for (int x = Math.max(0, centerX - extent - startX); x <= Math.min(ChunkUtil.SIZE_MINUS_1, centerX + extent - startX); x++) {
            int dx = startX + x - centerX;
            for (int z = Math.max(0, centerZ - extent - startZ); z <= Math.min(ChunkUtil.SIZE_MINUS_1, centerZ + extent - startZ); z++) {
                int dz = startZ + z - centerZ;
                int distanceSquared = dx * dx + dz * dz;
                int contour = scatter == null ? outerRadius(island, dx, dz, centerX, centerZ, seed)
                    : scatter.outline(seed, centerX, centerZ, radius, dx, dz);
                if (distanceSquared > contour * contour) continue;
                int wx = startX + x;
                int wz = startZ + z;
                var lighting = surface.lighting();
                int lightSpacing = lighting.spacing(seed, wx, wz);
                boolean underwater = lake != null && lake.covers(wx, wz, 0);
                int topY = underwater ? lake.floor(wx, wz) : surfaceHeight(island, wx, wz, dx, dz, arena, workshop);
                boolean protectedColumn = (arena != null && arena.containsColumn(wx, wz))
                    || (workshop != null && workshop.zone().containsColumn(wx, wz));

                int depth = (int) Math.round(thickness * (1 - (double) distanceSquared
                    / (scatter == null ? radiusSquared : (double) contour * contour)));
                if (underwater) depth = Math.max(depth, island.y() - topY + 2);
                if (shape > 0 && !protectedColumn && Math.abs(dx) > 3 && Math.abs(dz) > 3) {
                    depth += (int) Math.round(3 * shape * (1 + Math.sin(wx * .35) * Math.cos(wz * .31))
                        * Math.max(0, 1 - (double) distanceSquared / radiusSquared));
                }
                depth = Math.clamp(depth, 0, island.y() + 1);
                int bottomY = island.y() - depth + 1;
                if (supports != null) {
                    int capY = underwater ? lake.y() : topY;
                    if (interior != null && interior.nearShaft(dx, dz)) capY += 3;
                    supports.reserve(x, z, Math.min(bottomY, topY), capY);
                }
                boolean shaft = interior != null && interior.isShaft(dx, dz);
                boolean arenaColumn = arena != null && arena.containsColumn(startX + x, startZ + z);
                for (int y = bottomY; y < Math.min(island.y(), topY); y++) {
                    int relativeY = y - island.y();
                    if (shaft && relativeY >= interior.shaftBottom()) {
                        blocks.setBlock(x, y, z, interior.ladder(), 0, 0);
                    } else if (arenaColumn && y >= arena.y() && y <= arena.y() + 3) {
                        if (y == arena.y()) blocks.setBlock(x, y, z, arenas.block(), 0, 0);
                    } else if (interior == null || !interior.open(dx, relativeY, dz, thickness)) {
                        int block = interior == null ? baseBlock
                            : interior.solidBlock(baseBlock, startX + x, y, startZ + z, dx, relativeY, dz);
                        if (lightSpacing > 0 && interior != null && !protectedColumn
                            && interior.open(dx, relativeY + 1, dz, thickness)
                            && (lightAt(wx, wz, y, lightSpacing) || (dx == -2 && dz == -2))) block = lighting.block(seed, wx, y, wz);
                        blocks.setBlock(x, y, z, block, 0, 0);
                    } else if (!protectedColumn && !shaft && y > 0
                        && !interior.open(dx, relativeY - 1, dz, thickness)) {
                        int prop = undergroundProp(interior, dx, relativeY, dz);
                        if (prop != 0) blocks.setBlock(x, y, z, prop, 0, 0);
                    }
                }
                for (int y = island.y(); y < topY; y++) blocks.setBlock(x, y, z, baseBlock, 0, 0);
                int cap = shaft ? interior.ladder() : surfaceBlock;
                if (!underwater && !protectedColumn && !shaft) {
                    if (biomeColumns != null) cap = biomeColumns.surface(x, topY, z, cap);
                    if (topY > island.y() && rockHeight(wx, wz, island.y()) > 0) cap = baseBlock;
                    if (lightAt(wx, wz, island.y(), lightSpacing) || (lightSpacing > 0 && dx == 3 && dz == 3)) {
                        cap = lighting.block(seed, wx, topY, wz);
                    }
                }
                if (!shaft && arenaColumn && arena.y() == island.y()) {
                    cap = arenas.block();
                }
                if (workshop != null && workshop.zone().containsColumn(startX + x, startZ + z)) {
                    cap = workshop.bench().floor();
                }
                blocks.setBlock(x, topY, z, cap, 0, 0);
                if (surface.fruitBush() != 0 && !underwater && !protectedColumn && !shaft
                    && Math.abs(dx) > bridgeWidth && Math.abs(dz) > bridgeWidth
                    && Math.floorMod(wx, 5) == 3 && Math.floorMod(wz, 5) == 3
                    && new SplittableRandom(IslandScatter.mix(seed, wx, wz, topY)).nextDouble() < surface.fruitBushFrequency()) {
                    placeDecoration(blocks, x, topY + 1, z, surface.fruitBush(), supports, wx, wz);
                }
                if (starter != null && !underwater && !protectedColumn && !shaft && distanceSquared < radiusSquared
                    && Math.abs(dx) > bridgeWidth && Math.abs(dz) > bridgeWidth
                    && Math.floorMod(wx, 5) == 1 && Math.floorMod(wz, 5) == 1) {
                    int prop = starterDecoration(seed, wx, wz, topY);
                    if (prop != 0) placeDecoration(blocks, x, topY + 1, z, prop, supports, wx, wz);
                }
            }
        }
    }

    private int starterDecoration(int seed, int x, int z, int y) {
        var random = new SplittableRandom(seed ^ x * 0xCB24D0A5L ^ z * 0x812CBF53L ^ (long) y);
        if (random.nextDouble() >= starter.frequency()) return 0;
        return switch (Math.floorMod(Math.floorDiv(x, 5) + Math.floorDiv(z, 5), 4)) {
            case 0 -> starter.cache();
            case 1 -> starter.rubble();
            default -> starter.bush();
        };
    }

    private static void placeDecoration(GeneratedBlockChunk blocks, int x, int y, int z, int block,
                                        IslandSupports supports, int worldX, int worldZ) {
        if (supports == null || !supports.obstructsDecoration(worldX, y, worldZ, 0, 1)) {
            blocks.setBlock(x, y, z, block, 0, 0);
        }
    }

    private int undergroundProp(IslandInterior.Layout room, int x, int y, int z) {
        // A second room corner gives every generated interior an independent chance to supply tools.
        if (starter != null && x == -2 && z == 2
            && new SplittableRandom(room.seed() ^ y * 0x596D13L).nextDouble() < starter.frequency()) {
            return starter.cache();
        }
        // Leave the axes, ladder landing and narrow corridors free.
        if (Math.abs(x) < 2 || Math.abs(z) < 2 || Math.floorMod(x, 5) != 3 || Math.floorMod(z, 5) != 3
            || !room.open(x - 1, y, z, thickness) || !room.open(x, y, z - 1, thickness)) return 0;
        SplittableRandom random = new SplittableRandom(room.seed() ^ x * 0x6A812A3L ^ z * 0x145B36FL ^ y * 0x596D13L);
        if (loot != null && !room.cave() && random.nextDouble() < loot.frequency()) return loot.potFor(random.nextLong());
        return starter != null && random.nextDouble() < starter.frequency() ? starter.cache() : 0;
    }

    private void plantTrees(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections, int startX, int startZ, int centerX, int centerZ,
                            Island island, int seed, int layer, Arena arena, Workshop workshop, Lake lake, SkyMaze maze,
                            IslandSupports supports) {
        int reach = trees.nativeTrees() == null ? 2 : trees.nativeTrees().reach();
        int margin = island.radius() - 3;
        int step = trees.spacing();
        int firstX = Math.ceilDiv(Math.max(-margin, startX - centerX - reach) - step / 2, step);
        int firstZ = Math.ceilDiv(Math.max(-margin, startZ - centerZ - reach) - step / 2, step);
        int lastX = Math.floorDiv(Math.min(margin, startX + ChunkUtil.SIZE_MINUS_1 + reach - centerX) - step / 2, step);
        int lastZ = Math.floorDiv(Math.min(margin, startZ + ChunkUtil.SIZE_MINUS_1 + reach - centerZ) - step / 2, step);
        for (int gridX = firstX; gridX <= lastX; gridX++) {
            int dx = gridX * step + step / 2;
            for (int gridZ = firstZ; gridZ <= lastZ; gridZ++) {
                int dz = gridZ * step + step / 2;
                if (dx * dx + dz * dz > margin * margin
                    || Math.abs(dx) <= bridgeWidth / 2 + reach || Math.abs(dz) <= bridgeWidth / 2 + reach) continue;
                int x = centerX + dx;
                int z = centerZ + dz;
                if (arena != null && arena.y() == island.y() && Math.hypot((double) x - arena.x(), (double) z - arena.z()) <= arena.radius() + reach) continue;
                if (workshop != null && Math.hypot((double) x - workshop.zone().x(), (double) z - workshop.zone().z()) <= workshop.zone().radius() + reach) continue;
                if ((lake != null && lake.covers(x, z, reach)) || (maze != null && maze.covers(x, z, reach))) continue;
                long key = seed ^ (long) x * 0x7F4A7C159E3779B9L ^ (long) z * 0x85EBCA87C2B2AE3DL ^ layer;
                SplittableRandom random = new SplittableRandom(key);
                if (random.nextDouble() < trees.frequency()) {
                    int baseY = surfaceHeight(island, x, z, dx, dz, arena, workshop) + 1;
                    if (trees.nativeTrees() == null) {
                        int height = random.nextInt(4, 7);
                        if (supports == null || !supports.obstructsDecoration(x, baseY, z, 2, height + 2)) {
                            tree(blocks, sections, x - startX, baseY, z - startZ, height);
                        }
                    } else {
                        var prefab = trees.nativeTrees().select(random);
                        if (supports == null || !supports.obstructsDecoration(x, baseY, z, prefab.reach(), prefab.height())) {
                            prefab.place(blocks, sections, x - startX, baseY, z - startZ);
                        }
                    }
                }
            }
        }
    }

    private void tree(GeneratedBlockChunk blocks, Holder<ChunkStore>[] sections, int x, int baseY, int z, int height) {
        for (int dy = height - 2; dy <= height + 1; dy++) {
            int radius = dy == height + 1 ? 1 : 2;
            for (int leafX = Math.max(0, x - radius); leafX <= Math.min(ChunkUtil.SIZE_MINUS_1, x + radius); leafX++) {
                for (int leafZ = Math.max(0, z - radius); leafZ <= Math.min(ChunkUtil.SIZE_MINUS_1, z + radius); leafZ++) {
                    if (Math.abs(leafX - x) + Math.abs(leafZ - z) <= radius + 1) {
                        blocks.setBlock(leafX, baseY + dy, leafZ, trees.leaves(), 0, 0);
                        int support = Math.abs(leafX - x) + Math.abs(leafZ - z) + Math.max(0, dy - height + 1);
                        BlockPhysics.setSupportValue(
                            sections[ChunkUtil.indexSection(baseY + dy)], leafX, baseY + dy, leafZ, support);
                    }
                }
            }
        }
        if (x >= 0 && x < ChunkUtil.SIZE && z >= 0 && z < ChunkUtil.SIZE) {
            for (int dy = 0; dy < height; dy++) {
                blocks.setBlock(x, baseY + dy, z, trees.trunk(), 0, 0);
                BlockPhysics.setSupportValue(
                    sections[ChunkUtil.indexSection(baseY + dy)], x, baseY + dy, z, dy);
            }
        }
    }

    private void connectLayers(GeneratedBlockChunk blocks, int seed, int cellX, int cellZ, int startX, int startZ,
                               IslandSupports supports) {
        int x = axisCenter(seed, cellX, true) - 2 - startX;
        int z = axisCenter(seed, cellZ, false) - 2 - startZ;
        boolean ladderInChunk = inColumn(x, z);
        boolean supportInChunk = inColumn(x, z + 1);
        boolean clearanceInChunk = supports != null && x >= -1 && x <= ChunkUtil.SIZE && z >= -1 && z <= ChunkUtil.SIZE;
        if (!ladderInChunk && !supportInChunk && !clearanceInChunk) return;

        Island lower = null;
        for (int layer = 0; layer < layers; layer++) {
            Island upper = island(seed, cellX, cellZ, layer);
            if (upper == null) continue;
            if (lower != null) {
                if (clearanceInChunk) {
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        if (inColumn(x + dx, z + dz)) supports.reserve(x + dx, z + dz, lower.y() + 1, upper.y() + 3);
                    }
                }
                for (int y = lower.y() + 1; y <= upper.y() + 1; y++) {
                    if (ladderInChunk) blocks.setBlock(x, y, z, interiors.ladder(), 0, 0);
                    if (supportInChunk) blocks.setBlock(x, y, z + 1, bridgeBlock, 0, 0);
                }
            }
            lower = upper;
        }
    }

    private static boolean inColumn(int x, int z) {
        return x >= 0 && x < ChunkUtil.SIZE && z >= 0 && z < ChunkUtil.SIZE;
    }

    private void bridgeLegacy(int seed, GeneratedBlockChunk blocks, int startX, int startZ,
                              int x, int z, int toX, int toZ, Island from, Island to, int layer, boolean east,
                              IslandSupports supports) {
        if (mazeOnly(seed, x, z, layer, from.radius()) || mazeOnly(seed, toX, toZ, layer, to.radius())) {
            var a = new IslandScatter.Spot(x, from.y(), z, layer, from.radius(), 0);
            var b = new IslandScatter.Spot(toX, to.y(), toZ, layer, to.radius(), 0);
            drawBridge(seed, blocks, startX, startZ, new IslandScatter.Link(a, b), List.of(), supports);
        } else {
            bridge(seed, blocks, startX, startZ, east ? x : z, east ? z : x, east ? toX : toZ, from, to, east, supports);
        }
    }

    private void bridge(int seed, GeneratedBlockChunk blocks, int startX, int startZ,
                        int axis, int cross, int destination, Island from, Island to, boolean east, IslandSupports supports) {
        int axisStart = east ? startX : startZ;
        int crossStart = east ? startZ : startX;
        int halfWidth = bridgeWidth / 2;
        int first = axis + from.radius() - halfWidth;
        int last = destination - to.radius() + halfWidth;
        boolean useAnchors = hookBridge(seed, east ? axis : cross, east ? cross : axis, from.y());
        for (int along = Math.max(first, axisStart); along <= Math.min(last, axisStart + ChunkUtil.SIZE_MINUS_1); along++) {
            int flatStart = axis + from.radius();
            int flatEnd = destination - to.radius();
            int y = bridgeY(along, flatStart, flatEnd, from.y(), to.y());
            int rotation = stairRotation(east, y, bridgeY(along - 1, flatStart, flatEnd, from.y(), to.y()),
                bridgeY(along + 1, flatStart, flatEnd, from.y(), to.y()));
            int localAlong = along - axisStart;
            for (int offset = -halfWidth; offset < bridgeWidth - halfWidth; offset++) {
                int localCross = cross + offset - crossStart;
                if (localCross < 0 || localCross >= ChunkUtil.SIZE) continue;
                setBridgeDeck(blocks, east ? localAlong : localCross, y, east ? localCross : localAlong, rotation, supports);
            }
            if (useAnchors && along >= first + 4 && along <= last - 4 && (along - first - 4) % anchors.spacing() == 0) {
                placeHookAnchor(seed, blocks, startX, startZ, east, along, cross + bridgeWidth - halfWidth, y);
            }
        }
    }
    private static int bridgeY(int along, int start, int end, int fromY, int toY) {
        double part = Math.clamp((double) (along - start) / (end - start), 0, 1);
        return (int) Math.round(fromY + (toY - fromY) * part);
    }

    private int stairRotation(boolean xAxis, int y, int previousY, int nextY) {
        if (stairs == null) return -1;
        if (previousY == y - 1) return stairs.rotation(xAxis, true);
        if (nextY == y - 1) return stairs.rotation(xAxis, false);
        return -1;
    }

    private void setBridgeDeck(GeneratedBlockChunk blocks, int x, int y, int z, int rotation, IslandSupports supports) {
        if (rotation < 0) blocks.setBlock(x, y, z, bridgeBlock, 0, 0);
        else blocks.setBlock(x, y, z, stairs.block(), rotation, 0);
        if (supports != null) supports.reserve(x, z, y, y + 3);
    }

}
