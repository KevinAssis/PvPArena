package dev.pvparena.world;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.CancellableEcsEvent;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

public final class ArenaProtection {
    private ArenaProtection() {}

    private abstract static class BlockSystem<E extends CancellableEcsEvent> extends EntityEventSystem<EntityStore, E> {
        BlockSystem(Class<E> type) {
            super(type);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Query.or(PlayerRef.getComponentType(), dev.pvparena.PvPArenaPlugin.instance.botBodyType);
        }

        abstract Vector3i target(E event);

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, E event) {
            if (event.isCancelled()) return;
            var world = store.getExternalData().getWorld();
            if (world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator) {
                Vector3i p = target(event);
                if (generator.isProtected((int) world.getWorldConfig().getSeed(), p.x, p.y, p.z)) {
                    event.setCancelled(true);
                }
            }
        }
    }

    public static final class Break extends BlockSystem<BreakBlockEvent> {
        public Break() { super(BreakBlockEvent.class); }
        @Override Vector3i target(BreakBlockEvent event) { return event.getTargetBlock(); }
    }

    public static final class Damage extends BlockSystem<DamageBlockEvent> {
        public Damage() { super(DamageBlockEvent.class); }
        @Override Vector3i target(DamageBlockEvent event) { return event.getTargetBlock(); }
    }

    public static final class Place extends BlockSystem<PlaceBlockEvent> {
        public Place() { super(PlaceBlockEvent.class); }
        @Override Vector3i target(PlaceBlockEvent event) { return event.getTargetBlock(); }
    }
}
