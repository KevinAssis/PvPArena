package dev.pvparena.world;

import java.util.ArrayList;
import java.util.HashMap;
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
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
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
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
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
    private static final String DAGGER_GUARD = "PvPDaggerGuard";
    private static final String SWORD_GUARD = "PvPSwordGuard";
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
        private transient Holder<EntityStore> retainedInventory;
        private transient boolean hasSpawned;
        private transient double readyAt;
        private transient double thinkAt;
        private transient double hitAt;
        private transient double rangedUntil;
        private transient Vector3d fallback;
        private transient double roamUntil;
        private transient Vector3d movementOrigin;
        private final transient BotSearch.Progress progress = new BotSearch.Progress();
        private transient double movementSince;
        private transient BotSearch.Detour recovery;
        private transient int recoveryStep;
        private transient Vector3d lastStall;
        private transient double retryUntil;
        private transient double recoveryUntil;
        private transient Vector3d lastWaypoint;
        private final transient HashMap<IslandScatter.Link, Double> closedLinks = new HashMap<>();
        private transient IslandScatter.Link crossing;
        private transient Vector3d navigationGoal;
        private transient BotLadder.Route ladderRoute;
        private transient double ladderSearchAt;
        private transient BotLadder.Route recentLadder;
        private transient double ladderAgain;
        private transient double terrainAt;
        private transient BotLadder.Traversal ladder;
        private transient Ref<EntityStore> target;
        private transient Ref<EntityStore> attacker;
        private transient BotRunes runes = new BotRunes();
        private transient double reactUntil;
        private transient Ref<EntityStore> helping;
        private transient double helpUntil;
        private transient String assignment;
        private transient Ref<EntityStore> shooter;
        private transient double shotAt;
        private transient double guardAfter;
        private final transient BotCombat.RetreatProgress retreatProgress = new BotCombat.RetreatProgress();
        private final transient BotCombat.Pursuit pursuit = new BotCombat.Pursuit();
        private transient Ref<EntityStore> blockedRival;
        private transient Ref<EntityStore> breakoutTarget;
        private transient double breakoutUntil;
        private transient Vector3d targetSample;
        private transient double targetSampleAt;
        private transient double targetSampleDistance;
        private transient Vector3d lastSeen;
        private transient double lastSeenAt;
        private transient double withdrawingUntil;
        private transient double contractSeenAt;
        private transient double rearmUntil;
        private transient BotHookshot.Aim hookAim;
        private transient double hookAt;
        private transient double travelUntil;
        private transient double stationAt;
        private transient double objectiveStationAt;
        private transient Vector3dc reportedSurvey;
        private transient IslandTransit.BotTrip station;
        private final transient BotWorkshopRoutes workshopRoutes = new BotWorkshopRoutes();
        private transient double waterAgain;
        private transient boolean waterFlight;
        private transient Vector3d glide;
        private transient double buildAt;
        private final transient BotOpponent.History opponents = new BotOpponent.History();
        private final transient BotMemory memory = new BotMemory();
        private transient BotEquipment.Task equipment = new BotEquipment.Task();

        private final transient BotCombatLog.Decisions decisions = new BotCombatLog.Decisions();

        int number() { return number; }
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

    private record Attack(Ref<EntityStore> source, double until) {}
    private final HashMap<Ref<EntityStore>, Attack> attacks = new HashMap<>();
    private final BotStrategy.Board board = new BotStrategy.Board();
    private final List<Bot> bots = new ArrayList<>();
    private UUID match;
    private double time;
    private double spawnAt;
    private double objectiveTerrainAt;
    private int decisionCursor;
    private int routeLoadsRemaining;
    private boolean spawnPending;

    public static MatchBots get(Store<EntityStore> store) {
        return store.getResource(PvPArenaPlugin.instance.botRosterType);
    }

    public static Bot body(Ref<EntityStore> ref, Store<EntityStore> store) {
        var body = store.getComponent(ref, PvPArenaPlugin.instance.botBodyType);
        return body == null ? null : body.bot;
    }

    public static void onDeath(Ref<EntityStore> ref, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
        var bot = body(ref, store);
        if (bot != null && bot.ref == ref) {
            var location = store.getComponent(ref, TransformComponent.getComponentType());
            if (location != null) bot.memory.remember(BotMemory.Kind.DANGER, location.getPosition(), 0, get(store).time);
            bot.retainedInventory = BotDeath.inventory(store, ref, buffer, location);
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
        attacks.clear();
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
            return Query.or(PlayerRef.getComponentType(), PvPArenaPlugin.instance.botBodyType);
        }

        @Override public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getInspectDamageGroup();
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            var config = GameManager.getConfig(store);
            if (damage.isCancelled() || !(damage.getSource() instanceof Damage.EntitySource source)
                || !config.iniciado()) return;
            var attacker = source.getRef();
            var actor = chunk.getReferenceTo(index);
            if (attacker == null || !attacker.isValid() || attacker.getStore() != store || attacker.equals(actor)) return;
            if (damage.getAmount() > 0 && config.extras().botCount() > 0 && MatchTeams.enabled(config)
                && Competitor.belongs(attacker, store) && !MatchTeams.allies(store, config, actor, attacker)) {
                var roster = get(store);
                roster.attacks.put(actor, new Attack(attacker, roster.time + 3.5));
            }
            var bot = body(actor, store);
            if (bot == null || !actor.equals(bot.ref)) return;
            double now = get(store).time;
            boolean projectile = source instanceof Damage.ProjectileSource || damage.getCause().isOrInherits(DamageCause.PROJECTILE);
            if (damage.getAmount() > 0 || Boolean.TRUE.equals(damage.getIfPresentMetaObject(Damage.BLOCKED))) {
                var rival = bot.opponents.forRival(Competitor.idOf(attacker, store));
                if (rival != null) rival.contact(now, projectile);
            }
            if (damage.getAmount() <= 0) return;
            bot.attacker = attacker;
            bot.reactUntil = now + 4;
            if (projectile) {
                bot.shooter = attacker;
                bot.shotAt = now;
            }
            bot.thinkAt = now;
            bot.equipment.interrupt(now);
            bot.recovery = null;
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
            saveInventory(InventoryComponent.AbilitySlots.getComponentType(), store, ref, inventory);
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
        if (!attacks.isEmpty()) attacks.values().removeIf(hit -> hit.until <= time);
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
        routeLoadsRemaining = 6;
        for (int inspected = 0; inspected < bots.size() && remaining > 0; inspected++) {
            if (decisionCursor >= bots.size()) decisionCursor = 0;
            var bot = bots.get(decisionCursor++);
            if (bot.ref == null || !bot.ref.isValid()) continue;
            if (store.getComponent(bot.ref, DeathComponent.getComponentType()) != null) {
                bot.ref = null;
                bot.readyAt = time + 5;
                continue;
            }
            bot.runes.verifyCast(store, bot.ref, time);
            if (bot.ladder != null) {
                var transform = store.getComponent(bot.ref, TransformComponent.getComponentType());
                if (transform != null && bot.ladder.advance(world, store, bot.ref, transform, time)) {
                    var marked = MarkedEntitySupport.get(bot.ref, store);
                    if (marked != null) marked.getStoredPosition(0).set(transform.getPosition());
                    continue;
                }
                var npc = store.getComponent(bot.ref, NPCComponent.getComponentType());
                if (npc != null) npc.getRole().setActiveMotionController(bot.ref, npc, "Walk", store);
                bot.recentLadder = bot.ladder.route;
                bot.ladderAgain = time + (bot.ladder.arrived ? 5 : 12);
                if (bot.ladder.arrived) BotCombatLog.gear(bot.ref, "ladder_arrive", bot.ladder.route.ascending() ? "up" : "down");
                bot.ladder = null;
                bot.movementOrigin = null;
            }
            if (time < bot.thinkAt) continue;
            int difficulty = Math.clamp(config.extras().botDifficulty(), 1, 10);
            int baseDifficulty = Math.min(difficulty, 5);
            bot.thinkAt = time + (1.15 - baseDifficulty * .15) * ThreadLocalRandom.current().nextDouble(.85, 1.15);
            remaining--;
            decide(world, store, bot, config, difficulty);
        }
    }

    private void prepareSpawn(World world, Store<EntityStore> store, Bot bot, PvPConfig config) {
        var matchId = match;
        spawnPending = true;
        IslandSpawns.findBotSpawn(world, store, bot.number, bot.hasSpawned && bot.unloadedInventory == null)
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
            restoreInventory(InventoryComponent.AbilitySlots.getComponentType(), store, bot.ref, unloaded);
            bot.unloadedInventory = null;
        }
        boolean respawn = bot.hasSpawned && unloaded == null;
        if (respawn && bot.retainedInventory != null) {
            for (var type : InventoryComponent.EVERYTHING) restoreInventory(type, store, bot.ref, bot.retainedInventory);
            restoreInventory(InventoryComponent.AbilitySlots.getComponentType(), store, bot.ref, bot.retainedInventory);
            bot.retainedInventory = null;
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
        bot.recovery = null;
        bot.recoveryUntil = time;
        bot.lastStall = null;
        bot.lastWaypoint = null;
        bot.closedLinks.clear();
        bot.crossing = null;
        bot.navigationGoal = null;
        bot.ladderRoute = null;
        bot.ladderSearchAt = time;
        bot.recentLadder = null;
        bot.ladderAgain = time;
        bot.ladder = null;
        bot.terrainAt = time;
        bot.target = null;
        bot.attacker = null;
        bot.reactUntil = 0;
        bot.withdrawingUntil = 0;
        bot.helping = null;
        bot.assignment = null;
        bot.shooter = null;
        bot.guardAfter = time;
        bot.retreatProgress.reset();
        bot.pursuit.reset();
        bot.blockedRival = null;
        bot.breakoutTarget = null;
        bot.breakoutUntil = 0;
        bot.targetSample = null;
        bot.lastSeen = null;
        bot.hookAt = time;
        bot.travelUntil = time;
        bot.stationAt = Math.max(time, bot.stationAt);
        bot.workshopRoutes.interrupt();
        bot.station = null;
        bot.reportedSurvey = null;
        bot.waterAgain = time;
        bot.waterFlight = false;
        bot.hookAim = null;
        bot.glide = null;
        bot.buildAt = time;
        if (unloaded == null && config.extras().botGlider()
            && BotEquipment.inventory(store, bot.ref).countItemStacks(s -> "Glider_Scrap".equals(s.getItemId())) == 0) {
            BotEquipment.inventory(store, bot.ref).addItemStack(new ItemStack("Glider_Scrap"));
        }
        var previousEquipment = bot.equipment;
        bot.equipment = new BotEquipment.Task();
        bot.equipment.memory = bot.memory;
        bot.equipment.resumeFurnace(previousEquipment);
        bot.memory.scanAt = time;
        bot.rearmUntil = time + 12;
        applyPermanentModifiers(store, bot.ref, config);
        if (respawn) BotCombatLog.gear(bot.ref, "respawn", "-");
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
        int baseDifficulty = Math.min(difficulty, 5);
        bot.equipment.efficient = difficulty >= 6;
        bot.equipment.working = false;
        int attackBias = config.extras().botAttackBias();
        var actor = bot.ref;
        var transform = store.getComponent(actor, TransformComponent.getComponentType());
        var marked = MarkedEntitySupport.get(actor, store);
        if (transform == null || marked == null) return;
        marked.setMarkedEntity(DAGGER_GUARD, null);
        marked.setMarkedEntity(SWORD_GUARD, null);
        var position = transform.getPosition();
        // Retain the current observation radius while finishing a nearby vein at a chunk edge.
        keepBotAreaActive(world.getChunkStore(), position, bot.equipment.finishMetal == null ? 4 : 8);
        if (!IslandMobility.available(store, actor) || IslandTransit.travelling(store, actor)) return;
        if (bot.workshopRoutes.observe(position, time)) BotCombatLog.gear(actor, "route_learned", "workshop");
        if (time >= bot.waterAgain && config.extras().botGlider()
            && world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands
            && IslandFall.deepInBottomWater(world.getChunkStore(), islands.water(), position)
            && BotEquipment.best(BotEquipment.inventory(store, actor), "Glider_Scrap"::equals) >= 0) {
            bot.waterAgain = time + 25;
            bot.waterFlight = true;
            bot.glide = null;
            bot.station = null;
            bot.travelUntil = time + .4;
            var top = new Vector3d(position.x, com.hypixel.hytale.math.util.ChunkUtil.HEIGHT_MINUS_1, position.z);
            activateTerrain(world, top);
            store.putComponent(actor, com.hypixel.hytale.server.core.modules.entity.teleport.Teleport.getComponentType(),
                com.hypixel.hytale.server.core.modules.entity.teleport.Teleport.createExact(top, transform.getRotation()));
            BotCombatLog.gear(actor, "water_return", "Glider_Scrap");
            return;
        }
        if (position.y < 0) {
            DamageSystems.executeDamage(actor, store, new Damage(Damage.NULL_SOURCE, DamageCause.OUT_OF_WORLD, 10_000));
            return;
        }

        if (bot.glide != null) {
            if (time < bot.travelUntil && position.y > bot.glide.y() + .25 && position.distanceSquared(bot.glide) > 1.25) return;
            var npc = store.getComponent(actor, NPCComponent.getComponentType());
            npc.getRole().setActiveMotionController(actor, npc, "Walk", store);
            bot.glide = null;
            bot.waterFlight = false;
            bot.travelUntil = time;
        }
        if (time < bot.travelUntil) return;

        var arena = ArenaRace.get(store);
        Vector3dc goal = arena.guideTarget(bot.id);
        if (goal != null && time >= objectiveTerrainAt) {
            objectiveTerrainAt = time + 4;
            activateTerrain(world, goal);
            if (arena.carryingArtifact(bot.id) || arena.seekingArtifact(bot.id)) activateTerrain(world, arena.center());
        }
        board.refresh(store, config, time);
        var standing = board.get(bot.id);
        var plan = BotStrategy.plan(arena, bot.id, position, goal, config, standing);
        if (plan == BotStrategy.Plan.FREE && goal != null && arena.kind() != ArenaRace.Kind.RACE
            && config.extras().objectivePoints() > 0 && !bot.waterFlight && !arena.travelLocked(IslandTransit.RACE_LOCK_SECONDS)) {
            plan = objectiveByCrystal(world, store, config, bot, arena, position, goal);
        }
        double priority = plan.priority();
        if (plan == BotStrategy.Plan.FREE) goal = null;
        boolean needsWeapon = !BotEquipment.hasMelee(store, actor);
        if (BotEquipment.recoverInReach(world, store, actor, position, bot.equipment, time)) {
            needsWeapon = false;
            bot.equipment.reconsiderAt = time;
        }
        boolean canShoot = BotEquipment.canShoot(store, actor, config.extras().botRanged());
        BotEquipment.observe(world, store, position, bot.memory, needsWeapon, config.extras().botMining(), time);
        boolean finishingPickup = needsWeapon && bot.equipment.pickupUntil > time;
        if (finishingPickup) bot.thinkAt = Math.min(bot.thinkAt, time + .15);
        boolean rearming = needsWeapon && !canShoot && (time < bot.rearmUntil || finishingPickup)
            && plan.allowsRearm(arena.seekingArtifact(bot.id), standing.winsWith(config.extras().objectivePoints()));
        boolean committed = plan.stayOnCourse() && !rearming;
        // Give every roster member uninterrupted time to prepare unless an objective or a nearby threat intervenes.
        double phase = (time + (bot.number - 1) % 8 * 7) % 85;
        bot.equipment.preparing = config.extras().botMining() && !committed
            && (needsWeapon || phase < 26 || bot.equipment.furnace != null || bot.equipment.surveyGoal != null
                || bot.equipment.surveyWorkshop != null || time < bot.equipment.expeditionUntil || bot.equipment.metalTrip);
        if (committed) bot.equipment.interrupt(time);
        var encounter = breakout(store, bot, config, transform);
        if (encounter == null) encounter = reaction(store, bot, config, transform, difficulty);
        Support support = null;
        String assignment = null;
        if (MatchTeams.enabled(config) && MatchTeams.get(store).team(bot.id) != 0) {
            // Choose individual guard posts on the final approach. Until then every
            // defender uses the same advertised arena for crystal travel.
            if (committed && plan.hold() && position.distanceSquared(arena.center()) < 38 * 38) {
                var post = guardPost(store, bot, arena);
                if (IslandSpawns.safe(world, BotHookshot.site(post))) goal = post;
                assignment = goal.equals(arena.center()) ? "anchor" : "flank";
            }
            if (encounter == null && (!needsWeapon || canShoot) && config.extras().botAggression() > 0
                && attackBias > 0 && !arena.carryingArtifact(bot.id) && (!committed || plan.hold() || arena.seekingArtifact(bot.id))) {
                support = support(store, bot, config, transform, arena, plan, committed);
                if (support != null) {
                    if (support.enemy != null) {
                        var teammate = body(support.ally, store);
                        assignment = teammate != null && teammate.withdrawingUntil > time ? "cover" : "rescue";
                        encounter = new Encounter(support.enemy, false, true);
                        committed = committed && plan.hold();
                    } else {
                        assignment = "escort";
                        goal = support.post;
                        committed = true;
                    }
                    bot.equipment.interrupt(time);
                }
            }
        }
        var ally = support == null ? null : support.ally;
        if (assignment != null && config.extras().botCombatLog()
            && (!assignment.equals(bot.assignment) || !Objects.equals(ally, bot.helping))) {
            BotCombatLog.teamwork(actor, ally, assignment);
        }
        bot.assignment = assignment;
        bot.helping = ally;
        bot.helpUntil = bot.thinkAt + .3;
        boolean defending = encounter != null;
        if (!defending) encounter = chooseEncounter(store, bot, config, transform, plan, difficulty, standing, canShoot);
        if (attackBias < 100 && needsWeapon && !canShoot && !defending && encounter != null && !encounter.retreat()) {
            // Two unarmed rivals sitting on the same objective would otherwise block each other indefinitely.
            if (!committed || position.distanceSquared(store.getComponent(encounter.target(),
                    TransformComponent.getComponentType()).getPosition()) > 2.65 * 2.65) encounter = null;
        }
        var target = encounter == null ? null : encounter.target();
        // A carrier or runner can fire on the move. Only break the route for immediate danger.
        if (committed && encounter != null && encounter.retreat()
            && position.distanceSquared(store.getComponent(target, TransformComponent.getComponentType()).getPosition()) > 36) {
            target = null;
        }
        bot.withdrawingUntil = 0;
        if (target != null && encounter.retreat()) {
            bot.equipment.interrupt(time);
            var threats = nearbyThreats(store, bot, config, transform, encounter);
            boolean seekCover = encounter.visible()
                && BotCombat.rangedWeapon(InventoryComponent.getItemInHand(store, target));
            var enemies = threats.stream().map(Threat::position).toList();
            if (encounter.visible()) bot.memory.remember(BotMemory.Kind.DANGER, enemies.getFirst(), 0, time);
            Vector3dc rescue = needsWeapon && !canShoot && !committed
                ? BotEquipment.escapeSupplies(world, store, actor, position, bot.equipment, time, enemies) : null;
            boolean collecting = rescue == position;
            Vector3dc escape = collecting ? position : BotCombat.retreat(world, position, enemies, rescue != null ? rescue :
                committed ? goal : null, seekCover);
            if (rescue != null) {
                if (!collecting && BotCombat.canApproach(world, position, rescue)) escape = rescue;
                bot.thinkAt = Math.min(bot.thinkAt, time + .16);
            }
            boolean stalled = bot.retreatProgress.stalled(position, escape, time);
            boolean canCounter = attackBias > 0 && (defending || config.extras().botAggression() > 0);
            var counter = canCounter && (escape == null || stalled)
                ? counterTarget(world, store, bot, config, position, threats) : null;
            if (counter == null) {
                bot.withdrawingUntil = bot.thinkAt + .3;
                if (config.extras().botCombatLog()) bot.decisions.record(actor, target,
                    rescue != null ? "rearm" : stalled ? "stalled" : seekCover ? "cover" : "retreat", time);
                if (canCounter && encounter.visible() && !guarding(store, actor)) {
                    var enemy = threats.getFirst().position();
                    double range = position.distanceSquared(enemy);
                    if (time >= bot.hitAt && range <= 2.65 * 2.65) {
                        strike(store, bot, target, baseDifficulty, config.extras().botCombatSpeedPercent());
                    } else if (time >= bot.hitAt && canShoot && range > 4.5 * 4.5 && range < 21 * 21) {
                        shoot(world, store, bot, target, position, enemy, baseDifficulty, config.extras().botCombatSpeedPercent());
                    }
                    bot.thinkAt = BotCombat.nextCheck(time, bot.thinkAt, bot.hitAt, Math.sqrt(range));
                }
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
            bot.recovery = null;
            target = counter;
            defending = true;
        }
        double budget = goal != null ? plan.spareSeconds() + position.distance(goal) / 3 : arena.secondsRemaining();
        var detour = new BotEquipment.Detour(priority > .2 ? goal : null, budget);
        Vector3dc gearGoal = null;
        if (target != null && !defending && !committed && priority < 2.75
            && (bot.equipment.finishes > time || bot.equipment.preparing) && !Competitor.belongs(target, store)) {
            var opponent = store.getComponent(target, TransformComponent.getComponentType());
            var npc = store.getComponent(target, NPCComponent.getComponentType());
            boolean immediateDanger = position.distanceSquared(opponent.getPosition()) <= 12 * 12
                && (Competitor.belongs(target, store) || (npc != null && IslandHunters.ROLE.equals(npc.getRoleName())));
            if (!immediateDanger && position.distanceSquared(opponent.getPosition()) > 16) {
                gearGoal = BotEquipment.lookForSupplies(world, store, actor, position, bot.equipment, time,
                    config.extras().botMining(), config.extras().botRanged(), detour);
                if (gearGoal != null) target = null;
            }
        }
        var previousTarget = bot.target;
        if (target == null || !target.equals(previousTarget) || committed || defending) {
            bot.pursuit.reset();
        } else if (bot.pursuit.stalled(position, store.getComponent(target, TransformComponent.getComponentType()).getPosition(), time)) {
            if (config.extras().botCombatLog()) bot.decisions.record(actor, target, "unreachable", time);
            bot.blockedRival = target;
            bot.lastSeen = null;
            target = null;
        }
        bot.target = target;
        if (target == null && config.extras().botCombatLog()) bot.decisions.record(actor, null, "leave", time);
        marked.setMarkedEntity(RANGED_TARGET, null);
        if (target != null) {
            bot.equipment.interrupt(time);
            var targetPosition = store.getComponent(target, TransformComponent.getComponentType()).getPosition();
            double distance = position.distanceSquared(targetPosition);
            int cadence = config.extras().botCombatSpeedPercent();
            if (distance < 21 * 21 && (distance <= 4.5 * 4.5 || config.extras().botRanged())) {
                double interval = CombatCadence.interval(.48 - baseDifficulty * .045, cadence);
                if (difficulty >= 6 && distance <= 4.5 * 4.5 && time >= bot.hitAt) {
                    // Check the approach again before giving away the first hit at the edge of melee reach.
                    interval = Math.min(interval, .065);
                }
                bot.thinkAt = Math.min(bot.thinkAt, time + interval);
            }
            boolean bowRange = canShoot && distance > 4.5 * 4.5 && distance < 21 * 21;
            if (bowRange && target.equals(previousTarget) && bot.targetSample != null) {
                // Do not start a bow cooldown just before an opponent reaches melee range.
                double dt = time - bot.targetSampleAt;
                if (dt > .05 && dt < 1 && !needsWeapon && distance < 8 * 8
                    && (position.distance(bot.targetSample) - Math.sqrt(distance)) / dt > 3) bowRange = false;
            }
            boolean fleeing = target.equals(previousTarget) && bot.targetSample != null
                && BotCombat.movingAway(position, bot.targetSample, targetPosition, time - bot.targetSampleAt);
            var rival = bot.opponents.forRival(Competitor.idOf(target, store));
            if (rival != null && target.equals(previousTarget) && bot.targetSample != null) {
                double dt = time - bot.targetSampleAt;
                rival.motion(time, dt, fleeing, BotCombat.closingFast(position, bot.targetSample, targetPosition, dt));
                if (difficulty >= 10) rival.trackPursuit(time, dt, Math.sqrt(distance) - bot.targetSampleDistance);
            }
            boolean chase = !committed && rival != null && rival.running(time);
            String guardSlot = !needsWeapon && distance <= 16 * 16 ? guardSlot(store, actor) : null;
            // An archer can switch hands while the arrow is still in flight.
            boolean archer = !committed && bowRange
                && (BotCombat.rangedWeapon(InventoryComponent.getItemInHand(store, target))
                    || (target.equals(bot.shooter) && time - bot.shotAt < 3) || (rival != null && rival.archer(time)));
            boolean rush = archer && guardSlot != null && distance < 16 * 16
                && Math.abs(position.y - targetPosition.y) < 2
                && BotCombat.canApproach(world, position, targetPosition);
            if (rush && distance < 11 * 11) bowRange = false;
            Vector3dc dodge = null;
            if (archer && !rush && target.equals(previousTarget)) {
                double switchInterval = CombatCadence.interval(1.4, cadence);
                int side = ((int) (time / switchInterval) + bot.number) % 2 == 0 ? 1 : -1;
                dodge = BotCombat.sidestep(world, position, targetPosition, side);
                if (dodge == null) dodge = BotCombat.sidestep(world, position, targetPosition, -side);
            }
            boolean guard = guarding(store, actor);
            boolean defend = !committed && !fleeing && guardSlot != null && distance <= 2.65 * 2.65;
            boolean incoming = !committed && guardSlot != null && time >= bot.guardAfter
                && distance > 2.65 * 2.65 && distance < 3.4 * 3.4 && target.equals(previousTarget)
                && bot.targetSample != null && BotCombat.closingFast(position, bot.targetSample, targetPosition, time - bot.targetSampleAt)
                && (difficulty < 6 || bot.hitAt - time > .29);
            double expected = rival == null ? Double.POSITIVE_INFINITY : rival.nextContact(time);
            boolean waitForOpening = rival != null && !committed && !fleeing && distance <= 2.65 * 2.65
                && rival.waitForOpening(time, guarding(store, target)) && time >= bot.hitAt;
            if (difficulty >= 7 && waitForOpening) {
                // Get off the defender's centerline while waiting for the shield to drop.
                int side = bot.number % 2 == 0 ? 1 : -1;
                var step = BotCombat.roundGuard(world, position, targetPosition, side);
                if (step != null) {
                    dodge = step;
                    waitForOpening = true;
                }
            }
            if (waitForOpening) bot.thinkAt = Math.min(bot.thinkAt, time + .09);
            boolean timedGuard = defend && expected <= .3 && expected >= .055 && bot.hitAt - time > .12;
            if (defend && expected > .3 && expected < .95) bot.thinkAt = Math.min(bot.thinkAt, time + expected - .26);
            if (difficulty >= 7) {
                // The native guard takes time to raise. Use it only if our own next attack is still far enough away.
                timedGuard = defend && time >= bot.guardAfter && expected >= .1 && expected <= .27
                    && bot.hitAt - time >= expected + .24;
            }
            if (guard) {
                bot.thinkAt = Math.min(bot.thinkAt, time + .08);
            } else if (incoming || timedGuard || (difficulty < 7 && defend
                && !Double.isFinite(expected) && BotCombat.guardWindow(bot.hitAt - time))) {
                BotEquipment.equip(store, actor);
                var hand = InventoryComponent.getItemInHand(store, actor);
                if (guardSlot.equals(guardSlot(hand))) {
                    marked.setMarkedEntity(guardSlot, target);
                    bot.guardAfter = time + 1.5;
                    guard = true;
                }
            }
            var enemyNpc = store.getComponent(target, NPCComponent.getComponentType());
            boolean dangerous = Competitor.belongs(target, store)
                || (enemyNpc != null && IslandHunters.ROLE.equals(enemyNpc.getRoleName()));
            if (!guard && (!needsWeapon || bowRange) && dangerous) {
                if (!bowRange && distance <= 5 * 5) BotEquipment.equip(store, actor);
                double cast = bot.runes.cast(store, actor, time, distance, bowRange);
                if (cast > 0) {
                    bot.hitAt = Math.max(bot.hitAt, time + cast);
                    bot.thinkAt = Math.min(bot.thinkAt, time + cast);
                }
            }
            var flank = !committed && !bowRange && !rush && !fleeing && !guard && support == null
                && MatchTeams.enabled(config) && Competitor.belongs(target, store)
                ? flank(world, store, config, bot, target, position, targetPosition) : null;
            if (config.extras().botCombatLog()) {
                String mode = flank != null ? "outflank" : waitForOpening ? "opening" : timedGuard && guard ? "predict" : guard ? "guard" : rush ? "rush" : committed ? "objective" : distance <= 2.65 * 2.65 ? "melee"
                    : dodge != null ? "sidestep" : bowRange ? "bow" : chase ? "cutoff" : "pursue";
                bot.decisions.record(actor, target, mode, time);
            }
            if (!guard && bowRange && time >= bot.hitAt) {
                var aim = aimedPosition(bot, previousTarget, targetPosition, distance);
                if (!shoot(world, store, bot, target, position, aim, baseDifficulty, cadence) && aim != targetPosition) {
                    shoot(world, store, bot, target, position, targetPosition, baseDifficulty, cadence);
                }
            }
            Vector3dc pursuit = !committed && !bowRange && distance > (chase ? 2.25 : 9)
                ? intercept(world, bot, previousTarget, position, targetPosition, distance, chase) : targetPosition;
            if (flank != null) {
                pursuit = flank;
                bot.thinkAt = Math.min(bot.thinkAt, time + .18);
            }
            bot.targetSample = new Vector3d(targetPosition);
            bot.targetSampleAt = time;
            bot.targetSampleDistance = Math.sqrt(distance);
            if (!guard && !waitForOpening && distance <= 2.65 * 2.65 && time >= bot.hitAt) {
                strike(store, bot, target, baseDifficulty, cadence);
            }
            if (distance < 21 * 21) {
                bot.thinkAt = BotCombat.nextCheck(time, bot.thinkAt, bot.hitAt, Math.sqrt(distance));
            }
            if (defend && bot.hitAt - time > .46) bot.thinkAt = Math.min(bot.thinkAt, bot.hitAt - .43);
            bot.lastSeen = new Vector3d(targetPosition);
            bot.lastSeenAt = time;
            boolean guardZone = committed && plan.hold() && arena.activeArena().containsPosition(
                targetPosition.x, targetPosition.y, targetPosition.z);
            boolean follow = !committed || guardZone;
            if (follow) goal = pursuit;
            if (dodge != null || (!rush && !committed && bowRange && time < bot.rangedUntil && target.equals(previousTarget))) {
                marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
                if (dodge == null) marked.setMarkedEntity(RANGED_TARGET, target);
                else marked.getStoredPosition(0).set(dodge);
                bot.movementOrigin = null;
                return;
            }
            if (chase && !bowRange && distance < 12 * 12) bot.thinkAt = Math.min(bot.thinkAt, time + .15);
            double stop = chase ? .85 : fleeing ? 1.35 : 2.15;
            if (follow && distance < stop * stop && Math.abs(position.y - targetPosition.y) < 1.1) {
                marked.getStoredPosition(0).set(position);
                marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, target);
                bot.movementOrigin = null;
                return;
            }
        } else if (committed) {
            bot.lastSeen = null;
        } else if (gearGoal != null) {
            goal = gearGoal;
        } else if (!needsWeapon && !bot.equipment.preparing && bot.lastSeen != null && priority < 1.45 && time - bot.lastSeenAt < 3
            && position.distanceSquared(bot.lastSeen) > 4) {
            goal = bot.lastSeen;
        } else {
            var gear = BotEquipment.lookForSupplies(world, store, actor, position, bot.equipment, time,
                config.extras().botMining(), config.extras().botRanged(), detour);
            if (gear != null) goal = gear;
            else if (needsWeapon && rearming && !arena.seekingArtifact(bot.id)) goal = null;
        }
        marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
        if (!committed && target == null && bot.equipment.working) {
            double workInterval = difficulty >= 6 ? BotEquipment.WORK_INTERVAL : .28;
            bot.thinkAt = Math.min(bot.thinkAt, time + workInterval);
        }
        if (goal == null) goal = roam(world, bot, position);
        if (goal == bot.equipment.surveyGoal && !goal.equals(bot.reportedSurvey)) {
            bot.reportedSurvey = goal;
            BotCombatLog.gear(actor, "prospect", goal.y() < position.y - 2 ? "below" : "landmark");
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        if (bot.station != null && (target != null || bot.station.goal().distanceSquared(goal) > 16
            || !Objects.equals(bot.station.arena(), arena.activeArena()))) bot.station = null;
        if (target == null && bot.station == null && time >= bot.stationAt && !bot.waterFlight) {
            bot.stationAt = time + 3;
            bot.station = IslandTransit.planBotTrip(actor, store, world, generator, position, goal, arena.guideTarget(bot.id) != null
                && goal.distanceSquared(arena.guideTarget(bot.id)) < 4, committed ? null : bot.equipment.workshopGoal(goal),
                bot.workshopRoutes, time);
        }
        if (bot.station != null) {
            var crystal = bot.station.source();
            int floor = BotHookshot.blockAt(world, crystal.x(), crystal.y() - 1, crystal.z());
            if (floor >= 0 && !bot.workshopRoutes.sourceAvailable(crystal, floor, generator.mobility().pad(), true, time)) {
                BotCombatLog.gear(actor, "station_missing", "source");
                bot.station = null;
                bot.stationAt = time;
            }
        }
        if (bot.station != null) {
            var crystal = bot.station.source();
            if (IslandTransit.beginBotTrip(actor, store, world, generator, bot.station, position)) {
                var settings = generator.mobility().travel();
                if (bot.station.workshop() != null) {
                    if (bot.workshopRoutes.landingBonus(crystal, bot.station.destinations().getFirst(), bot.station.workshop(), time) > 0) {
                        BotCombatLog.gear(actor, "route_reuse", "workshop");
                    }
                    bot.workshopRoutes.depart(bot.station, time, settings.waitSeconds());
                }
                bot.station = null;
                bot.stationAt = time + settings.waitSeconds() + Math.max(0, settings.cooldown() - 24);
                marked.getStoredPosition(0).set(position);
                return;
            }
            goal = new Vector3d(crystal.x() + .5, crystal.y(), crystal.z() + .5);
        }
        if (bot.waterFlight && time >= bot.terrainAt) {
            bot.terrainAt = time + .8;
            var landing = BotActions.skyGlideTarget(world, generator, position, goal);
            if (landing != null && startGlide(store, bot, position, landing)) {
                marked.getStoredPosition(0).set(landing);
                return;
            }
            if (IslandSpawns.safe(world, BotHookshot.site(position))) bot.waterFlight = false;
        }
        if (target == null && goal.distanceSquared(position) > 5 && (time >= bot.ladderSearchAt
            || bot.navigationGoal == null || bot.navigationGoal.distanceSquared(goal) > 25)) {
            if (Math.abs(goal.y() - position.y) > 2 && position.distanceSquared(goal) < 24 * 24 && routeLoadsRemaining > 0) {
                activateTerrain(world, goal);
                for (var shaft : generator.botShafts((int) world.getWorldConfig().getSeed(), position)) {
                    if (Math.hypot(position.x - shaft.x(), position.z - shaft.z()) <= 27) {
                        // The ladder can be across a horizontal section edge and also cross
                        // a vertical edge. Loading just the floor leaves the top invisible.
                        var chunks = world.getChunkStore();
                        int x = ChunkUtil.chunkCoordinate(shaft.x()), z = ChunkUtil.chunkCoordinate(shaft.z());
                        int top = ChunkUtil.chunkCoordinate(Math.min(ChunkUtil.HEIGHT_MINUS_1, shaft.top() + 2));
                        for (int y = ChunkUtil.chunkCoordinate(Math.max(0, shaft.bottom() - 1)); y <= top; y++) {
                            refreshSection(chunks, x, y, z);
                        }
                    }
                }
            }
            bot.ladderSearchAt = time + 1.2;
            bot.ladderRoute = BotLadder.find(world, generator, position, goal);
        }
        var climb = target == null ? bot.ladderRoute : null;
        if (climb != null && (!climb.intact(world) || (time < bot.ladderAgain && bot.recentLadder != null
            && climb.ascending() != bot.recentLadder.ascending() && climb.x() == bot.recentLadder.x() && climb.z() == bot.recentLadder.z()))) {
            bot.ladderRoute = null;
            climb = null;
        }
        var climbingNpc = climb == null ? null : store.getComponent(actor, NPCComponent.getComponentType());
        if (climbingNpc != null && position.distanceSquared(climb.entry()) < .95
            && climbingNpc.getRole().setActiveMotionController(actor, climbingNpc, "Fly", store)) {
            bot.ladder = new BotLadder.Traversal(climb);
            bot.ladderRoute = null;
            marked.getStoredPosition(0).set(position);
            bot.ladder.advance(world, store, actor, transform, time);
            marked.getStoredPosition(0).set(transform.getPosition());
            BotCombatLog.gear(actor, "ladder", climb.ascending() ? "up" : "down");
            return;
        }
        var destination = movementGoal(world, bot, position, climb == null ? goal : climb.entry());
        if (climb == null && bot.recentLadder != null && time < bot.ladderAgain) {
            destination = BotLadder.avoidShaft(world, bot.recentLadder, position, destination);
        }
        bot.navigationGoal = new Vector3d(goal);
        if (target == null && routeLoadsRemaining > 0 && time >= bot.terrainAt && position.distanceSquared(destination) > 16) {
            bot.terrainAt = time + 1.5;
            activateRoute(world, position, destination);
        }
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
            var landing = BotActions.glideTarget(world, position, destination);
            if (landing != null && startGlide(store, bot, position, landing)) destination = landing;
        }
        if (config.extras().botBuilding() && bot.glide == null && time >= bot.buildAt
            && BotActions.bridgeStep(world, store, actor, position, destination)) bot.buildAt = time + 3;
        marked.getStoredPosition(0).set(destination);
    }

    private BotStrategy.Plan objectiveByCrystal(World world, Store<EntityStore> store, PvPConfig config, Bot bot,
                                                 ArenaRace arena, Vector3dc position, Vector3dc goal) {
        var islands = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var trip = bot.station;
        if (trip == null || trip.workshop() != null || !Objects.equals(trip.arena(), arena.activeArena())
            || trip.goal().distanceSquared(goal) > 4) {
            if (time < bot.stationAt || time < bot.objectiveStationAt) return BotStrategy.Plan.FREE;
            bot.objectiveStationAt = time + 4;
            trip = IslandTransit.planBotTrip(bot.ref, store, world, islands, position, goal, true, null, bot.workshopRoutes, time);
            if (trip == null) return BotStrategy.Plan.FREE;
        }
        double approach = Math.sqrt(IslandSpawns.distanceSquared(trip.source(), position));
        double delivery = arena.seekingArtifact(bot.id) ? goal.distance(arena.center()) : 0;
        var plan = BotStrategy.crystalObjective(arena.kind(), arena.secondsRemaining(),
            3 * (1 + config.extras().botSpeedPercent() / 100.), approach,
            islands.mobility().travel().waitSeconds(), trip.landingCost() + delivery);
        if (plan != BotStrategy.Plan.FREE && bot.station != trip) {
            bot.station = trip;
            BotCombatLog.gear(bot.ref, "objective_route", "station");
        }
        return plan;
    }

    private boolean startGlide(Store<EntityStore> store, Bot bot, Vector3dc position, Vector3d landing) {
        var inventory = InventoryComponent.getCombined(store, bot.ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        short slot = BotEquipment.best(inventory, "Glider_Scrap"::equals);
        var npc = store.getComponent(bot.ref, NPCComponent.getComponentType());
        if (slot < 0 || npc == null || !npc.getRole().setActiveMotionController(bot.ref, npc, "Fly", store)) return false;
        var glider = inventory.getItemStack(slot);
        inventory.replaceItemStackInSlot(slot, glider, glider.withDurability(Math.max(0, glider.getDurability() - 1)));
        bot.glide = landing;
        BotCombatLog.gear(bot.ref, "glide", bot.waterFlight ? "water_return" : "island");
        bot.travelUntil = time + 3 + position.distance(landing) / 2;
        return true;
    }

    private static boolean guarding(Store<EntityStore> store, Ref<EntityStore> actor) {
        var data = store.getComponent(actor, DamageDataComponent.getComponentType());
        return data != null && data.getCurrentWielding() != null;
    }

    private static String guardSlot(Store<EntityStore> store, Ref<EntityStore> actor) {
        if (BotEquipment.armed(store, actor)) return guardSlot(InventoryComponent.getItemInHand(store, actor));
        var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        short slot = BotEquipment.best(bag, BotEquipment::isMelee);
        if (slot < 0) return null;
        return guardSlot(bag.getItemStack(slot));
    }

    private static String guardSlot(ItemStack hand) {
        if (ItemStack.isEmpty(hand) || hand.isBroken() || hand.getItem().getInteractions() == null) return null;
        var secondary = hand.getItem().getInteractions().get(InteractionType.Secondary);
        if ("Root_Weapon_Daggers_Secondary_Guard".equals(secondary)) return DAGGER_GUARD;
        if ("Root_Weapon_Sword_Secondary_Guard".equals(secondary)) return SWORD_GUARD;
        return null;
    }

    private void strike(Store<EntityStore> store, Bot bot, Ref<EntityStore> target, int difficulty, int cadence) {
        bot.hitAt = time + CombatCadence.interval(1.5 - .18 * difficulty, cadence);
        BotEquipment.equip(store, bot.ref);
        playMeleeAnimation(store, bot.ref);
        boolean hit = ThreadLocalRandom.current().nextDouble() < .53 + .09 * difficulty;
        BotCombatLog.attack(bot.ref, target, hit ? "swing" : "miss");
        if (hit) {
            float damage = BotEquipment.attackDamage(store, bot.ref, difficulty);
            var blow = new Damage(new Damage.EntitySource(bot.ref), DamageCause.PHYSICAL, damage);
            blow.putMetaObject(Damage.INTERACTION_TYPE, InteractionType.Primary);
            DamageSystems.executeDamage(target, store, blow);
        }
    }

    private boolean shoot(World world, Store<EntityStore> store, Bot bot, Ref<EntityStore> target, Vector3d from, Vector3dc aim,
                          int difficulty, int cadence) {
        if (BotActions.shoot(world, store, bot.ref, from, aim)) {
            bot.pursuit.reset();
            BotCombatLog.attack(bot.ref, target, "arrow");
            bot.hitAt = time + CombatCadence.interval(2.2 - .18 * difficulty, cadence);
            bot.rangedUntil = bot.hitAt + .15;
            return true;
        }
        bot.rangedUntil = time;
        return false;
    }

    private Vector3dc intercept(World world, Bot bot, Ref<EntityStore> previous, Vector3d from, Vector3d position, double distance, boolean chase) {
        var lead = aimedPosition(bot, previous, position, distance);
        if (lead == position) return position;
        var ahead = new Vector3d(lead).sub(position);
        if (ahead.lengthSquared() < .01) return position;
        if (chase) {
            // A runner near a wall must turn. Aim along the passable tangent, away from us.
            var velocity = ahead.mul(43 / Math.sqrt(distance), new Vector3d());
            var cutoff = BotCombat.cutoff(world, from, position, velocity);
            if (cutoff != null) return cutoff;
        }
        // Allow more lead while pursuing than when aiming a fast projectile.
        ahead.mul(Math.min(43 * .65 / Math.sqrt(distance), 3 / ahead.length())).add(position);
        return IslandSpawns.safe(world, BotHookshot.site(ahead)) && BotCombat.canApproach(world, position, ahead)
            ? ahead : position;
    }

    private static void playMeleeAnimation(Store<EntityStore> store, Ref<EntityStore> actor) {
        var weapon = BotEquipment.armed(store, actor) ? InventoryComponent.getItemInHand(store, actor) : null;
        BotActions.playWeaponAnimation(store, actor, weapon, "Default", "SwingRight");
    }

    private Vector3d guardPost(Store<EntityStore> store, Bot bot, ArenaRace arena) {
        var teams = MatchTeams.get(store);
        int team = teams.team(bot.id);
        int slot = 0, members = 0;
        for (var member : bots) {
            if (teams.team(member.id) != team || member.ref == null || !member.ref.isValid()
                || store.getComponent(member.ref, DeathComponent.getComponentType()) != null) continue;
            if (member == bot) slot = members;
            members++;
        }
        return BotStrategy.guardPost(arena.center(), arena.activeArena().radius(), slot, members);
    }

    private record Support(Ref<EntityStore> ally, Ref<EntityStore> enemy, Vector3dc post) {}

    private Support support(Store<EntityStore> store, Bot bot, PvPConfig config, TransformComponent origin,
                            ArenaRace arena, BotStrategy.Plan plan, boolean committed) {
        boolean relay = arena.seekingArtifact(bot.id) && arena.secondsRemaining() > 0;
        boolean escort = relay && plan.allowsEscort(config.extras().teamArena());
        if (attacks.isEmpty() && !escort && bots.stream().noneMatch(b -> b.withdrawingUntil > time)) return null;
        var sight = PositionCache.get(bot.ref, store);
        if (sight == null || WorkshopCombat.isProtected(store, origin)) return null;
        var position = origin.getPosition();
        var nearby = new ArrayList<Ref<EntityStore>>();
        IslandSpawns.collectNearby(store, position, 16, nearby, true);
        Support best = null;
        double bestValue = 0;
        for (var ally : nearby) {
            if (!ally.isValid() || ally.equals(bot.ref) || !Competitor.belongs(ally, store)
                || !MatchTeams.allies(store, config, bot.ref, ally)
                || store.getComponent(ally, DeathComponent.getComponentType()) != null) continue;
            var hit = attacks.get(ally);
            var teammate = body(ally, store);
            boolean withdrawing = teammate != null && teammate.withdrawingUntil > time;
            if (withdrawing && Competitor.belongs(teammate.target, store)) {
                hit = new Attack(teammate.target, teammate.withdrawingUntil);
            }
            boolean carrier = relay && arena.carryingArtifact(Competitor.idOf(ally, store));
            if (hit == null && !(carrier && escort)) continue;
            if (bots.stream().anyMatch(other -> other != bot && ally.equals(other.helping)
                && other.helpUntil > time && other.ref != null && other.ref.isValid()
                && store.getComponent(other.ref, DeathComponent.getComponentType()) == null)) continue;
            var transform = store.getComponent(ally, TransformComponent.getComponentType());
            if (transform == null || !sight.hasLineOfSight(bot.ref, ally, store)) continue;
            var location = transform.getPosition();
            double distance = position.distance(location);
            Ref<EntityStore> enemy = null;
            Vector3dc post = null;
            if (hit != null) {
                if (!validOpponent(store, bot, config, origin, hit.source)
                    || !sight.hasLineOfSight(bot.ref, hit.source, store)) continue;
                var threat = store.getComponent(hit.source, TransformComponent.getComponentType()).getPosition();
                double range = position.distance(threat);
                if (range > 18 || location.distanceSquared(threat) > 12 * 12) continue;
                if (committed && plan.hold() && !arena.activeArena().containsPosition(threat.x, threat.y, threat.z)) continue;
                if (committed && relay && !plan.allowsInterception(carrier)) continue;
                if (BotCombat.assess(store, bot.ref, config, true, range).outmatchedBy(
                    BotCombat.assess(store, hit.source, config, false, range), config.extras().botAggression(),
                        config.extras().botAttackBias(), 0)) continue;
                enemy = hit.source;
            } else {
                if (distance > 12 || position.distanceSquared(arena.guideTarget(bot.id)) < 4) continue;
                post = BotStrategy.escortPost(location, arena.center());
                var world = store.getExternalData().getWorld();
                if (post == null || !IslandSpawns.safe(world, BotHookshot.site(post))
                    || !BotCombat.canApproach(world, position, post)) continue;
            }
            var stats = store.getComponent(ally, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            double health = hp == null ? 1 : hp.get() / Math.max(1, hp.getMax());
            double value = BotStrategy.supportValue(carrier, enemy != null, health, distance, ally.equals(bot.helping));
            if (withdrawing) value += 5;
            if (value > bestValue) {
                bestValue = value;
                best = new Support(ally, enemy, post);
            }
        }
        return best;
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

    private Encounter reaction(Store<EntityStore> store, Bot bot, PvPConfig config, TransformComponent transform, int difficulty) {
        var attacker = bot.attacker;
        if (time >= bot.reactUntil || !validOpponent(store, bot, config, transform, attacker)) return null;
        var other = store.getComponent(attacker, TransformComponent.getComponentType());
        var sight = PositionCache.get(bot.ref, store);
        double distance = transform.getPosition().distance(other.getPosition());
        boolean visible = distance <= 32 && sight != null && sight.hasLineOfSight(bot.ref, attacker, store);
        if (!visible) return null;
        var own = BotCombat.assess(store, bot.ref, config, true, distance);
        var rival = BotCombat.assess(store, attacker, config, false, distance);
        int bias = config.extras().botAttackBias();
        var ally = difficulty >= 9 ? partner(store, config, bot, attacker) : null;
        double backup = ally == null ? 0 : supportPower(store, config, ally, other.getPosition());
        boolean retreat = own.outmatchedBy(rival, config.extras().botAggression(), bias, backup);
        if (difficulty >= 8 && retreat && bias > 0 && distance <= 2.65
            && time >= bot.hitAt && !guarding(store, attacker)) {
            var stats = store.getComponent(attacker, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            // Require headroom for armor, aim and damage modifiers before committing to the finishing hit.
            if (hp != null && hp.get() <= .4 * BotEquipment.attackDamage(store, bot.ref, 5) * bias / 50.) retreat = false;
        }
        return new Encounter(attacker, retreat, true);
    }

    private Encounter chooseEncounter(Store<EntityStore> store, Bot bot, PvPConfig config,
                                      TransformComponent actorPosition, BotStrategy.Plan plan, int difficulty,
                                      BotStrategy.Standing standing, boolean canShoot) {
        var position = actorPosition.getPosition();
        var sight = PositionCache.get(bot.ref, store);
        if (sight == null) return null;
        double aggression = Math.clamp(config.extras().botAggression(), 0, 100) / 100.0;
        double range = 16 + Math.min(5, difficulty) * 5;
        int attackBias = config.extras().botAttackBias();
        boolean killsMatter = GameManager.VictoryMode.of(config) != GameManager.VictoryMode.RACE;
        boolean hunt = config.extras().hunts();
        boolean creaturesMatter = hunt || (killsMatter && config.countNonPlayerKills());
        var nearby = new ArrayList<Ref<EntityStore>>();
        IslandSpawns.collectNearby(store, position, range, nearby, true);
        Ref<EntityStore> best = null;
        boolean retreat = false;
        BotCombat.Profile ownNear = null;
        BotCombat.Profile ownFar = null;
        double bestUtility = plan.priority();
        var fauna = ((IslandWorldGenerator) store.getExternalData().getWorld().getChunkStore().getGenerator()).fauna();
        if (hunt && bot.score.huntProgress() == 0 && time - bot.contractSeenAt > 30) {
            bot.score.huntTarget("");
        }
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
                var rival = BotCombat.assess(store, ref, config, false, distance);
                var ally = difficulty >= 9 ? partner(store, config, bot, ref) : null;
                double backup = ally == null ? 0 : supportPower(store, config, ally, other.getPosition());
                avoid = own.outmatchedBy(rival, config.extras().botAggression(), attackBias, backup);
                double dangerRange = !canShoot ? 10 : 18;
                if (avoid ? distance > dangerRange : aggression == 0) continue;
                if (!sight.hasLineOfSight(bot.ref, ref, store)) continue;
                boolean support = difficulty >= 9 ? ally != null : partner(store, config, bot, ref) != null;
                var id = Competitor.idOf(ref, store);
                var opponent = board.get(id);
                boolean carrier = (support || difficulty >= 10) && ArenaRace.get(store).carryingArtifact(id);
                boolean decisiveRival = carrier || opponent.winsWith(1);
                if (difficulty >= 10 && !avoid && !support && !decisiveRival && attackBias < 100 && distance > 8) {
                    var memory = bot.opponents.observed(id);
                    if (memory != null && ref.equals(bot.target) && memory.losingGround(time)) {
                        memory.disengage(time);
                        bot.lastSeen = null;
                    }
                    if (memory != null && memory.disengaged(time)) continue;
                }
                boolean leader = opponent.score() > standing.score() || opponent.winsWith(1);
                utility = BotStrategy.duelValue(aggression, killsMatter, (own.power() + backup) / rival.power(), distance,
                    config.subtractDeaths(), leader, killsMatter && standing.winsWith(1), support);
                if (support && aggression > 0) {
                    var stats = store.getComponent(ref, EntityStatMap.getComponentType());
                    var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
                    double health = hp == null ? 1 : hp.get() / Math.max(1, hp.getMax());
                    utility += aggression * BotStrategy.focusBonus(health, distance, carrier);
                }
                if (support && difficulty < 9 && attackBias == 50 && own.power() * 2 > rival.power()) avoid = false;
                if (difficulty >= 10 && !avoid && decisiveRival) utility += 2.5 * aggression;
                if (!avoid && (aggression == 0 || (bot.equipment.preparing && distance > 6 && !decisiveRival))) continue;
                if (plan.hold() && ArenaRace.get(store).activeArena().containsPosition(other.getPosition().x,
                        other.getPosition().y, other.getPosition().z)) utility += 3;
                if (plan.stayOnCourse() && !avoid) {
                    if (distance <= 2.65 || (canShoot && distance > 4.5 && distance < 21)) utility += 5;
                    else if (!plan.hold()) continue;
                }
            } else if (config.extras().huntersTargetBots() && role != null
                && IslandHunters.ROLE.equals(role.getRoleName())) {
                if (distance > 20 || !sight.hasLineOfSight(bot.ref, ref, store)) continue;
                var own = BotCombat.assess(store, bot.ref, config, true, distance);
                avoid = own.outmatchedBy(BotCombat.assess(store, ref, config, false, distance), config.extras().botAggression(), attackBias, 0);
                if (avoid && distance > 10) continue;
                utility = distance < 5 ? 5 : canShoot ? 3.4 : 2.1;
            } else {
                if (!creaturesMatter || role == null || !IslandCreatures.isEligible(role.getRoleName())) continue;
                boolean contractTarget = role.getRoleName().equals(bot.score.huntTarget());
                if (!contractTarget && !(killsMatter && config.countNonPlayerKills()) && !bot.score.huntTarget().isEmpty()) continue;
                var health = store.getComponent(ref, com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap.getComponentType());
                var hp = health == null ? null : health.get(com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes.getHealth());
                double reward = hp == null ? 0 : dev.pvparena.state.CombatEffects.of(bot.score, config)
                    .creaturePoints(hp.getMax(), config.creaturePointsHp());
                if (plan.stayOnCourse() || !sight.hasLineOfSight(bot.ref, ref, store)) continue;
                if (contractTarget) bot.contractSeenAt = time;
                boolean newContract = hunt && bot.score.huntTarget().isEmpty()
                    && HuntContracts.available(config, fauna, role.getRoleName());
                int remaining = config.extras().huntKills() - bot.score.huntProgress();
                double bonus = contractTarget || newContract ? config.extras().huntPoints() : 0;
                if (!killsMatter || !config.countNonPlayerKills()) reward = 0;
                if (reward == 0 && bonus == 0 && !(contractTarget || newContract)) continue;
                utility = BotStrategy.huntValue(reward, hp == null ? 100 : hp.get(), bonus, remaining,
                    standing.winsWith(reward + (remaining == 1 ? bonus : 0)));
            }
            // Only suppress the same voluntary chase. Retaliation, escape and support still take priority.
            if (!avoid && ref.equals(bot.blockedRival) && bot.pursuit.blocked(position, other.getPosition(), time)) continue;
            utility *= 1 - Math.min(1, distance / range) * .8;
            if (avoid) utility = 4.5 - distance * .15;
            if (ref.equals(bot.target)) utility += Math.min(.22, utility * .18) + .32;
            if (utility > bestUtility) {
                bestUtility = utility;
                best = ref;
                retreat = avoid;
            }
        }
        if (hunt && bot.score.huntTarget().isEmpty() && best != null && !Competitor.belongs(best, store)) {
            var role = store.getComponent(best, NPCComponent.getComponentType());
            if (!IslandHunters.ROLE.equals(role.getRoleName())
                && HuntContracts.available(config, fauna, role.getRoleName())) {
                bot.score.huntTarget(role.getRoleName());
                bot.contractSeenAt = time;
            }
        }
        return best == null ? null : new Encounter(best, retreat, true);
    }

    private static double supportPower(Store<EntityStore> store, PvPConfig config, Ref<EntityStore> ally, Vector3dc enemy) {
        var transform = store.getComponent(ally, TransformComponent.getComponentType());
        if (transform == null) return 0;
        double distance = transform.getPosition().distance(enemy);
        return BotCombat.assess(store, ally, config, false, distance).power()
            * Math.clamp((12 - distance) / 10, 0, .85);
    }

    private Ref<EntityStore> partner(Store<EntityStore> store, PvPConfig config, Bot bot, Ref<EntityStore> target) {
        if (!MatchTeams.enabled(config)) return null;
        var sight = PositionCache.get(bot.ref, store);
        if (sight == null) return null;
        var enemy = store.getComponent(target, TransformComponent.getComponentType()).getPosition();
        // A recent hit can also identify a human teammate engaging this rival.
        var hit = attacks.get(target);
        if (hit != null && hit.source.isValid() && body(hit.source, store) == null
            && MatchTeams.allies(store, config, bot.ref, hit.source)
            && store.getComponent(hit.source, DeathComponent.getComponentType()) == null) {
            var transform = store.getComponent(hit.source, TransformComponent.getComponentType());
            if (transform != null && transform.getPosition().distanceSquared(enemy) <= 18 * 18
                && sight.hasLineOfSight(bot.ref, hit.source, store)) return hit.source;
        }
        for (var ally : bots) {
            if (ally == bot || !target.equals(ally.target) || ally.ref == null || !ally.ref.isValid()
                || ally.withdrawingUntil > time || ally.lastSeen == null || time - ally.lastSeenAt > 1.25
                || !MatchTeams.allies(store, config, bot.ref, ally.ref)
                || store.getComponent(ally.ref, DeathComponent.getComponentType()) != null) continue;
            var here = store.getComponent(ally.ref, TransformComponent.getComponentType());
            if (here != null && here.getPosition().distanceSquared(enemy) <= 18 * 18
                && sight.hasLineOfSight(bot.ref, ally.ref, store)) return ally.ref;
        }
        return null;
    }

    private Vector3dc flank(World world, Store<EntityStore> store, PvPConfig config, Bot bot,
                           Ref<EntityStore> target, Vector3dc position, Vector3dc enemy) {
        if (position.distanceSquared(enemy) > 121 || position.distanceSquared(enemy) < 9) return null;
        var ally = partner(store, config, bot, target);
        if (ally == null) return null;
        var other = body(ally, store);
        var anchor = store.getComponent(ally, TransformComponent.getComponentType()).getPosition();
        // The closer bot keeps a direct approach. Break equal distances by roster order.
        if (other != null) {
            double gap = position.distance(enemy) - anchor.distance(enemy);
            if (gap < -.5 || (Math.abs(gap) <= .5 && bot.number < other.number)) return null;
        }
        int side = (enemy.x() - anchor.x()) * (position.z() - anchor.z())
            > (enemy.z() - anchor.z()) * (position.x() - anchor.x()) ? -1 : 1;
        for (int attempt = 0; attempt < 2; attempt++) {
            var point = BotStrategy.flank(position, anchor, enemy, attempt == 0 ? side : -side);
            if (point == null) break;
            if (IslandSpawns.safe(world, BotHookshot.site(point)) && BotCombat.canApproach(world, position, point)
                && BotHookshot.clear(world, new Vector3d(position).add(0, 1, 0), new Vector3d(point).add(0, 1, 0), .3)) return point;
        }
        return null;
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
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        bot.closedLinks.values().removeIf(until -> until <= time);
        if (bot.navigationGoal == null || bot.navigationGoal.distanceSquared(goal) > 25) bot.crossing = null;
        var route = position.distanceSquared(goal) <= 64 ? null
            : generator.botRoute(seed, position, goal, bot.closedLinks.keySet(), bot.crossing);
        bot.crossing = route == null ? null : route.link();
        var destination = route == null ? goal : route.point();
        if (bot.recovery != null) {
            if (time < bot.recoveryUntil && position.distanceSquared(goal) > 1 && bot.target == null) {
                var step = followDetour(world, bot, position);
                if (step != null) return step;
            }
            bot.recovery = null;
            bot.movementOrigin = null;
        }
        boolean pacing = bot.target == null && bot.progress.stalled(position, goal, time);
        if (!pacing && (bot.movementOrigin == null || position.distanceSquared(bot.movementOrigin) > 1
            || position.distanceSquared(goal) <= 1 || (bot.lastWaypoint != null && bot.lastWaypoint.distanceSquared(destination) > 9))) {
            bot.movementOrigin = new Vector3d(position);
            bot.movementSince = time;
        } else if (pacing || time - bot.movementSince >= 4) {
            bot.movementOrigin = new Vector3d(position);
            bot.movementSince = time;
            if (pacing) BotCombatLog.gear(bot.ref, "pacing", "-");
            // At a chunk corner the way back may be outside both the current and forward sections.
            for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) {
                if (routeLoadsRemaining > 0) activateTerrain(world, new Vector3d(position).add(dx, 0, dz));
            }
            if (route != null) {
                bot.closedLinks.put(route.link(), time + 50);
                bot.crossing = null;
                var alternative = generator.botRoute(seed, position, goal, bot.closedLinks.keySet(), null);
                if (alternative != null) {
                    bot.crossing = alternative.link();
                    bot.lastWaypoint = new Vector3d(alternative.point());
                    BotCombatLog.gear(bot.ref, "reroute", "-");
                    return alternative.point();
                }
            }
            boolean repeated = bot.lastStall != null && time < bot.retryUntil && bot.lastStall.distanceSquared(position) < 16;
            if (bot.target == null && !repeated) {
                // Do not keep extending this deadline each time a fallback fails.
                bot.lastStall = new Vector3d(position);
                bot.retryUntil = time + 20;
                bot.recovery = BotSearch.around(world, position, destination, bot.memory, time);
                if (bot.recovery != null) {
                    bot.recoveryStep = 0;
                    bot.recoveryUntil = time + 6;
                    BotCombatLog.gear(bot.ref, "detour", bot.recovery.reason());
                    var step = followDetour(world, bot, position);
                    if (step != null) return step;
                }
            }
            if (bot.station != null) {
                if (bot.station.workshop() != null) {
                    bot.workshopRoutes.avoid(bot.station.source(), bot.station.workshop(), time);
                    BotCombatLog.gear(bot.ref, "route_avoid", "workshop");
                }
                bot.station = null;
                bot.stationAt = time + 18;
            }
            if (bot.equipment.preparing) BotEquipment.abandonSurvey(bot.equipment, time);
            bot.memory.remember(BotMemory.Kind.EMPTY, position, 0, time);
            var patrol = IslandSpawns.patrolPoint(world, position);
            if (patrol != null) {
                bot.recovery = new BotSearch.Detour("patrol", List.of(patrol));
                bot.recoveryStep = 0;
                bot.recoveryUntil = time + 3.5;
                return patrol;
            }
        }
        bot.lastWaypoint = new Vector3d(destination);
        return destination;
    }

    private Vector3dc followDetour(World world, Bot bot, Vector3d position) {
        var steps = bot.recovery.steps();
        while (bot.recoveryStep < steps.size() && position.distanceSquared(steps.get(bot.recoveryStep)) <= 1.2) {
            bot.recoveryStep++;
        }
        if (bot.recoveryStep == steps.size()) {
            bot.memory.scanAt = time;
            bot.memory.lookout = "lookout".equals(bot.recovery.reason());
            return null;
        }
        var point = steps.get(bot.recoveryStep);
        if (!IslandSpawns.safe(world, BotHookshot.site(point))) return null;
        // Skip intermediate centers on straight portions, never a corner in a narrow corridor.
        var first = point;
        for (int i = bot.recoveryStep + 1; i < steps.size() && i <= bot.recoveryStep + 3; i++) {
            var next = steps.get(i);
            if (next.y != point.y || (next.x != first.x && next.z != first.z)) break;
            if (!IslandSpawns.safe(world, BotHookshot.site(next))) break;
            point = next;
        }
        bot.thinkAt = Math.min(bot.thinkAt, time + .2);
        return point;
    }

    // Outside player view, unloading a living bot sends it back to spawn and loses its route.
    // Cover a short step across section boundaries using the same load budget as navigation.
    private void keepBotAreaActive(ChunkStore chunks, Vector3dc position, int radius) {
        int minX = ChunkUtil.chunkCoordinate(position.x() - radius);
        int maxX = ChunkUtil.chunkCoordinate(position.x() + radius);
        int minZ = ChunkUtil.chunkCoordinate(position.z() - radius);
        int maxZ = ChunkUtil.chunkCoordinate(position.z() + radius);
        int floor = ChunkUtil.chunkCoordinate(Math.max(0, position.y() - 1));
        int head = ChunkUtil.chunkCoordinate(Math.min(ChunkUtil.HEIGHT_MINUS_1, position.y() + 1));
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = floor; y <= head; y++) {
                    refreshSection(chunks, x, y, z);
                }
            }
        }
    }

    private void refreshSection(ChunkStore chunks, int x, int y, int z) {
        var ref = chunks.getChunkSectionReference(x, y, z);
        if (ref == null || !ref.isValid()
            || chunks.getStore().getComponent(ref, ChunkStore.REGISTRY.getNonTickingComponentType()) != null) {
            if (routeLoadsRemaining > 0) {
                routeLoadsRemaining--;
                chunks.getChunkSectionReferenceAsync(x, y, z, GetChunkFlags.SET_TICKING);
            }
            return;
        }
        var section = chunks.getStore().getComponent(ref, ChunkSection.getComponentType());
        if (section == null) return;
        section.resetKeepAlive();
        section.resetActiveTimer();
        var column = section.getChunkColumnReference();
        if (column != null && column.isValid()) {
            var chunk = chunks.getStore().getComponent(column, WorldChunk.getComponentType());
            if (chunk != null) chunk.resetKeepAlive();
        }
    }

    private void activateRoute(World world, Vector3dc from, Vector3dc toward) {
        var step = new Vector3d(toward).sub(from);
        double length = step.length();
        if (length > 16) step.mul(16 / length);
        var ahead = new Vector3d(from).add(step);
        activateTerrain(world, ahead);
        activateTerrain(world, from);
    }

    private void activateTerrain(World world, Vector3dc point) {
        var chunks = world.getChunkStore();
        var site = BotHookshot.site(point);
        int x = ChunkUtil.chunkCoordinate(site.x());
        int z = ChunkUtil.chunkCoordinate(site.z());
        int floor = ChunkUtil.chunkCoordinate(Math.clamp(site.y() - 2, 0, ChunkUtil.HEIGHT_MINUS_1));
        int head = ChunkUtil.chunkCoordinate(Math.clamp(site.y() + 1, 0, ChunkUtil.HEIGHT_MINUS_1));
        for (int y = floor; y <= head; y++) {
            refreshSection(chunks, x, y, z);
        }
    }

    private static Vector3dc stepToward(World world, Vector3d position, Vector3dc target) {
        if (position.distanceSquared(target) <= 8 * 8 && Math.abs(position.y - target.y()) <= 3) return target;
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var waypoint = generator.botWaypoint((int) world.getWorldConfig().getSeed(), position, target);
        return waypoint == null ? target : waypoint;
    }
}
