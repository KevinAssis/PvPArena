package dev.pvparena.world;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.ChunkPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import dev.pvparena.PvPArenaPlugin;

public final class ArenaCatalog implements Resource<EntityStore> {
    public static final BuilderCodec<ArenaCatalog> CODEC = BuilderCodec.builder(ArenaCatalog.class, ArenaCatalog::new)
        .append(new KeyedCodec<>("Arenas", ArrayCodec.ofBuilderCodec(Arena.CODEC, Arena[]::new)),
            (catalog, arenas) -> catalog.arenas.addAll(List.of(arenas)),
            catalog -> catalog.arenas.toArray(Arena[]::new)).add()
        .append(new KeyedCodec<>("Workshops", ArrayCodec.ofBuilderCodec(Arena.CODEC, Arena[]::new)),
            (catalog, workshops) -> catalog.workshops.addAll(List.of(workshops)),
            catalog -> catalog.workshops.toArray(Arena[]::new)).add()
        .build();

    private final Set<Arena> arenas = new LinkedHashSet<>();
    private final Set<Arena> workshops = new LinkedHashSet<>();

    public static void onChunkLoad(ChunkPreLoadProcessEvent event) {
        var world = event.getWorld();
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) return;
        if (IslandTerrainReset.isRunning(world) && !event.isNewlyGenerated()) return;
        var chunk = event.getChunk();
        int seed = (int) world.getWorldConfig().getSeed();
        List<Arena> locations = generator.arenasInChunk(seed, chunk.getX(), chunk.getZ());
        List<Arena> workshopLocations = generator.workshopsCenteredInChunk(seed, chunk.getX(), chunk.getZ());
        if (locations.isEmpty() && workshopLocations.isEmpty()) return;

        world.execute(() -> {
            if (world.getChunkStore().getGenerator() == generator) {
                ArenaCatalog catalog = world.getEntityStore().getStore().getResource(PvPArenaPlugin.instance.arenaCatalogType);
                catalog.arenas.addAll(locations);
                catalog.workshops.addAll(workshopLocations);
            }
        });
    }

    public static void includeSavedChunks(World world) throws IOException {
        var chunks = world.getChunkStore();
        if (!(chunks.getGenerator() instanceof IslandWorldGenerator generator)) return;

        // Chunks explorados antes de existir o catálogo também entram na corrida.
        var indexes = new LongOpenHashSet(chunks.getLoader().getIndexes());
        indexes.addAll(chunks.getSaver().getIndexes());
        var store = world.getEntityStore().getStore();
        ArenaCatalog catalog = store.getResource(PvPArenaPlugin.instance.arenaCatalogType);
        int seed = (int) world.getWorldConfig().getSeed();
        for (long index : indexes) {
            int x = ChunkUtil.xOfChunkIndex(index);
            int z = ChunkUtil.zOfChunkIndex(index);
            catalog.arenas.addAll(generator.arenasInChunk(seed, x, z));
            catalog.workshops.addAll(generator.workshopsCenteredInChunk(seed, x, z));
        }
    }

    public List<Arena> locations() {
        return List.copyOf(arenas);
    }

    List<Arena> workshops() {
        return List.copyOf(workshops);
    }

    void clear() {
        arenas.clear();
        workshops.clear();
    }

    @Override
    public ArenaCatalog clone() {
        ArenaCatalog clone = new ArenaCatalog();
        for (Arena arena : arenas) {
            clone.arenas.add(new Arena(arena.x(), arena.y(), arena.z(), arena.radius()));
        }
        for (Arena workshop : workshops) {
            clone.workshops.add(new Arena(workshop.x(), workshop.y(), workshop.z(), workshop.radius()));
        }
        return clone;
    }
}
