package dev.pvparena.world;

import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;

public final class IslandFall {
    private static final int DIVE_DEPTH = 10;
    private static final long DIVE_PROTECTION = TimeUnit.SECONDS.toNanos(10);

    private IslandFall() {}

    public record Resistance(long expires) implements Component<EntityStore> {
        public Resistance() { this(0); }

        @Override
        public Resistance clone() { return this; }
    }

    static void grant(Store<EntityStore> store, Ref<EntityStore> ref) {
        store.putComponent(ref, PvPArenaPlugin.instance.islandFallResistance,
            new Resistance(System.nanoTime() + TimeUnit.SECONDS.toNanos(60)));
        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null) player.sendMessage(Message.raw("Ilha isolada. Você tem 60 segundos de proteção contra quedas."));
    }

    private static boolean inIslands(Store<EntityStore> store) {
        return store.getExternalData().getWorld().getChunkStore().getGenerator() instanceof IslandWorldGenerator;
    }

    static boolean deepInBottomWater(ChunkStore chunks, IslandWorldGenerator.Water water, Vector3dc position) {
        // The generator fills the block at bottomLevel, so the surface is its upper face.
        if (water == null || water.bottomLevel() < 0 || position.y() < 0
            || position.y() > water.bottomLevel() + 1 - DIVE_DEPTH) return false;

        int x = (int) Math.floor(position.x());
        int y = (int) Math.floor(position.y());
        int z = (int) Math.floor(position.z());
        var section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        if (section == null || !section.isValid()) return false;
        var fluids = chunks.getStore().getComponent(section, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK)
            == water.source();
    }

    private static void wrap(CommandBuffer<EntityStore> buffer, Ref<EntityStore> ref, TransformComponent transform) {
        var position = transform.getPosition();
        var top = new Vector3d(position.x(), ChunkUtil.HEIGHT_MINUS_1, position.z());
        buffer.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(top, transform.getRotation()));
    }

    public static final class Wrap extends EntityTickingSystem<EntityStore> {
        private final ComponentType<EntityStore, Resistance> resistance;

        public Wrap(ComponentType<EntityStore, Resistance> resistance) { this.resistance = resistance; }

        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(PlayerRef.getComponentType(), TransformComponent.getComponentType(),
                Query.not(DeathComponent.getComponentType()), Query.not(PendingTeleport.getComponentType()),
                Query.not(Teleport.getComponentType()));
        }

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getGatherDamageGroup();
        }

        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE, DamageSystems.OutOfWorldDamage.class));
        }

        @Override
        public void tick(float dt, int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                         CommandBuffer<EntityStore> buffer) {
            var chunks = store.getExternalData().getWorld().getChunkStore();
            if (!(chunks.getGenerator() instanceof IslandWorldGenerator islands)) return;
            var transform = chunk.getComponent(index, TransformComponent.getComponentType());
            var position = transform.getPosition();
            var ref = chunk.getReferenceTo(index);
            if (deepInBottomWater(chunks, islands.water(), position)) {
                long now = System.nanoTime();
                Resistance current = chunk.getComponent(index, resistance);
                if (current == null || current.expires() - now < DIVE_PROTECTION) {
                    buffer.putComponent(ref, resistance, new Resistance(now + DIVE_PROTECTION));
                }
                wrap(buffer, ref, transform);
            } else if (position.y() < 0) {
                wrap(buffer, ref, transform);
            }
        }
    }

    public static final class Filter extends DamageEventSystem {
        private final ComponentType<EntityStore, Resistance> resistance;

        public Filter(ComponentType<EntityStore, Resistance> resistance) { this.resistance = resistance; }

        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(PlayerRef.getComponentType(), TransformComponent.getComponentType());
        }

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            var cause = damage.getCause();
            if (damage.isCancelled() || cause == null || !inIslands(store)) return;
            if (cause.isOrInherits(DamageCause.OUT_OF_WORLD)) {
                damage.setCancelled(true);
            } else if (cause.isOrInherits(DamageCause.FALL)) {
                var effect = chunk.getComponent(index, resistance);
                if (effect != null && effect.expires() - System.nanoTime() > 0) damage.setCancelled(true);
            }
        }
    }
}
