package dev.pvparena.world;

import java.util.List;
import java.util.function.Supplier;

import org.joml.Vector3i;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.hytalegenerator.assets.ThreadBridge;
import com.hypixel.hytale.builtin.hytalegenerator.assets.worldstructures.WorldStructureAsset;
import com.hypixel.hytale.builtin.hytalegenerator.biome.Biome;
import com.hypixel.hytale.builtin.hytalegenerator.environmentproviders.EnvironmentProvider;
import com.hypixel.hytale.builtin.hytalegenerator.material.MaterialCache;
import com.hypixel.hytale.builtin.hytalegenerator.materialproviders.MaterialProvider;
import com.hypixel.hytale.builtin.hytalegenerator.rng.SeedBox;
import com.hypixel.hytale.builtin.hytalegenerator.tintproviders.TintProvider;
import com.hypixel.hytale.builtin.hytalegenerator.workerindexer.WorkerIndexer;
import com.hypixel.hytale.builtin.hytalegenerator.worldstructure.WorldStructure;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

public final class NativeIslandBiomes {
    private final WorldStructureAsset asset;
    private final boolean useSurface;
    // Native graphs can cache values per worker. Calls for this generator share a serialized worker.
    private final WorkerIndexer.Id worker = WorkerIndexer.Id.newUnique();
    private WorldStructure structure;
    private int structureSeed;

    private NativeIslandBiomes(WorldStructureAsset asset, boolean useSurface) {
        this.asset = asset;
        this.useSurface = useSurface;
    }

    static NativeIslandBiomes resolve(String id, boolean useSurface) throws WorldGenLoadException {
        if (id.isBlank()) return null;
        var asset = withAssets(() -> {
            var store = AssetRegistry.getAssetStore(WorldStructureAsset.class);
            return store == null ? null : store.getAssetMap().getAsset(id.strip());
        });
        if (asset == null) throw new WorldGenLoadException("PvPIslands: WorldStructure desconhecida: " + id);
        return new NativeIslandBiomes(asset, useSurface);
    }

    public static List<String> available() {
        return withAssets(() -> {
            var store = AssetRegistry.getAssetStore(WorldStructureAsset.class);
            return store == null ? List.of() : List.copyOf(store.getAssetMap().getAssetMap().keySet());
        });
    }

    String id() { return asset.getId(); }

    private WorldStructure structure(int seed) {
        if (structure == null || structureSeed != seed) {
            var next = asset.build(new WorldStructureAsset.Argument(new MaterialCache(), new SeedBox(seed), worker, new ThreadBridge()));
            if (next == WorldStructure.DEFAULT_INSTANCE) {
                throw new IllegalStateException("O Hytale não conseguiu montar a WorldStructure " + asset.getId());
            }
            structure = next;
            structureSeed = seed;
        }
        return structure;
    }

    void validate(int seed, int height) throws WorldGenLoadException {
        try {
            var chunk = sample(seed, 0, 0);
            chunk.surface(0, height, 0, 0);
            chunk.apply(new GeneratedBlockChunk(0, 0, 0));
        } catch (RuntimeException failure) {
            throw new WorldGenLoadException("PvPIslands: falha ao preparar a WorldStructure " + asset.getId(), failure);
        }
    }

    synchronized Chunk sample(int seed, int startX, int startZ) {
        var layout = structure(seed);
        var columns = new Biome[ChunkUtil.SIZE * ChunkUtil.SIZE];
        for (int x = 0; x < ChunkUtil.SIZE; x++) for (int z = 0; z < ChunkUtil.SIZE; z++) {
            int biome = layout.getBiomeMap().apply(startX + x, startZ + z, worker);
            columns[x * ChunkUtil.SIZE + z] = layout.getBiomeRegistry().getObject(biome);
        }
        return new Chunk(startX, startZ, columns);
    }

    final class Chunk {
        private final int startX;
        private final int startZ;
        private final Biome[] columns;

        Chunk(int startX, int startZ, Biome[] columns) {
            this.startX = startX;
            this.startZ = startZ;
            this.columns = columns;
        }

        int surface(int x, int y, int z, int fallback) {
            if (!useSurface) return fallback;
            var biome = columns[x * ChunkUtil.SIZE + z];
            if (biome == null) return fallback;
            var context = new MaterialProvider.Context(new Vector3i(startX + x, y, startZ + z),
                1, 0, 0, 1, 0, point -> point.y <= y ? 1 : -1, -1, null, null);
            synchronized (NativeIslandBiomes.this) {
                var material = biome.getMaterialProvider().evaluate(context);
                if (material == null || material.solid() == null) return fallback;
                var solid = material.solid();
                if (solid.blockId <= 0 || solid.filler != 0 || solid.rotation != 0 || solid.holder != null) return fallback;
                var block = BlockType.getAssetMap().getAsset(solid.blockId);
                if (block == null || block.getMaterial() != BlockMaterial.Solid || block.getBlockEntity() != null) return fallback;
                var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
                return boxes != null && boxes.get(0).containsPosition(.5, .99, .5) ? solid.blockId : fallback;
            }
        }

        void apply(GeneratedBlockChunk blocks) {
            var point = new Vector3i();
            var environment = new EnvironmentProvider.Context(point);
            var tint = new TintProvider.Context(point, -1, worker);
            synchronized (NativeIslandBiomes.this) {
                for (int x = 0; x < ChunkUtil.SIZE; x++) for (int z = 0; z < ChunkUtil.SIZE; z++) {
                    var biome = columns[x * ChunkUtil.SIZE + z];
                    if (biome == null) continue;
                    point.set(startX + x, Math.max(0, blocks.getHeight(x, z)), startZ + z);
                    int env = biome.getEnvironmentProvider().evaluate(environment);
                    if (env >= 0 && Environment.getAssetMap().getAsset(env) != null) blocks.setEnvironmentColumn(x, z, env);
                    var color = biome.getTintProvider().evaluate(tint);
                    if (color.hasValue) blocks.setTint(x, z, color.tint);
                }
            }
        }
    }

    private static <T> T withAssets(Supplier<T> read) {
        var lock = AssetRegistry.ASSET_LOCK.readLock();
        lock.lock();
        try {
            return read.get();
        } finally {
            lock.unlock();
        }
    }
}
