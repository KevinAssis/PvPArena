package dev.pvparena.world;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.builtin.crafting.system.BenchSystems;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

public final class IslandProcessingBench extends BenchSystems.ProcessingBenchTick {

    public IslandProcessingBench() {
        super(ProcessingBenchBlock.getComponentType(), BenchBlock.getComponentType());
    }

    @Override
    public void tick(float dt, int index, ArchetypeChunk<ChunkStore> chunk, Store<ChunkStore> store,
                     CommandBuffer<ChunkStore> commands) {
        var world = store.getExternalData().getWorld();
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator)) {
            super.tick(dt, index, chunk, store, commands);
            return;
        }

        // Filler-block updates need the store to finish processing before the native tick writes them.
        var bench = chunk.getReferenceTo(index);
        world.execute(() -> {
            if (bench.isValid() && index < chunk.size() && chunk.getReferenceTo(index) == bench) {
                // The native processing tick writes through the store and does not use the command buffer.
                super.tick(dt, index, chunk, store, null);
            }
        });
    }
}
