package dev.pvparena.world;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier.ModifierTarget;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier.CalculationType;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.hypixel.hytale.server.npc.role.support.PositionCache;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.GameManager;

public final class IslandHunters {
    public static final String ROLE = "PvP_Hunter";
    private static final double SIGHT_RANGE = 32;
    private static final double SEARCH_SPEED = 2.5;
    private static final double MELEE_ENTER = 4.4;
    private static final double MELEE_EXIT = 7.0;
    private static final String HEALTH_MODIFIER = "killnerdado:hunter_health";
    private static final String BOW_ATTACK = "Outlander_Hunter_Bow_Shoot";

    private IslandHunters() {}

    public static final class Stats implements Component<EntityStore> {
        public static final BuilderCodec<Stats> CODEC = BuilderCodec.builder(Stats.class, Stats::new)
            .append(new KeyedCodec<>("HealthBonus", Codec.INTEGER), (s, v) -> s.healthBonus = v, s -> s.healthBonus).add()
            .append(new KeyedCodec<>("MeleeDamage", Codec.INTEGER), (s, v) -> s.meleeDamage = v, s -> s.meleeDamage).add()
            .append(new KeyedCodec<>("RangedDamage", Codec.INTEGER), (s, v) -> s.rangedDamage = v, s -> s.rangedDamage).add()
            .append(new KeyedCodec<>("CombatSpeedPercent", Codec.INTEGER), (s, v) -> s.combatSpeedPercent = v, s -> s.combatSpeedPercent).add()
            .build();
        private int healthBonus;
        private int meleeDamage;
        private int rangedDamage;
        private int combatSpeedPercent;

        public Stats() {}

        private Stats(int healthBonus, int meleeDamage, int rangedDamage, int combatSpeedPercent) {
            this.healthBonus = healthBonus;
            this.meleeDamage = meleeDamage;
            this.rangedDamage = rangedDamage;
            this.combatSpeedPercent = combatSpeedPercent;
        }

        @Override public Stats clone() { return new Stats(healthBonus, meleeDamage, rangedDamage, combatSpeedPercent); }
    }

    static void initialize(Ref<EntityStore> actor, Store<EntityStore> store, HunterSettings.Rules rules, boolean spawned) {
        var search = store.ensureAndGetComponent(actor, PvPArenaPlugin.instance.hunterSearchType);
        var marked = MarkedEntitySupport.get(actor, store);
        if (marked != null) {
            for (var combat : Combat.values()) {
                if (combat.slot != null) marked.setMarkedEntity(combat.slot, null);
            }
        }
        search.combat = Combat.IDLE;
        search.combatTarget = null;
        var stats = store.getComponent(actor, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        if (stats == null || stats.get(health) == null || store.getComponent(actor, DeathComponent.getComponentType()) != null) return;
        var type = PvPArenaPlugin.instance.hunterStatsType;
        var saved = store.getComponent(actor, type);
        boolean newKit = saved == null;
        float fraction = stats.get(health).get() / stats.get(health).getMax();
        if (newKit) {
            var kit = rules.roll(ThreadLocalRandom.current());
            saved = new Stats(Math.round(kit.health() - stats.get(health).getMax()), kit.meleeDamage(), kit.rangedDamage(), kit.combatSpeedPercent());
            store.addComponent(actor, type, saved);
            equip(actor, store, kit);
        }
        if (saved.healthBonus != 0 && stats.getModifier(health, HEALTH_MODIFIER) == null) {
            stats.putModifier(health, HEALTH_MODIFIER, new StaticModifier(ModifierTarget.MAX, CalculationType.ADDITIVE, saved.healthBonus));
        }
        if (newKit) stats.setStatValue(health, stats.get(health).getMax() * (spawned ? 1 : fraction));
    }

    static int combatSpeed(Stats stats) {
        return stats == null ? 0 : stats.combatSpeedPercent;
    }

    private static void equip(Ref<EntityStore> actor, Store<EntityStore> store, HunterSettings.Kit kit) {
        var hotbar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (hotbar != null) {
            hotbar.getInventory().setItemStackForSlot((short) 0, new ItemStack(kit.melee()));
            hotbar.getInventory().setItemStackForSlot((short) 1, new ItemStack(kit.bow()));
            hotbar.setActiveSlot((byte) 0, actor, store);
        }
        if (!kit.shield().isEmpty()) {
            var shield = store.ensureAndGetComponent(actor, InventoryComponent.Utility.getComponentType());
            shield.ensureCapacity((short) 1, List.of());
            shield.getInventory().setItemStackForSlot((short) 0, new ItemStack(kit.shield()));
            shield.setActiveSlot(InventoryComponent.INACTIVE_SLOT_INDEX, actor, store);
        }
        if (kit.armor().isEmpty()) return;
        var armor = store.ensureAndGetComponent(actor, InventoryComponent.Armor.getComponentType());
        armor.ensureCapacity((short) ItemArmorSlot.VALUES.length, List.of());
        for (var id : kit.armor()) {
            var item = new ItemStack(id);
            armor.getInventory().setItemStackForSlot((short) item.getItem().getArmor().getArmorSlot().ordinal(), item);
        }
    }

    private enum Combat {
        IDLE(null), BOW("PvPHunterBow"), SWORD("PvPHunterSword"), DAGGERS("PvPHunterDaggers"),
        SWORD_GUARD("PvPHunterSwordGuard"), SHIELD_GUARD("PvPHunterShieldGuard");

        final String slot;
        Combat(String slot) { this.slot = slot; }
        boolean melee() { return this != IDLE && this != BOW; }
        boolean guarding() { return this == SWORD_GUARD || this == SHIELD_GUARD; }
    }

    public static final class Search implements Component<EntityStore> {
        private float nextThink = ThreadLocalRandom.current().nextFloat();
        private double lostFor;
        private double visitFor;
        private double scanIn;
        private double closingSpeed;
        private Vector3d predicted;
        private Ref<EntityStore> target;
        private Vector3d lastSeen;
        private Vector3d destination;
        private Vector3d lastWorkshop;
        private Arena destinationArena;
        private Combat combat = Combat.IDLE;
        private Ref<EntityStore> combatTarget;
        private float guardCooldown = 1.5f;
        private float guardTime;
        private boolean raisedGuard;

        @Override public Search clone() { return new Search(); }
    }

    public static final class Brain extends EntityTickingSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() {
            return Query.and(PvPArenaPlugin.instance.hunterSearchType, TransformComponent.getComponentType(),
                Query.not(DeathComponent.getComponentType()));
        }

        @Override public void tick(float dt, int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                   CommandBuffer<EntityStore> buffer) {
            var world = store.getExternalData().getWorld();
            if (IslandTerrainReset.isRunning(world)
                || !(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) return;
            var search = chunk.getComponent(index, PvPArenaPlugin.instance.hunterSearchType);
            search.nextThink -= dt;
            search.lostFor += dt;
            search.scanIn -= dt;
            search.visitFor -= dt;
            search.guardCooldown -= dt;
            search.guardTime -= dt;
            if (search.nextThink > 0) return;

            var actor = chunk.getReferenceTo(index);
            var position = chunk.getComponent(index, TransformComponent.getComponentType()).getPosition();
            var marked = MarkedEntitySupport.get(actor, store);
            var sight = PositionCache.get(actor, store);
            if (marked == null || sight == null) return;
            int cadence = combatSpeed(buffer.getComponent(actor, PvPArenaPlugin.instance.hunterStatsType));
            search.nextThink = search.target == null ? .65f : .16f;
            if (search.combat != Combat.IDLE) {
                search.nextThink = (float) Math.min(.32, CombatCadence.interval(.16, cadence));
            }

            var config = GameManager.getConfig(store);
            boolean valid = canAttack(store, search.target, config);
            if (!valid || search.scanIn <= 0) {
                search.scanIn = .6;
                var chosen = acquire(store, actor, position, sight, config, valid ? search.target : null);
                // Retain the last observed route, never a live tracking reference to an unseen victim.
                if ((!valid && search.target != null) || (chosen != null && !chosen.equals(search.target))) {
                    search.lastSeen = null;
                    search.predicted = null;
                    search.closingSpeed = 0;
                }
                search.target = chosen;
            }
            var target = search.target == null ? null : store.getComponent(search.target, TransformComponent.getComponentType());
            boolean visible = target != null && position.distanceSquared(target.getPosition()) <= SIGHT_RANGE * SIGHT_RANGE
                && sight.hasLineOfSight(actor, search.target, store);
            if (visible) {
                predictEscape(world, search, position, target.getPosition());
                search.lastSeen = new Vector3d(target.getPosition());
                search.lostFor = 0;
                search.visitFor = 0;
            }
            double distance = visible ? position.distance(target.getPosition()) : Double.POSITIVE_INFINITY;
            boolean incoming = search.closingSpeed > 2.5 && distance <= 6.5;
            var previousMode = search.combat;
            var previousTarget = search.combatTarget;
            updateCombat(actor, buffer, search, marked, distance, cadence, incoming);
            if (config.extras().botCombatLog() && (previousMode != search.combat || previousTarget != search.combatTarget)) {
                BotCombatLog.hunterDecision(actor, search.combatTarget, search.combat.name());
            }

            int seed = (int) world.getWorldConfig().getSeed();
            var race = ArenaRace.get(store);
            Vector3dc goal;
            // When a visible runner is beyond bow range, lead the chase along the observed route.
            boolean pursuing = !visible || (search.combat == Combat.IDLE && search.closingSpeed < -1.5);
            var trail = pursuing && search.predicted != null ? search.predicted : search.lastSeen;
            if (visible || (trail != null && search.lostFor < 12 && position.distanceSquared(trail) > 4)) {
                goal = trail;
            } else {
                boolean arenaExpired = search.destinationArena != null && (search.destinationArena != race.activeArena()
                    || estimatedArrival(position, search.destination) >= race.secondsRemaining());
                if (search.visitFor <= 0 || arenaExpired || search.destination == null || position.distanceSquared(search.destination) < 4) {
                    search.destination = patrol(world, store, generator, seed, search, position, config, race);
                    search.visitFor = search.destination == null ? 3 : Math.clamp(position.distance(search.destination) / SEARCH_SPEED + 5, 8, 30);
                }
                goal = search.destination;
            }
            boolean fighting = search.combat != Combat.IDLE;
            Vector3dc step = goal == null || fighting || position.distanceSquared(goal) < 64
                ? null : generator.botWaypoint(seed, position, goal);
            marked.getStoredPosition(0).set(step != null ? step : goal != null ? goal : position);
        }
    }

    private static void predictEscape(World world, Search search, Vector3d position, Vector3d observed) {
        search.predicted = null;
        search.closingSpeed = 0;
        if (search.lastSeen == null || search.lostFor < .04 || search.lostFor > .8) return;
        var velocity = new Vector3d(observed).sub(search.lastSeen).div(search.lostFor);
        velocity.y = 0;
        double speed = velocity.length();
        if (speed < 1 || speed > 10) return;
        search.closingSpeed = (position.distance(search.lastSeen) - position.distance(observed)) / search.lostFor;
        if (search.closingSpeed < -1.5 && position.distanceSquared(observed) > 19 * 19) {
            search.predicted = BotCombat.cutoff(world, position, observed, velocity);
            if (search.predicted != null) return;
        }
        var ahead = new Vector3d(observed).fma(Math.min(.8, 3 / speed), velocity);
        if (IslandSpawns.safe(world, BotHookshot.site(ahead)) && BotCombat.canApproach(world, observed, ahead)) {
            search.predicted = ahead;
        }
    }

    private static void updateCombat(Ref<EntityStore> actor, CommandBuffer<EntityStore> buffer, Search search, MarkedEntitySupport marked,
                                     double distance, int cadence, boolean incoming) {
        var next = Combat.IDLE;
        var hotbar = buffer.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var utility = buffer.getComponent(actor, InventoryComponent.Utility.getComponentType());
        var melee = firstItem(hotbar);
        var shield = firstItem(utility);
        boolean hasShield = !ItemStack.isEmpty(shield) && HunterSettings.shield(shield.getItem());
        if (incoming || distance < (search.combat.melee() ? MELEE_EXIT : MELEE_ENTER)) {
            if (!search.combat.melee()) search.guardCooldown = (float) CombatCadence.interval(1.4, cadence);
            boolean daggers = !ItemStack.isEmpty(melee) && HunterSettings.dagger(melee.getItem());
            if (search.combat.guarding()) {
                var damageData = buffer.getComponent(actor, DamageDataComponent.getComponentType());
                boolean guarding = damageData != null && damageData.getCurrentWielding() != null;
                if ((search.raisedGuard && !guarding) || search.guardTime <= 0 || distance >= 3.1) {
                    search.guardTime = 0;
                    // Leave time for a melee attack between consecutive guards.
                    search.guardCooldown = (float) Math.max(1.05,
                        CombatCadence.interval(ThreadLocalRandom.current().nextDouble(2.15, 3.35), cadence));
                }
                search.raisedGuard |= guarding;
            }
            if (distance < 3.1 && (hasShield || !daggers)) {
                if (search.guardCooldown <= 0 && !search.combat.guarding()) {
                    search.guardTime = 1.65f;
                    search.raisedGuard = false;
                }
                if (search.guardTime > 0) next = hasShield ? Combat.SHIELD_GUARD : Combat.SWORD_GUARD;
            }
            if (next == Combat.IDLE) next = daggers ? Combat.DAGGERS : Combat.SWORD;
        } else if (distance <= 19) {
            next = Combat.BOW;
        }
        var nextTarget = next == Combat.IDLE ? null : search.target;
        if (next == search.combat && nextTarget == search.combatTarget) return;
        if (search.combat == Combat.BOW && next.melee()) {
            var interactions = buffer.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
            if (interactions != null) {
                for (var chain : interactions.getChains().values()) {
                    if (BOW_ATTACK.equals(chain.getInitialRootInteraction().getId())) interactions.cancelChains(chain);
                }
            }
        }
        if (search.combat.slot != null) marked.setMarkedEntity(search.combat.slot, null);
        if (next.slot != null) marked.setMarkedEntity(next.slot, nextTarget);
        if (hotbar != null && next != Combat.IDLE) hotbar.setActiveSlot((byte) (next == Combat.BOW ? 1 : 0), actor, buffer);
        if (utility != null && hasShield) utility.setActiveSlot(next.melee() ? (byte) 0 : InventoryComponent.INACTIVE_SLOT_INDEX, actor, buffer);
        if (!next.melee()) search.guardTime = 0;
        search.combat = next;
        search.combatTarget = nextTarget;
    }

    private static ItemStack firstItem(InventoryComponent section) {
        return section == null || section.getInventory().getCapacity() == 0
            ? null : section.getInventory().getItemStack((short) 0);
    }

    private static boolean canAttack(Store<EntityStore> store, Ref<EntityStore> ref, PvPConfig config) {
        return ref != null && ref.isValid() && ref.getStore() == store
            && store.getComponent(ref, DeathComponent.getComponentType()) == null
            && (PositionCache.IS_VALID_PLAYER.test(ref, store)
                || (config.iniciado() && config.extras().huntersTargetBots() && MatchBots.body(ref, store) != null));
    }

    private static Ref<EntityStore> acquire(Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                            PositionCache sight, PvPConfig config, Ref<EntityStore> current) {
        var nearby = SpatialResource.<EntityStore>getThreadLocalReferenceList();
        nearby.clear();
        IslandSpawns.collectNearby(store, position, SIGHT_RANGE, nearby,
            config.iniciado() && config.extras().huntersTargetBots());
        Ref<EntityStore> best = null;
        double nearest = SIGHT_RANGE * SIGHT_RANGE;
        for (var ref : nearby) {
            if (!canAttack(store, ref, config)) continue;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) continue;
            double distance = position.distanceSquared(transform.getPosition());
            if (distance >= SIGHT_RANGE * SIGHT_RANGE) continue;
            var stats = store.getComponent(ref, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            double fraction = hp == null ? 1 : hp.get() / Math.max(1, hp.getMax());
            var hand = InventoryComponent.getItemInHand(store, ref);
            boolean bow = BotCombat.rangedWeapon(hand);
            distance = targetCost(Math.sqrt(distance), fraction, bow, ref.equals(current));
            if (distance < nearest && sight.hasLineOfSight(actor, ref, store)) {
                nearest = distance;
                best = ref;
            }
        }
        return best;
    }

    static double targetCost(double distance, double health, boolean bow, boolean current) {
        return distance - (distance <= MELEE_ENTER ? 10 : 0) - (1 - Math.clamp(health, 0, 1)) * 7
            - (bow && distance <= 19 ? 3 : 0) - (current ? 2 : 0);
    }

    private static Vector3d patrol(World world, Store<EntityStore> store, IslandWorldGenerator generator, int seed,
                                     Search search, Vector3d position, PvPConfig config, ArenaRace race) {
        search.destinationArena = null;
        if (config.iniciado()) {
            var arena = race.center();
            if (arena != null && usefulDestination(world, generator, seed, position, arena, 110)
                && estimatedArrival(position, arena) < race.secondsRemaining()) {
                search.destinationArena = race.activeArena();
                return arena;
            }

            var catalog = store.getResource(PvPArenaPlugin.instance.arenaCatalogType);
            Vector3d best = null;
            Vector3d selectedWorkshop = null;
            double minDistance = 44 * 44;
            for (var workshop : catalog.workshops()) {
                var center = new Vector3d(workshop.x() + .5, workshop.y() + 1, workshop.z() + .5);
                if (center.equals(search.lastWorkshop) || position.distanceSquared(center) >= minDistance) continue;
                var approach = IslandSpawns.randomGroundNear(world, center, Math.max(2, workshop.radius() - 1), 1);
                if (approach != null && usefulDestination(world, generator, seed, position, approach, 44)) {
                    minDistance = position.distanceSquared(center);
                    best = approach;
                    selectedWorkshop = center;
                }
            }
            if (best != null) {
                search.lastWorkshop = selectedWorkshop;
                return best;
            }
        }
        return IslandSpawns.patrolPoint(world, position);
    }

    private static double estimatedArrival(Vector3d from, Vector3d to) {
        return 5 + from.distance(to) * 1.5 / SEARCH_SPEED;
    }

    private static boolean usefulDestination(World world, IslandWorldGenerator generator, int seed, Vector3d from,
                                             Vector3d to, int limit) {
        double distance = from.distanceSquared(to);
        if (distance < 49 || distance > limit * limit || !IslandSpawns.safe(world, BotHookshot.site(to))) return false;
        return (distance < 40 * 40 && Math.abs(from.y - to.y) < 5)
            || generator.botWaypoint(seed, from, to) != null;
    }

    public static final class FilterDamage extends DamageEventSystem {
        @Override public Query<EntityStore> getQuery() { return Query.any(); }
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE, DamageSystems.ArmorDamageReduction.class),
                new SystemDependency<>(Order.BEFORE, DamageSystems.WieldingDamageReduction.class));
        }

        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, Damage damage) {
            if (damage.isCancelled() || !(damage.getSource() instanceof Damage.EntitySource source)) return;
            var attacker = source.getRef();
            if (attacker == null || !attacker.isValid() || attacker.getStore() != store) return;
            var npc = store.getComponent(attacker, NPCComponent.getComponentType());
            if (npc == null || !ROLE.equals(npc.getRoleName())) return;
            if (!canAttack(store, chunk.getReferenceTo(index), GameManager.getConfig(store))) {
                damage.setCancelled(true);
                return;
            }
            var stats = store.getComponent(attacker, PvPArenaPlugin.instance.hunterStatsType);
            if (stats != null && damage.getAmount() > 0) {
                boolean projectile = source instanceof Damage.ProjectileSource
                    || damage.getCause().isOrInherits(DamageCause.PROJECTILE);
                int amount = projectile ? stats.rangedDamage : stats.meleeDamage;
                if (amount == 0) damage.setCancelled(true);
                else damage.setAmount(amount);
            }
        }
    }
}
