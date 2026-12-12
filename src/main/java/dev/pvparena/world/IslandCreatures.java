package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Vector3d;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.asset.builder.Builder;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.role.builders.BuilderRole;
import com.hypixel.hytale.server.npc.role.builders.BuilderRoleVariant;
import com.hypixel.hytale.server.npc.role.support.RoleStats;
import com.hypixel.hytale.server.npc.util.expression.ExecutionContext;
import com.hypixel.hytale.server.spawning.ISpawnableWithModel;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.GameManager;

public final class IslandCreatures {
    private static volatile List<Creature> catalog = List.of();

    private IslandCreatures() {}

    public record Creature(String id, int hp, boolean air, boolean enabled, boolean decorative,
                           String nameKey, String dropList, String inventoryDropList) {
        public boolean eligible() {
            return enabled && air && hp > 0 && !decorative;
        }

        public double weight() {
            return eligible() ? 1.0 / hp : 0;
        }
    }

    public static void refreshCatalog() {
        var npc = NPCPlugin.get();
        var next = new ArrayList<Creature>();
        for (String name : npc.getRoleTemplateNames(true).stream().sorted().toList()) {
            if (MatchBots.ROLE.equals(name)) continue;
            try {
                boolean decorative = decorativeRole(name);
                Builder<Role> builder = npc.tryGetCachedValidRole(npc.getIndex(name));
                if (!(builder instanceof ISpawnableWithModel spawnable)) {
                    next.add(new Creature(name, 0, false, false, decorative, null, null, null));
                    continue;
                }
                var scope = spawnable.createExecutionScope();
                var context = new ExecutionContext(scope);
                boolean air = spawnable.breathesInAir(context, scope);
                boolean enabled = builder.isEnabled(context);
                var evaluatedScope = spawnable.createModifierScope(context);
                while (builder instanceof BuilderRoleVariant variant) {
                    builder = npc.getBuilderManager().getCachedBuilder(variant.getReferenceIndex(), Role.class);
                }
                int health = 0;
                String nameKey = null, dropList = null, inventoryDropList = null;
                if (builder instanceof BuilderRole role) {
                    context.setScope(evaluatedScope == null ? scope : evaluatedScope);
                    var support = new BuilderSupport(npc.getBuilderManager(), null, context, builder, new RoleStats());
                    health = role.getMaxHealth(support);
                    decorative |= role.isInvulnerable(support);
                    try {
                        nameKey = role.getNameTranslationKey(support);
                        dropList = role.getDropListId(support);
                        inventoryDropList = role.getInventoryItemsDropList(support);
                    } catch (RuntimeException failure) {
                        PvPArenaPlugin.instance.getLogger().atFine().withCause(failure)
                            .log("Não foi possível ler os detalhes de caça de %s", name);
                    }
                }
                next.add(new Creature(name, health, air, enabled, decorative, nameKey, dropList, inventoryDropList));
            } catch (RuntimeException failure) {
                PvPArenaPlugin.instance.getLogger().atFine().withCause(failure)
                    .log("Não foi possível consultar a vida base de %s", name);
                next.add(new Creature(name, 0, false, false, decorativeRole(name), null, null, null));
            }
        }
        catalog = List.copyOf(next);
        PvPArenaPlugin.instance.getLogger().atInfo().log("Catálogo PvP: %d criaturas, %d aptas ao terreno seco",
            catalog.size(), catalog.stream().filter(Creature::eligible).count());
    }

    public static List<Creature> catalog() {
        return catalog;
    }

    static boolean decorativeRole(String name) {
        if (name == null) return false;
        String id = name.toLowerCase(Locale.ROOT);
        return id.contains("lobby") || id.startsWith("cinematic_") || id.equals("quest_master");
    }

    public static final class Filter extends RefSystem<EntityStore> {
        @Override
        public Query<EntityStore> getQuery() { return NPCComponent.getComponentType(); }

        @Override
        public void onEntityAdded(Ref<EntityStore> ref, AddReason reason, Store<EntityStore> store,
                                  CommandBuffer<EntityStore> buffer) {
            var world = store.getExternalData().getWorld();
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) return;
            world.execute(() -> {
                if (!ref.isValid()) return;
                var npc = store.getComponent(ref, NPCComponent.getComponentType());
                if (npc == null) return;
                if (IslandHunters.ROLE.equals(npc.getRoleName())) {
                    IslandHunters.initialize(ref, store, generator.fauna().hunter(), reason == AddReason.SPAWN);
                } else if (IslandEncounters.VENDOR.equals(npc.getRoleName())) {
                    var interactions = store.ensureAndGetComponent(ref, Interactions.getComponentType());
                    interactions.setInteractionId(InteractionType.Use, IslandMerchantTrade.USE);
                    interactions.setInteractionHint("server.interactionHints.trade");
                } else if (decorativeRole(npc.getRoleName()) || (npc.getRole() != null && npc.getRole().isInvulnerable())) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                }
            });
        }

        @Override
        public void onEntityRemove(Ref<EntityStore> ref, RemoveReason reason, Store<EntityStore> store,
                                   CommandBuffer<EntityStore> buffer) {}
    }

    public static final class Spawn extends TickingSystem<EntityStore> {
        @Override
        public void tick(float dt, int index, Store<EntityStore> store) {
            var world = store.getExternalData().getWorld();
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)
                || IslandTerrainReset.isRunning(world) || world.getPlayerRefs().isEmpty()) return;
            var settings = GameManager.getConfig(store);
            if (settings.creatureDistance() == 0 || catalog.isEmpty()) return;
            settings.creatureSpawnIn(settings.creatureSpawnIn() - dt);
            if (settings.creatureSpawnIn() > 0) return;
            settings.creatureSpawnIn(generator.fauna().interval());
            world.execute(() -> spawn(store, generator, settings.creatureDistance()));
        }
    }

    private static void spawn(Store<EntityStore> store, IslandWorldGenerator generator, int distance) {
        var world = store.getExternalData().getWorld();
        if (world.getChunkStore().getGenerator() != generator || IslandTerrainReset.isRunning(world)) return;
        var players = world.getPlayerRefs().stream().map(PlayerRef::getReference)
            .filter(ref -> ref != null && ref.isValid() && ref.getStore() == store
                && store.getComponent(ref, DeathComponent.getComponentType()) == null).toList();
        if (players.isEmpty()) return;
        var random = ThreadLocalRandom.current();
        var transform = store.getComponent(players.get(random.nextInt(players.size())), TransformComponent.getComponentType());
        if (transform == null) return;
        int range = Math.max(96, distance * 2 + 16);
        var anchor = transform.getPosition();
        int seed = (int) world.getWorldConfig().getSeed();
        var sites = new ArrayList<>(generator.spawnSites(seed, anchor.x(), anchor.z(), range));
        Collections.shuffle(sites);
        var fauna = generator.fauna();
        var regionalChoices = new java.util.EnumMap<IslandFauna.Region, java.util.Optional<Creature>>(IslandFauna.Region.class);
        if (fauna.regionSize() == 0) {
            var creature = draw(random, fauna, IslandFauna.Region.ANY);
            if (creature == null) return;
            regionalChoices.put(IslandFauna.Region.ANY, java.util.Optional.of(creature));
        }
        int attempts = 0;
        for (var site : sites) {
            if (site.kind() == IslandWorldGenerator.SiteKind.WORKSHOP) continue;
            double fromAnchor = IslandSpawns.distanceSquared(site, anchor);
            if (fromAnchor < (double) distance * distance || fromAnchor > (double) range * range
                || !IslandSpawns.active(world, site) || !IslandSpawns.safe(world, site)) continue;
            var position = new Vector3d(site.x() + 0.5, site.y(), site.z() + 0.5);
            if (spawnBlocked(store, position, distance, false)) continue;
            var selected = regionalChoices.computeIfAbsent(fauna.region(seed, site.x(), site.z()),
                region -> java.util.Optional.ofNullable(draw(random, fauna, region)));
            if (selected.isEmpty()) continue;
            var npc = NPCPlugin.get();
            var result = npc.spawnNPCWithSpaceValidation(store, selected.get().id(), null, position, new Rotation3f());
            if (result == com.hypixel.hytale.server.spawning.SpawnTestResult.TEST_OK) {
                if (random.nextDouble() < fauna.hunterChance()) {
                    spawnHunter(store, sites, anchor, position, distance, range);
                }
                return;
            }
            // Try more sites with the same role, keeping the probability of selecting it independent of fit.
            if (++attempts >= 6) return;
        }
    }

    static boolean isEligible(String role) {
        return catalog.stream().anyMatch(creature -> creature.id().equals(role) && creature.eligible());
    }

    static Creature draw(java.util.random.RandomGenerator random, IslandFauna.Rules fauna, IslandFauna.Region region) {
        List<Creature> choices = catalog;
        double weight = choices.stream().filter(creature -> fauna.allows(region, creature.id())).mapToDouble(Creature::weight).sum();
        if (weight <= 0) return null;
        double target = random.nextDouble(weight);
        for (Creature creature : choices) {
            if (!fauna.allows(region, creature.id())) continue;
            target -= creature.weight();
            if (target < 0) return creature;
        }
        return null;
    }

    private static void spawnHunter(Store<EntityStore> store, List<IslandWorldGenerator.Site> sites, Vector3d anchor,
                                    Vector3d ordinary, int distance, int range) {
        var world = store.getExternalData().getWorld();
        int attempts = 0;
        for (var site : sites) {
            if (site.kind() == IslandWorldGenerator.SiteKind.WORKSHOP) continue;
            var position = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
            double fromAnchor = IslandSpawns.distanceSquared(site, anchor);
            if (fromAnchor < (double) distance * distance || fromAnchor > (double) range * range
                || position.distanceSquared(ordinary) < 36 || !IslandSpawns.active(world, site) || !IslandSpawns.safe(world, site)
                || spawnBlocked(store, position, distance, true)) continue;
            var result = NPCPlugin.get().spawnNPCWithSpaceValidation(store, IslandHunters.ROLE, null, position, new Rotation3f());
            if (result == com.hypixel.hytale.server.spawning.SpawnTestResult.TEST_OK || ++attempts >= 6) return;
        }
    }

    private static boolean spawnBlocked(Store<EntityStore> store, Vector3d position, int distance, boolean hunter) {
        List<Ref<EntityStore>> nearby = SpatialResource.getThreadLocalReferenceList();
        nearby.clear();
        IslandSpawns.collectNearby(store, position, Math.max(6, distance), nearby, true);
        for (var ref : nearby) {
            if (!ref.isValid() || store.getComponent(ref, DeathComponent.getComponentType()) != null) continue;
            var npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc == null && store.getComponent(ref, PlayerRef.getComponentType()) == null) continue;
            boolean otherHunter = npc != null && IslandHunters.ROLE.equals(npc.getRoleName());
            double separation = npc == null || hunter == otherHunter ? distance : 6;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform != null && position.distanceSquared(transform.getPosition()) < separation * separation) return true;
        }
        return false;
    }
}
