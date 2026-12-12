package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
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
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.hypixel.hytale.server.npc.role.support.PositionCache;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.Competitor;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.MatchTeams;
import dev.pvparena.ui.Hud;

public final class MatchBots implements Resource<EntityStore> {
    public static final String ROLE = "PvP_Competitor";
    private static final List<String> APPEARANCES = List.of(ROLE, "PvP_Competitor_Berserker", "PvP_Competitor_Cultist",
        "PvP_Competitor_Hunter", "PvP_Competitor_Stalker");
    private static final String RANGED_TARGET = "PvPRangedTarget";
    private static final int DECISIONS_PER_TICK = 8;
    public static final BuilderCodec<MatchBots> CODEC = BuilderCodec.builder(MatchBots.class, MatchBots::new)
        .append(new KeyedCodec<>("Match", Codec.UUID_STRING), (r, v) -> r.match = v, r -> r.match).add()
        .append(new KeyedCodec<>("Bots", ArrayCodec.ofBuilderCodec(Bot.CODEC, Bot[]::new)),
            (r, v) -> { r.bots.clear(); r.bots.addAll(List.of(v)); }, r -> r.bots.toArray(Bot[]::new)).add().build();

    public static final class Bot {
        static final BuilderCodec<Bot> CODEC = BuilderCodec.builder(Bot.class, Bot::new)
            .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (b, v) -> b.id = v, b -> b.id).add()
            .append(new KeyedCodec<>("Number", Codec.INTEGER), (b, v) -> b.number = v, b -> b.number).add()
            .append(new KeyedCodec<>("Score", Pontuacao.CODEC), (b, v) -> b.score = v, b -> b.score).add().build();

        private UUID id;
        private int number;
        private Pontuacao score = new Pontuacao();
        private transient Ref<EntityStore> ref;
        private transient Holder<EntityStore> unloadedInventory;
        private transient boolean hasSpawned;
        private transient double readyAt;
        private transient double thinkAt;
        private transient double hitAt;
        private transient double rangedUntil;
        private transient Vector3d fallback;
        private transient double roamUntil;
        private transient Vector3d movementOrigin;
        private transient double movementSince;
        private transient Vector3d recoveryGoal;
        private transient double recoveryUntil;
        private transient Ref<EntityStore> target;
        private transient Ref<EntityStore> attacker;
        private transient double reactUntil;
        private final transient BotCombat.RetreatProgress retreatProgress = new BotCombat.RetreatProgress();
        private transient Ref<EntityStore> breakoutTarget;
        private transient double breakoutUntil;
        private transient Vector3d targetSample;
        private transient double targetSampleAt;
        private transient Vector3d lastSeen;
        private transient double lastSeenAt;
        private transient BotHookshot.Aim hookAim;
        private transient double hookAt;
        private transient double travelUntil;
        private transient Vector3d glide;
        private transient double buildAt;
        private transient BotEquipment.Task equipment = new BotEquipment.Task();

        public UUID id() { return id; }
        public String name() { return "Bot " + number; }
        public Pontuacao score() { return score; }
        public Ref<EntityStore> ref() { return ref; }
    }

    public static final class Body implements Component<EntityStore> {
        final Bot bot;
        public Body() { this(null); }
        private Body(Bot bot) { this.bot = bot; }
        IslandWorldGenerator.Site takeHookLanding(int x, int y, int z) {
            var aim = bot == null ? null : bot.hookAim;
            if (aim == null || aim.x() != x || aim.y() != y || aim.z() != z) return null;
            bot.hookAim = null;
            return aim.landing();
        }
        @Override public Body clone() { return new Body(bot); }
    }

    private final List<Bot> bots = new ArrayList<>();
    private UUID match;
    private double time;
    private double spawnAt;
    private int decisionCursor;
    private boolean spawnPending;

    public static MatchBots get(Store<EntityStore> store) {
        return store.getResource(PvPArenaPlugin.instance.botRosterType);
    }

    public static Bot body(Ref<EntityStore> ref, Store<EntityStore> store) {
        var body = store.getComponent(ref, PvPArenaPlugin.instance.botBodyType);
        return body == null ? null : body.bot;
    }

    public static void onDeath(Ref<EntityStore> ref, Store<EntityStore> store) {
        var bot = body(ref, store);
        if (bot != null && bot.ref == ref) {
            bot.ref = null;
            bot.readyAt = get(store).time + 5;
        }
    }

    public List<Bot> bots() { return java.util.Collections.unmodifiableList(bots); }

    public void begin(Store<EntityStore> store, UUID newMatch) {
        stop(store);
        bots.clear();
        match = newMatch;
        decisionCursor = 0;
        spawnPending = false;
        spawnAt = time;
    }

    public void stop(Store<EntityStore> store) {
        for (var bot : bots) {
            if (bot.ref != null && bot.ref.isValid()) store.removeEntity(bot.ref, RemoveReason.REMOVE);
            bot.ref = null;
        }
    }

    @Override public MatchBots clone() {
        var copy = new MatchBots();
        copy.match = match;
        for (var bot : bots) {
            var saved = new Bot();
            saved.id = bot.id;
            saved.number = bot.number;
            saved.score = (Pontuacao) bot.score.clone();
            copy.bots.add(saved);
        }
        return copy;
    }

    public static final class Clock extends TickingSystem<EntityStore> {
        @Override public void tick(float dt, int index, Store<EntityStore> store) {
            var config = GameManager.getConfig(store);
            if (!config.iniciado() || config.extras().botCount() == 0) return;
            var world = store.getExternalData().getWorld();
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator) || world.getPlayerRefs().isEmpty()) return;
            var roster = get(store);
            var matchId = config.matchId();
            world.execute(() -> {
                if (!config.iniciado() || !Objects.equals(config.matchId(), matchId)) return;
                if (!Objects.equals(roster.match, matchId)) roster.begin(store, matchId);
                roster.tick(dt, world, store, config);
            });
        }
    }

    public static final class Retaliation extends DamageEventSystem {
        @Override public Query<EntityStore> getQuery() {
            return PvPArenaPlugin.instance.botBodyType;
        }

        @Override public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getInspectDamageGroup();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            if (damage.isCancelled() || damage.getAmount() <= 0 || !(damage.getSource() instanceof Damage.EntitySource source)
                || !GameManager.getConfig(store).iniciado()) return;
            var attacker = source.getRef();
            var actor = chunk.getReferenceTo(index);
            if (attacker == null || !attacker.isValid() || attacker.getStore() != store || attacker.equals(actor)) return;
            var bot = body(actor, store);
            if (bot == null || !actor.equals(bot.ref)) return;
            bot.attacker = attacker;
            double now = get(store).time;
            bot.reactUntil = now + 4;
            bot.thinkAt = now;
            bot.equipment.interrupt(now);
            bot.recoveryGoal = null;
        }
    }

    public static final class PreserveOnUnload extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return PvPArenaPlugin.instance.botBodyType; }

        @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason reason, Store<EntityStore> store,
                                            CommandBuffer<EntityStore> buffer) {}

        @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason reason, Store<EntityStore> store,
                                             CommandBuffer<EntityStore> buffer) {
            if (reason != RemoveReason.UNLOAD) return;
            var bot = body(ref, store);
            if (bot == null || !ref.equals(bot.ref) || store.getComponent(ref, DeathComponent.getComponentType()) != null) return;
            var inventory = EntityStore.REGISTRY.newHolder();
            for (var type : InventoryComponent.EVERYTHING) saveInventory(type, store, ref, inventory);
            bot.unloadedInventory = inventory;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends InventoryComponent> void saveInventory(ComponentType<EntityStore, T> type,
            Store<EntityStore> store, Ref<EntityStore> ref, Holder<EntityStore> inventory) {
        var contents = store.getComponent(ref, type);
        if (contents != null) inventory.putComponent(type, (T) contents.clone());
    }

    private static <T extends InventoryComponent> void restoreInventory(ComponentType<EntityStore, T> type,
            Store<EntityStore> store, Ref<EntityStore> ref, Holder<EntityStore> inventory) {
        var contents = inventory.getComponent(type);
        if (contents != null) store.putComponent(ref, type, contents);
    }

    private void tick(float dt, World world, Store<EntityStore> store, PvPConfig config) {
        time += dt;
        if (!spawnPending && time >= spawnAt) {
            spawnAt = time + 0.55;
            var candidate = bots.stream().filter(b -> (b.ref == null || !b.ref.isValid()) && time >= b.readyAt)
                .findFirst().orElse(null);
            if (candidate == null && bots.size() < config.extras().botCount()) {
                candidate = new Bot();
                candidate.id = UUID.randomUUID();
                candidate.number = bots.size() + 1;
                candidate.score.reset(match);
                bots.add(candidate);
                MatchTeams.get(store).enroll(candidate.id, config);
                Hud.refresh(world);
            }
            if (candidate != null) prepareSpawn(world, store, candidate, config);
        }
        int remaining = DECISIONS_PER_TICK;
        for (int inspected = 0; inspected < bots.size() && remaining > 0; inspected++) {
            if (decisionCursor >= bots.size()) decisionCursor = 0;
            var bot = bots.get(decisionCursor++);
            if (bot.ref == null || !bot.ref.isValid()) continue;
            if (store.getComponent(bot.ref, DeathComponent.getComponentType()) != null) {
                bot.ref = null;
                bot.readyAt = time + 5;
                continue;
            }
            if (time < bot.thinkAt) continue;
            int difficulty = Math.clamp(config.extras().botDifficulty(), 1, 5);
            bot.thinkAt = time + (1.15 - difficulty * .15) * ThreadLocalRandom.current().nextDouble(.85, 1.15);
            remaining--;
            decide(world, store, bot, config, difficulty);
        }
    }

    private void prepareSpawn(World world, Store<EntityStore> store, Bot bot, PvPConfig config) {
        var matchId = match;
        spawnPending = true;
        IslandSpawns.findBotSpawn(world, store, bot.number, bot.hasSpawned)
            .whenCompleteAsync((site, failure) -> {
                if (!Objects.equals(match, matchId)) return;
                spawnPending = false;
                if (!world.isAlive() || !config.iniciado() || !Objects.equals(config.matchId(), matchId)) return;
                if (failure != null) {
                    PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                        .log("Falha ao preparar o nascimento de %s em %s", bot.name(), world.getName());
                }
                if (site == null || !IslandSpawns.active(world, site) || !IslandSpawns.safe(world, site)
                    || IslandSpawns.occupied(world, site)) {
                    bot.readyAt = time + 5;
                    return;
                }
                spawn(world, store, bot, config, site);
            }, world);
    }

    private void spawn(World world, Store<EntityStore> store, Bot bot, PvPConfig config, IslandWorldGenerator.Site site) {
        var npc = NPCPlugin.get();
        int index = Math.floorMod(match.hashCode() + bot.number - 1, APPEARANCES.size());
        int role = npc.getIndex(APPEARANCES.get(index));
        if (role < 0) role = npc.getIndex(ROLE);
        var position = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
        var result = role < 0 ? null : npc.spawnEntity(store, role, position, new Rotation3f(), null,
            (entity, holder, accessor) -> {
                holder.putComponent(PvPArenaPlugin.instance.botBodyType, new Body(bot));
                holder.putComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
                holder.putComponent(Nameplate.getComponentType(), new Nameplate(bot.name()));
            }, null);
        if (result == null) {
            bot.readyAt = time + 5;
            return;
        }
        bot.ref = result.left();
        var unloaded = bot.unloadedInventory;
        if (unloaded != null) {
            for (var type : InventoryComponent.EVERYTHING) restoreInventory(type, store, bot.ref, unloaded);
            bot.unloadedInventory = null;
        }
        if (!bot.hasSpawned) {
            IslandSpawns.giveLoadout(store, bot.ref);
        }
        BotEquipment.equip(store, bot.ref);
        bot.hasSpawned = true;
        bot.hitAt = time + CombatCadence.interval(1, config.extras().botCombatSpeedPercent());
        bot.rangedUntil = time;
        bot.fallback = null;
        bot.roamUntil = time;
        bot.movementOrigin = null;
        bot.recoveryGoal = null;
        bot.recoveryUntil = time;
        bot.target = null;
        bot.attacker = null;
        bot.reactUntil = 0;
        bot.retreatProgress.reset();
        bot.breakoutTarget = null;
        bot.breakoutUntil = 0;
        bot.targetSample = null;
        bot.lastSeen = null;
        bot.hookAt = time;
        bot.travelUntil = time;
        bot.hookAim = null;
        bot.glide = null;
        bot.buildAt = time;
        if (unloaded == null && config.extras().botGlider()) {
            BotEquipment.inventory(store, bot.ref).addItemStack(new ItemStack("Glider_Scrap"));
        }
        bot.equipment = new BotEquipment.Task();
        applyPermanentModifiers(store, bot.ref, config);
    }

    private static void applyPermanentModifiers(Store<EntityStore> store, Ref<EntityStore> ref, PvPConfig config) {
        int healthPercent = Math.clamp(config.extras().botHealthPercent(), -90, 300);
        int speedPercent = config.extras().botSpeedPercent();
        int health = DefaultEntityStatTypes.getHealth();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        if (healthPercent != 0 && stats != null) {
            stats.putModifier(health, "killnerdado:bot_base_health",
                new StaticModifier(ModifierTarget.MAX, CalculationType.MULTIPLICATIVE, 1 + healthPercent / 100f));
        }
        GameManager.applyEffects(ref, store, config);
        if (stats != null) stats.maximizeStatValue(health);
        if (speedPercent != 0) {
            var assets = EntityEffect.getAssetMap();
            int index = assets.getIndex("PvP_Competitor_Speed_" + (speedPercent < 0 ? "Minus_" : "Plus_") + Math.abs(speedPercent));
            var effect = index < 0 ? null : assets.getAsset(index);
            if (effect != null) {
                store.ensureAndGetComponent(ref, EffectControllerComponent.getComponentType()).addInfiniteEffect(ref, index, effect, store);
                var npc = store.getComponent(ref, NPCComponent.getComponentType());
                if (npc != null) npc.invalidateCachedHorizontalSpeedMultiplier();
            }
        }
    }

    private void decide(World world, Store<EntityStore> store, Bot bot, PvPConfig config, int difficulty) {
        var actor = bot.ref;
        var transform = store.getComponent(actor, TransformComponent.getComponentType());
        var marked = MarkedEntitySupport.get(actor, store);
        if (transform == null || marked == null) return;
        var position = transform.getPosition();
        if (position.y < 0) {
            DamageSystems.executeDamage(actor, store, new Damage(Damage.NULL_SOURCE, DamageCause.OUT_OF_WORLD, 10_000));
            return;
        }

        if (bot.glide != null) {
            if (time < bot.travelUntil && position.y > bot.glide.y() + .25 && position.distanceSquared(bot.glide) > 1.25) return;
            var npc = store.getComponent(actor, NPCComponent.getComponentType());
            npc.getRole().setActiveMotionController(actor, npc, "Walk", store);
            bot.glide = null;
            bot.travelUntil = time;
        }
        if (time < bot.travelUntil) return;

        var arena = ArenaRace.get(store);
        Vector3dc goal = arena.guideTarget(bot.id);
        double priority = arena.botPriority(bot.id, config);
        var encounter = breakout(store, bot, config, transform);
        if (encounter == null) encounter = reaction(store, bot, config, transform);
        boolean defending = encounter != null;
        boolean needsWeapon = !BotEquipment.hasMelee(store, actor);
        if (!defending) encounter = chooseEncounter(store, bot, config, transform, priority, difficulty);
        if (needsWeapon && !defending && encounter != null && !encounter.retreat()) encounter = null;
        var target = encounter == null ? null : encounter.target();
        if (encounter != null && encounter.retreat()) {
            bot.equipment.interrupt(time);
            var threats = nearbyThreats(store, bot, config, transform, encounter);
            var escape = BotCombat.retreat(world, position, threats.stream().map(Threat::position).toList());
            boolean stalled = bot.retreatProgress.stalled(position, escape, time);
            boolean canCounter = defending || config.extras().botAggression() > 0;
            var counter = canCounter && (escape == null || stalled)
                ? counterTarget(world, store, bot, config, position, threats) : null;
            if (counter == null) {
                marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
                marked.setMarkedEntity(RANGED_TARGET, null);
                bot.target = target;
                bot.lastSeen = null;
                bot.movementOrigin = null;
                marked.getStoredPosition(0).set(escape == null ? position : escape);
                return;
            }
            bot.retreatProgress.reset();
            bot.breakoutTarget = counter;
            bot.breakoutUntil = time + 4.5;
            bot.recoveryGoal = null;
            target = counter;
            defending = true;
        }
        var detour = new BotEquipment.Detour(priority > .2 ? goal : null, arena.secondsRemaining(), priority >= 2.75);
        Vector3dc gearGoal = null;
        if (target != null && !defending && priority < 2.75
            && (bot.equipment.plan != null || !BotEquipment.armed(store, actor))) {
            var opponent = store.getComponent(target, TransformComponent.getComponentType());
            var npc = store.getComponent(target, NPCComponent.getComponentType());
            boolean immediateDanger = position.distanceSquared(opponent.getPosition()) <= 12 * 12
                && (Competitor.belongs(target, store) || (npc != null && IslandHunters.ROLE.equals(npc.getRoleName())));
            if (!immediateDanger) {
                gearGoal = BotEquipment.lookForSupplies(world, store, actor, position, bot.equipment, time,
                    config.extras().botMining(), config.extras().botRanged(), detour);
                if (gearGoal != null) target = null;
            }
        }
        var previousTarget = bot.target;
        bot.target = target;
        marked.setMarkedEntity(RANGED_TARGET, null);
        if (target != null) {
            bot.equipment.interrupt(time);
            var targetPosition = store.getComponent(target, TransformComponent.getComponentType()).getPosition();
            double distance = position.distanceSquared(targetPosition);
            int cadence = config.extras().botCombatSpeedPercent();
            if (distance < 21 * 21 && (distance <= 4.5 * 4.5 || config.extras().botRanged())) {
                bot.thinkAt = Math.min(bot.thinkAt, time + CombatCadence.interval(.48 - difficulty * .045, cadence));
            }
            boolean bowRange = config.extras().botRanged() && distance > 4.5 * 4.5 && distance < 21 * 21;
            if (bowRange && time >= bot.hitAt) {
                var aim = aimedPosition(bot, previousTarget, targetPosition, distance);
                if (BotActions.shoot(world, store, actor, position, aim)
                    || (aim != targetPosition && BotActions.shoot(world, store, actor, position, targetPosition))) {
                    bot.hitAt = time + CombatCadence.interval(2.2 - .18 * difficulty, cadence);
                    bot.rangedUntil = bot.hitAt + .15;
                } else {
                    bot.rangedUntil = time;
                }
            }
            bot.targetSample = new Vector3d(targetPosition);
            bot.targetSampleAt = time;
            if (distance <= 2.65 * 2.65 && time >= bot.hitAt) {
                bot.hitAt = time + CombatCadence.interval(1.5 - .18 * difficulty, cadence);
                BotEquipment.equip(store, actor);
                playMeleeAnimation(store, actor);
                if (ThreadLocalRandom.current().nextDouble() < .53 + .09 * difficulty) {
                    float damage = BotEquipment.attackDamage(store, actor, difficulty);
                    DamageSystems.executeDamage(target, store, new Damage(new Damage.EntitySource(actor), DamageCause.PHYSICAL, damage));
                }
            }
            bot.lastSeen = new Vector3d(targetPosition);
            bot.lastSeenAt = time;
            goal = targetPosition;
            if (bowRange && time < bot.rangedUntil && target.equals(previousTarget)) {
                marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
                marked.setMarkedEntity(RANGED_TARGET, target);
                bot.movementOrigin = null;
                return;
            }
            if (distance < 2.15 * 2.15 && Math.abs(position.y - targetPosition.y) < 1.1) {
                marked.getStoredPosition(0).set(position);
                marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, target);
                bot.movementOrigin = null;
                return;
            }
        } else if (gearGoal != null) {
            goal = gearGoal;
        } else if (!needsWeapon && bot.lastSeen != null && priority < 1.45 && time - bot.lastSeenAt < 3
            && position.distanceSquared(bot.lastSeen) > 4) {
            goal = bot.lastSeen;
        } else {
            var gear = BotEquipment.lookForSupplies(world, store, actor, position, bot.equipment, time,
                config.extras().botMining(), config.extras().botRanged(), detour);
            if (gear != null) goal = gear;
            else if (needsWeapon) goal = null;
        }
        marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
        if (goal == null) goal = roam(world, bot, position);
        var destination = movementGoal(world, bot, position, goal);
        if (config.extras().botHookshot() && time >= bot.hookAt && position.distanceSquared(destination) >= 49) {
            bot.hookAt = time + 3;
            bot.hookAim = BotHookshot.fire(world, store, actor, position, destination);
            if (bot.hookAim != null) {
                bot.travelUntil = time + 1.55;
                marked.getStoredPosition(0).set(position);
                return;
            }
        }
        if (config.extras().botGlider() && destination.y() < position.y - 4 && time >= bot.travelUntil) {
            var inventory = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            short slot = BotEquipment.best(inventory, "Glider_Scrap"::equals);
            var landing = slot < 0 ? null : BotActions.glideTarget(world, position, destination);
            var npc = store.getComponent(actor, NPCComponent.getComponentType());
            if (landing != null && npc.getRole().setActiveMotionController(actor, npc, "Fly", store)) {
                var glider = inventory.getItemStack(slot);
                inventory.replaceItemStackInSlot(slot, glider, glider.withDurability(Math.max(0, glider.getDurability() - 1)));
                bot.glide = landing;
                bot.travelUntil = time + 3 + position.distance(landing) / 2;
                destination = landing;
            }
        }
        if (config.extras().botBuilding() && bot.glide == null && time >= bot.buildAt
            && BotActions.bridgeStep(world, store, actor, position, destination)) bot.buildAt = time + 3;
        marked.getStoredPosition(0).set(destination);
    }

    private static void playMeleeAnimation(Store<EntityStore> store, Ref<EntityStore> actor) {
        var weapon = BotEquipment.armed(store, actor) ? InventoryComponent.getItemInHand(store, actor) : null;
        BotActions.playWeaponAnimation(store, actor, weapon, "Default", "SwingRight");
    }

    private record Encounter(Ref<EntityStore> target, boolean retreat, boolean visible) {}
    private record Threat(Ref<EntityStore> target, Vector3d position, boolean visible) {}

    private static boolean validOpponent(Store<EntityStore> store, Bot bot, PvPConfig config,
                                         TransformComponent origin, Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid() || ref.getStore() != store || ref.equals(bot.ref)
            || store.getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var other = store.getComponent(ref, TransformComponent.getComponentType());
        if (other == null) return false;
        return !Competitor.belongs(ref, store) || (!MatchTeams.allies(store, config, bot.ref, ref)
            && !WorkshopCombat.isProtected(store, origin) && !WorkshopCombat.isProtected(store, other)
            && (store.getComponent(ref, PlayerRef.getComponentType()) == null
                || PositionCache.IS_VALID_PLAYER.test(ref, store)));
    }

    private Encounter breakout(Store<EntityStore> store, Bot bot, PvPConfig config, TransformComponent origin) {
        var target = bot.breakoutTarget;
        if (time >= bot.breakoutUntil || !validOpponent(store, bot, config, origin, target)) return null;
        var sight = PositionCache.get(bot.ref, store);
        var other = store.getComponent(target, TransformComponent.getComponentType());
        if (sight == null || origin.getPosition().distanceSquared(other.getPosition()) > 25 * 25
            || !sight.hasLineOfSight(bot.ref, target, store)) return null;
        return new Encounter(target, false, true);
    }

    private static List<Threat> nearbyThreats(Store<EntityStore> store, Bot bot, PvPConfig config,
                                              TransformComponent origin, Encounter encounter) {
        var nearby = new ArrayList<Ref<EntityStore>>();
        IslandSpawns.collectNearby(store, origin.getPosition(), 20, nearby, true);
        var opponents = new ArrayList<Threat>();
        var selected = encounter.target();
        var selectedPosition = store.getComponent(selected, TransformComponent.getComponentType()).getPosition();
        opponents.add(new Threat(selected, new Vector3d(selectedPosition), encounter.visible()));
        var sight = PositionCache.get(bot.ref, store);
        if (sight == null) return opponents;
        var seen = new java.util.HashSet<Ref<EntityStore>>();
        seen.add(selected);
        for (var ref : nearby) {
            if (!seen.add(ref) || !validOpponent(store, bot, config, origin, ref) || !Competitor.belongs(ref, store)) continue;
            var other = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            if (Math.abs(other.y() - origin.getPosition().y()) <= 7 && sight.hasLineOfSight(bot.ref, ref, store)) {
                opponents.add(new Threat(ref, new Vector3d(other), true));
            }
        }
        return opponents;
    }

    private static Ref<EntityStore> counterTarget(World world, Store<EntityStore> store, Bot bot, PvPConfig config,
                                                   Vector3dc position, List<Threat> threats) {
        Ref<EntityStore> best = null;
        double lowestRisk = Double.POSITIVE_INFINITY;
        var inventory = InventoryComponent.getCombined(store, bot.ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        boolean ranged = config.extras().botRanged() && BotEquipment.best(inventory, BotEquipment::isBow) >= 0
            && BotEquipment.best(inventory, BotActions.ARROW::equals) >= 0;
        for (var threat : threats) {
            double distance = position.distance(threat.position());
            if (!threat.visible() || distance > 20
                || (!(ranged && distance > 4.5) && !BotCombat.canApproach(world, position, threat.position()))) continue;
            double risk = BotCombat.assess(store, threat.target(), config, false, distance).power() * (1 + distance * .06);
            if (risk < lowestRisk) {
                lowestRisk = risk;
                best = threat.target();
            }
        }
        return best;
    }

    private Encounter reaction(Store<EntityStore> store, Bot bot, PvPConfig config, TransformComponent transform) {
        var attacker = bot.attacker;
        if (time >= bot.reactUntil || !validOpponent(store, bot, config, transform, attacker)) return null;
        var other = store.getComponent(attacker, TransformComponent.getComponentType());
        var sight = PositionCache.get(bot.ref, store);
        double distance = transform.getPosition().distance(other.getPosition());
        boolean visible = distance <= 32 && sight != null && sight.hasLineOfSight(bot.ref, attacker, store);
        var own = BotCombat.assess(store, bot.ref, config, true, distance);
        return new Encounter(attacker, !visible || own.outmatchedBy(BotCombat.assess(store, attacker, config, false, distance),
            config.extras().botAggression()), visible);
    }

    private Encounter chooseEncounter(Store<EntityStore> store, Bot bot, PvPConfig config,
                                      TransformComponent actorPosition, double arenaPriority, int difficulty) {
        var position = actorPosition.getPosition();
        var sight = PositionCache.get(bot.ref, store);
        if (sight == null) return null;
        double aggression = Math.clamp(config.extras().botAggression(), 0, 100) / 100.0;
        double range = 16 + difficulty * 5;
        boolean killsMatter = GameManager.VictoryMode.of(config) != GameManager.VictoryMode.RACE;
        boolean hunt = config.extras().hunts();
        boolean creaturesMatter = hunt || (killsMatter && config.countNonPlayerKills());
        var nearby = new ArrayList<Ref<EntityStore>>();
        IslandSpawns.collectNearby(store, position, range, nearby, true);
        Ref<EntityStore> best = null;
        boolean retreat = false;
        BotCombat.Profile ownNear = null;
        BotCombat.Profile ownFar = null;
        double bestUtility = arenaPriority;
        boolean protectedOrigin = WorkshopCombat.isProtected(store, actorPosition);
        for (var ref : nearby) {
            if (!ref.isValid() || ref.equals(bot.ref) || store.getComponent(ref, DeathComponent.getComponentType()) != null) continue;
            var other = store.getComponent(ref, TransformComponent.getComponentType());
            if (other == null || Math.abs(other.getPosition().y - position.y) > 12) continue;
            var role = store.getComponent(ref, NPCComponent.getComponentType());
            boolean competitor = Competitor.belongs(ref, store);
            double distance = position.distance(other.getPosition());
            boolean avoid = false;
            double utility;
            if (competitor) {
                if (MatchTeams.allies(store, config, bot.ref, ref)
                    || protectedOrigin || WorkshopCombat.isProtected(store, other)
                    || (store.getComponent(ref, PlayerRef.getComponentType()) != null
                        && !PositionCache.IS_VALID_PLAYER.test(ref, store))) continue;
                if (distance < 5 && ownNear == null) ownNear = BotCombat.assess(store, bot.ref, config, true, 0);
                if (distance >= 5 && ownFar == null) ownFar = BotCombat.assess(store, bot.ref, config, true, 5);
                var own = distance < 5 ? ownNear : ownFar;
                avoid = own.outmatchedBy(BotCombat.assess(store, ref, config, false, distance), config.extras().botAggression());
                if (avoid ? distance > 18 : aggression == 0) continue;
                utility = aggression * (killsMatter ? 2.3 : 1.45);
                if (distance <= 4.5) utility += 3;
            } else {
                if (!creaturesMatter || role == null || !IslandCreatures.isEligible(role.getRoleName())) continue;
                boolean contractTarget = role.getRoleName().equals(bot.score.huntTarget());
                if (!contractTarget && !(killsMatter && config.countNonPlayerKills()) && !bot.score.huntTarget().isEmpty()) continue;
                var health = store.getComponent(ref, com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap.getComponentType());
                var hp = health == null ? null : health.get(com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes.getHealth());
                double reward = hp == null ? 0 : dev.pvparena.state.CombatEffects.of(bot.score, config)
                    .creaturePoints(hp.getMax(), config.creaturePointsHp());
                double risk = hp == null ? 0 : Math.max(0, hp.get()) / (20 + 12.0 * difficulty);
                utility = (contractTarget ? 1.7 : .85) + Math.min(1.2, reward / (1 + risk));
            }
            utility *= 1 - Math.min(1, distance / range) * .8;
            if (avoid) utility = Math.max(utility, 4.5 - distance * .15);
            if (ref.equals(bot.target)) utility += Math.min(.22, utility * .18);
            if (utility > bestUtility && sight.hasLineOfSight(bot.ref, ref, store)) {
                bestUtility = utility;
                best = ref;
                retreat = avoid;
            }
        }
        if (hunt && bot.score.huntTarget().isEmpty() && best != null && !Competitor.belongs(best, store)) {
            var role = store.getComponent(best, NPCComponent.getComponentType());
            bot.score.huntTarget(role.getRoleName());
        }
        return best == null ? null : new Encounter(best, retreat, true);
    }

    private Vector3dc aimedPosition(Bot bot, Ref<EntityStore> previous, Vector3d position, double distanceSquared) {
        double elapsed = time - bot.targetSampleAt;
        if (!bot.target.equals(previous) || bot.targetSample == null || elapsed < .05 || elapsed > 1.5) return position;
        var velocity = new Vector3d(position).sub(bot.targetSample).div(elapsed);
        velocity.y = 0;
        if (velocity.lengthSquared() > 81) return position;
        return new Vector3d(position).fma(Math.sqrt(distanceSquared) / 43, velocity);
    }

    private Vector3dc roam(World world, Bot bot, Vector3d position) {
        if (bot.fallback == null || position.distanceSquared(bot.fallback) < 4 || time >= bot.roamUntil) {
            bot.roamUntil = time + 6;
            bot.fallback = IslandSpawns.patrolPoint(world, position);
        }
        return bot.fallback == null ? position : bot.fallback;
    }

    private Vector3dc movementGoal(World world, Bot bot, Vector3d position, Vector3dc goal) {
        var destination = stepToward(world, position, goal);
        if (bot.recoveryGoal != null && time < bot.recoveryUntil && position.distanceSquared(bot.recoveryGoal) > 1) {
            return bot.recoveryGoal;
        }
        if (bot.movementOrigin == null || position.distanceSquared(bot.movementOrigin) > 1
            || position.distanceSquared(goal) <= 1) {
            bot.movementOrigin = new Vector3d(position);
            bot.movementSince = time;
        } else if (time - bot.movementSince >= 2.5) {
            bot.movementSince = time;
            bot.recoveryGoal = IslandSpawns.patrolPoint(world, position);
            bot.recoveryUntil = time + 2.5;
            if (bot.recoveryGoal != null) return bot.recoveryGoal;
        }
        return destination;
    }

    private static Vector3dc stepToward(World world, Vector3d position, Vector3dc target) {
        if (position.distanceSquared(target) <= 8 * 8 && Math.abs(position.y - target.y()) <= 3) return target;
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var waypoint = generator.botWaypoint((int) world.getWorldConfig().getSeed(), position, target);
        return waypoint == null ? target : waypoint;
    }
}
