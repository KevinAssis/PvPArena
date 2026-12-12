package dev.pvparena.world;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.projectile.event.ProjectileLaunchEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.state.Competitor;

public final class WorkshopCombat {
    private WorkshopCombat() {}

    public static final class ProtectedLaunch implements Component<EntityStore> {
        @Override
        public ProtectedLaunch clone() {
            return new ProtectedLaunch();
        }
    }

    public static final class CaptureLaunch extends EntityEventSystem<EntityStore, ProjectileLaunchEvent> {
        private final ComponentType<EntityStore, ProtectedLaunch> marker;

        public CaptureLaunch(ComponentType<EntityStore, ProtectedLaunch> marker) {
            super(ProjectileLaunchEvent.class);
            this.marker = marker;
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, ProjectileLaunchEvent event) {
            Ref<EntityStore> projectile = event.getProjectileRef();
            if (Competitor.belongs(chunk.getReferenceTo(index), store) && projectile != null && projectile.isValid()
                && isProtected(store, chunk.getComponent(index, TransformComponent.getComponentType()))) {
                buffer.ensureComponent(projectile, marker);
            }
        }
    }

    public static final class Filter extends DamageEventSystem {
        private final ComponentType<EntityStore, ProtectedLaunch> marker;

        public Filter(ComponentType<EntityStore, ProtectedLaunch> marker) {
            this.marker = marker;
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            if (damage.isCancelled() || !Competitor.belongs(chunk.getReferenceTo(index), store)
                || !(damage.getSource() instanceof Damage.EntitySource source)) return;
            if (source instanceof Damage.ProjectileSource projectileSource) {
                Ref<EntityStore> projectile = projectileSource.getProjectile();
                if (projectile != null && projectile.isValid() && projectile.getStore() == store
                    && store.getComponent(projectile, marker) != null) {
                    damage.setCancelled(true);
                    return;
                }
            }

            Ref<EntityStore> attacker = source.getRef();
            if (attacker == null || !attacker.isValid() || attacker.getStore() != store
                || attacker.equals(chunk.getReferenceTo(index)) || !Competitor.belongs(attacker, store)) {
                return;
            }

            TransformComponent target = chunk.getComponent(index, TransformComponent.getComponentType());
            TransformComponent origin = store.getComponent(attacker, TransformComponent.getComponentType());
            if (isProtected(store, target) || isProtected(store, origin)) {
                damage.setCancelled(true);
            }
        }
    }

    static boolean isProtected(Store<EntityStore> store, TransformComponent transform) {
        var world = store.getExternalData().getWorld();
        if (transform == null || !(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) {
            return false;
        }
        Vector3d p = transform.getPosition();
        return generator.isInWorkshop((int) world.getWorldConfig().getSeed(), p.x, p.y, p.z);
    }
}
