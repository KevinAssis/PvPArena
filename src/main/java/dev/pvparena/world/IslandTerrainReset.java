package dev.pvparena.world;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapLoadException;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.GameManager;

public final class IslandTerrainReset {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Set<World> RESETTING = ConcurrentHashMap.newKeySet();
    public static final String INSTANCE = "PvP_Ilhas";
    public static final String PERMISSION = "killnerdado.pvp.resetworld";

    private IslandTerrainReset() {}

    public static boolean supports(World world) {
        return isIslandInstanceName(world.getName())
            && world.getWorldConfig().getWorldGenProvider() instanceof IslandWorldProvider;
    }

    public static boolean isIslandInstanceName(String name) {
        return name.startsWith("instance-" + INSTANCE + "-");
    }

    public static boolean isRunning(World world) {
        return RESETTING.contains(world);
    }

    private static Path incompleteMarker(World world) {
        return world.getSavePath().resolve("PvPTerrain.resetting");
    }

    public static boolean needsReset(World world) {
        return supports(world) && Files.isRegularFile(incompleteMarker(world));
    }

    public static void start(World world) {
        start(world, false);
    }

    public static void start(World world, boolean startMatch) {
        if (!supports(world) || IslandSpawns.isStarting(world) || GameManager.getConfig(world.getEntityStore().getStore()).iniciado()
            || !RESETTING.add(world)) {
            world.sendMessage(Message.raw("O terreno só pode ser regerado nas ilhas, entre partidas e sem outro reset em curso."));
            return;
        }

        world.sendMessage(Message.raw("Preparando a chegada. O restante do terreno será gerado conforme for explorado."));
        CompletableFuture.supplyAsync(() -> {
            try {
                return TerrainSettings.provider(TerrainSettings.read(world));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }).thenComposeAsync(provider -> regenerate(world, provider), world)
            .whenCompleteAsync((result, failure) -> {
                RESETTING.remove(world);
                if (failure != null) {
                    LOGGER.atSevere().withCause(failure).log("Regeneração de %s interrompida: %s.",
                        world.getName(), failureReason(failure));
                }
                if (world.isAlive()) {
                    world.sendMessage(Message.raw(failure == null
                        ? "Área inicial preparada. " + result.discarded() + " chunks antigos descartados."
                        : "Não foi possível regerar o terreno: " + failureReason(failure)
                            + (needsReset(world) ? ". Refaça a regeneração antes de iniciar." : ".")));
                    if (failure == null && startMatch) {
                        GameManager.startAfterReset(world, world.getEntityStore().getStore(), result.spawn().getPosition());
                    }
                }
            }, world);
    }

    private static String failureReason(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof UncheckedIOException) && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private record ResetResult(int discarded, Transform spawn) {}

    private static CompletableFuture<ResetResult> regenerate(World world, IslandWorldProvider provider) {
        ChunkStore chunks = world.getChunkStore();
        WorldConfig config = world.getWorldConfig();
        IslandWorldGenerator generator;
        try {
            generator = (IslandWorldGenerator) provider.getGenerator();
            generator.validateBiomes((int) config.getSeed());
        } catch (WorldGenLoadException e) {
            throw new CompletionException(e);
        }

        boolean wasPaused = world.isPaused();
        world.setPaused(true);
        try {
            var saves = chunks.getStore().getResource(ChunkStore.SAVE_RESOURCE);
            return saves.waitForSavingChunks().thenComposeAsync(ignored -> {
                chunks.waitForLoadingChunks();
                var oldChunks = new LongLinkedOpenHashSet();
                try {
                    oldChunks.addAll(chunks.getLoader().getIndexes());
                    oldChunks.addAll(chunks.getSaver().getIndexes());
                    Files.writeString(incompleteMarker(world), "Regeneração em andamento");
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
                unload(world, oldChunks);
                try {
                    world.installWorldGenerator(generator);
                } catch (WorldMapLoadException failure) {
                    return CompletableFuture.failedFuture(failure);
                }
                config.setWorldGenProvider(provider);
                config.markChanged();
                return discard(world, oldChunks.toLongArray(), 0).thenComposeAsync(nothing ->
                    prepareSpawn(world, config, generator, oldChunks.size()), world);
            }, world).whenCompleteAsync((result, failure) -> world.setPaused(wasPaused), world);
        } catch (RuntimeException failure) {
            world.setPaused(wasPaused);
            throw failure;
        }
    }

    private static CompletableFuture<Void> discard(World world, long[] indexes, int from) {
        if (from >= indexes.length) return CompletableFuture.completedFuture(null);
        int end = Math.min(from + 64, indexes.length);
        var chunks = world.getChunkStore();
        var pending = new CompletableFuture<?>[end - from];
        for (int i = from; i < end; i++) {
            long index = indexes[i];
            pending[i - from] = chunks.getSaver().removeHolder(ChunkUtil.xOfChunkIndex(index), ChunkUtil.zOfChunkIndex(index));
        }
        return CompletableFuture.allOf(pending).thenComposeAsync(ignored -> discard(world, indexes, end), world);
    }

    private static void unload(World world, LongLinkedOpenHashSet indexes) {
        var chunks = world.getChunkStore();
        indexes.addAll(chunks.getChunkIndexes());
        var sections = new ArrayList<Ref<ChunkStore>>();
        chunks.getStore().forEachChunk(ChunkSection.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var section = chunk.getComponent(i, ChunkSection.getComponentType());
                indexes.add(ChunkUtil.indexChunk(section.getX(), section.getZ()));
                sections.add(chunk.getReferenceTo(i));
            }
        });
        // ChunkGrid.remove requires a column's loaded section count to have reached zero.
        for (var section : sections) {
            if (section.isValid()) chunks.removeSection(section, RemoveReason.REMOVE);
        }
        for (long index : indexes.toLongArray()) {
            var ref = chunks.getChunkReference(index);
            if (ref != null && ref.isValid()) {
                chunks.remove(ref, RemoveReason.REMOVE);
                world.getNotificationHandler().updateChunk(index);
            }
        }
    }

    private static CompletableFuture<ResetResult> prepareSpawn(World world, WorldConfig config,
                                                               IWorldGen generator,
                                                               int discarded) {
        var chunks = world.getChunkStore();
        chunks.waitForLoadingChunks();
        unload(world, new LongLinkedOpenHashSet());
        Transform spawn = generator.getSpawnPoints((int) config.getSeed())[0];
        int x = (int) Math.floor(spawn.getPosition().x()), y = (int) Math.floor(spawn.getPosition().y());
        int z = (int) Math.floor(spawn.getPosition().z());
        long origin = ChunkUtil.indexChunkFromBlock(x, z);
        var entities = world.getEntityStore().getStore();
        ArenaRace.get(entities).reset();
        entities.getResource(PvPArenaPlugin.instance.arenaCatalogType).clear();
        world.getWorldMapManager().clearImages();

        var site = new IslandWorldGenerator.Site(x, y, z, IslandWorldGenerator.SiteKind.PLAIN);
        return IslandSpawns.prepareSite(world, site).thenComposeAsync(ready -> {
            if (!ready) throw new IllegalStateException("Não foi possível carregar o chão e o espaço da chegada");
            world.getNotificationHandler().updateChunkTints(chunks, origin);
            for (PlayerRef player : world.getPlayerRefs()) {
                Ref<EntityStore> ref = player.getReference();
                if (ref != null && ref.isValid() && ref.getStore() == entities) {
                    entities.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(spawn));
                }
            }
            return entities.saveAllResources();
        }, world).thenApply(ignored -> {
            try {
                Files.deleteIfExists(incompleteMarker(world));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            return new ResetResult(discarded, spawn);
        });
    }
}
