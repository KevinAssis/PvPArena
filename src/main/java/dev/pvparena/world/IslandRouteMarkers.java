package dev.pvparena.world;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;

import org.joml.Vector3d;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarkerIconSize;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;

import dev.pvparena.state.ArenaRace;
import dev.pvparena.PvPArenaPlugin;

public final class IslandRouteMarkers implements WorldMapManager.MarkerProvider {
    private static final long REFRESH = TimeUnit.SECONDS.toNanos(3);
    private static final int LANDMARK_RANGE = 512;
    private final Map<Player, Snapshot> cache = new WeakHashMap<>();
    private volatile Options savedOptions;

    record Options(boolean arenas, boolean workshops) {}

    public IslandRouteMarkers(World world) {
        savedOptions = TerrainSettings.landmarkOptions(world);
    }

    void setOptions(Options options) {
        savedOptions = options;
    }

    private Options options(IslandWorldGenerator islands) {
        var current = savedOptions;
        return current == null ? islands.landmarks() : current;
    }

    private record Landmarks(IslandWorldGenerator islands, Options options, List<MapMarker> arenas,
                             List<MapMarker> workshops, MapMarker active) {}

    private static final class Snapshot {
        private long nextScan;
        // Cache only generated candidates. Recheck live blocks and safety every scan.
        private IslandWorldGenerator generator;
        private int originX, originZ, originSeed;
        private List<IslandWorldGenerator.Site> candidates;

        List<IslandWorldGenerator.Site> sites(IslandWorldGenerator islands, int seed, int x, int z) {
            if (!MatchNetwork.enabled()) return islands.stations(seed, x, z, 192);
            if (generator != islands || originSeed != seed || candidates == null
                || Math.abs(x - originX) > 32 || Math.abs(z - originZ) > 32) {
                candidates = islands.stations(seed, x, z, 224);
                generator = islands;
                originX = x;
                originZ = z;
                originSeed = seed;
            }
            return candidates.stream().filter(site -> Math.abs(site.x() - x) <= 192
                && Math.abs(site.z() - z) <= 192).toList();
        }
        private volatile List<MapMarker> stations = List.of();
        private volatile Landmarks landmarks;
    }

    @Override
    public synchronized void update(World world, Player player, MarkersCollector collector) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
            || IslandTerrainReset.isRunning(world)) return;
        var options = options(islands);
        if (!islands.mobility().mapMarkers() && !options.arenas() && !options.workshops()) return;

        var snapshot = cache.computeIfAbsent(player, ignored -> new Snapshot());
        long now = System.nanoTime();
        if (snapshot.nextScan == 0 || now - snapshot.nextScan >= 0) {
            snapshot.nextScan = now + REFRESH;
            var viewer = player.getPlayerRef();
            if (viewer != null) {
                var position = new Vector3d(viewer.getTransform().getPosition());
                world.execute(() -> scan(world, islands, options, position, snapshot));
            }
        }
        var landmarks = snapshot.landmarks;
        if (landmarks == null || landmarks.islands() != islands || !landmarks.options().equals(options)) return;
        if (islands.mobility().mapMarkers()) snapshot.stations.forEach(collector::add);
        landmarks.arenas().forEach(collector::add);
        landmarks.workshops().forEach(collector::add);
        if (landmarks.active() != null) collector.addIgnoreViewDistance(landmarks.active());
    }

    private static void scan(World world, IslandWorldGenerator islands, Options options, Vector3d position, Snapshot snapshot) {
        if (world.getChunkStore().getGenerator() != islands || IslandTerrainReset.isRunning(world)) {
            snapshot.stations = List.of();
            snapshot.landmarks = null;
            return;
        }
        var pad = islands.mobility().pad();
        if (islands.mobility().mapMarkers() && pad != 0 && position.isFinite()) {
            int seed = (int) world.getWorldConfig().getSeed();
            snapshot.stations = snapshot.sites(islands, seed, (int) Math.floor(position.x()), (int) Math.floor(position.z()))
                .stream().distinct().filter(site -> IslandMobility.present(world, site, pad) && IslandSpawns.safe(world, site))
                .sorted(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, position)))
                .limit(12).map(site -> new MapMarkerBuilder(
                    "pvp-station-" + site.x() + "-" + site.y() + "-" + site.z(),
                    "Warp.png", new Transform(site.x() + .5, site.y(), site.z() + .5))
                    .withName(Message.translation("server.pvp.stationMarker").param("height", site.y())).build()).toList();
        } else {
            snapshot.stations = List.of();
        }
        var store = world.getEntityStore().getStore();
        var race = ArenaRace.get(store);
        var catalog = store.getResource(PvPArenaPlugin.instance.arenaCatalogType);
        var center = race.center();
        boolean showActive = islands.mobility().mapMarkers() || options.arenas();
        var active = !showActive || center == null ? null : new MapMarkerBuilder("pvp-current-arena",
            "Coordinate.png", new Transform(center)).withIconSize(MapMarkerIconSize.Major)
            .withName(Message.translation("server.pvp.arenaMarker")).build();
        var activeArena = race.activeArena();
        List<MapMarker> arenas = options.arenas() ? nearby(catalog.locations(), position).stream()
            .filter(location -> !location.equals(activeArena))
            .map(location -> marker("arena", "Coordinate.png", location,
                Message.translation("server.pvp.discoveredArena").param("height", location.y() + 1))).toList() : List.of();
        List<MapMarker> workshops = options.workshops() ? nearby(catalog.workshops(), position).stream()
            .map(location -> workshopMarker(world, islands, location))
            .filter(java.util.Objects::nonNull).toList() : List.of();
        snapshot.landmarks = new Landmarks(islands, options, arenas, workshops, active);
    }

    private static List<Arena> nearby(List<Arena> locations, Vector3d position) {
        return locations.stream().filter(location -> distance(location, position) <= LANDMARK_RANGE * LANDMARK_RANGE)
            .sorted(Comparator.comparingDouble(location -> distance(location, position))).limit(24).toList();
    }

    private static double distance(Arena location, Vector3d position) {
        double dx = location.x() + .5 - position.x(), dz = location.z() + .5 - position.z();
        return dx * dx + dz * dz;
    }

    private static MapMarker workshopMarker(World world, IslandWorldGenerator islands, Arena location) {
        int x = location.x(), y = location.y() + 1, z = location.z();
        if (y < 0 || y >= ChunkUtil.HEIGHT) return null;
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        int blockId;
        if (section != null && section.isValid()) {
            var blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
            blockId = blocks == null ? 0 : blocks.get(x, y, z);
        } else {
            blockId = islands.workshopBlock((int) world.getWorldConfig().getSeed(), location);
        }
        var block = BlockType.getAssetMap().getAsset(blockId);
        if (block == null || !WorkshopConfig.isWorkshop(block)) return null;
        var item = block.getItem();
        var name = item == null ? Message.raw(block.getId()) : item.getTranslationMessage();
        return marker("workshop", "Home.png", location,
            Message.translation("server.pvp.workshopMarker").param("bench", name).param("height", y));
    }

    private static MapMarker marker(String kind, String icon, Arena location, Message label) {
        String id = "pvp-" + kind + "-" + location.x() + "-" + location.y() + "-" + location.z();
        return new MapMarkerBuilder(id, icon, new Transform(location.x() + .5, location.y() + 1, location.z() + .5))
            .withName(label).build();
    }
}
