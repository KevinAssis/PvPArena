package dev.pvparena.world;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.FlagArg;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.world.IslandWorldGenerator.Site;

public final class IslandTransit {
    private static final long COMBAT_WAIT = TimeUnit.SECONDS.toNanos(12);
    private static final int MIN_ROUTE = 24;
    private static final int MIN_HEIGHT_CHANGE = 12;
    private static final int ARENA_BUFFER = 32;
    static final int RACE_LOCK_SECONDS = 12;

    record BotTrip(Site source, List<Site> destinations, Arena arena, Vector3dc goal, Arena workshop,
                   double landingCost) {}

    private IslandTransit() {}

    record Settings(boolean enabled, int range, int waitSeconds, int cooldown) {}
    enum Direction { UP, DOWN, AHEAD, ARENA, AUTOMATIC }

    public static final class Travel extends AbstractCommand {
        private final FlagArg up = withFlagArg("subir", "Escolhe uma estação mais alta");
        private final FlagArg down = withFlagArg("descer", "Escolhe uma estação mais baixa");
        private final FlagArg forward = withFlagArg("frente", "Escolhe uma estação na direção da mira");

        public Travel() {
            super("pvprota", "Viaja entre estações");
            requireNoPermission();
        }

        @Override
        protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
            if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
            var ref = context.senderAsPlayerRef();
            if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
            int flags = (context.provided(up) ? 1 : 0) + (context.provided(down) ? 1 : 0) + (context.provided(forward) ? 1 : 0);
            if (flags > 1) {
                context.sendMessage(Message.raw("Escolha apenas --subir, --descer ou --frente."));
                return CompletableFuture.completedFuture(null);
            }
            var store = ref.getStore();
            var world = store.getExternalData().getWorld();
            Direction direction = context.provided(up) ? Direction.UP : context.provided(down) ? Direction.DOWN
                : context.provided(forward) ? Direction.AHEAD : Direction.AUTOMATIC;
            return CompletableFuture.runAsync(() -> begin(ref, store, world, direction, text -> context.sendMessage(Message.raw(text))), world);
        }
    }

    static void begin(Ref<EntityStore> ref, Store<EntityStore> store, World world, Direction requested, Consumer<String> tell) {
        if (!IslandMobility.available(store, ref) || IslandTerrainReset.isRunning(world)) return;
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
            || !islands.mobility().travel().enabled()) {
            tell.accept("A viagem rápida está desligada neste mundo.");
            return;
        }
        var state = store.ensureAndGetComponent(ref, PvPArenaPlugin.instance.mobilityState);
        long now = System.nanoTime();
        var race = ArenaRace.get(store);
        if (state.travelling || (state.travelAgain != 0 && state.travelAgain - now > 0)
            || recentCombat(state, now) || race.travelLocked(RACE_LOCK_SECONDS)) {
            tell.accept("Travessia indisponível durante combate, recarga ou nos últimos segundos da corrida.");
            return;
        }
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        float yaw = Wayfinding.yaw(store, ref, transform);
        var departure = IslandMobility.departure(world, islands, transform.getPosition(), yaw, tell);
        if (departure == null) return;
        var arena = race.activeArena();
        Direction direction = requested == Direction.AUTOMATIC ? (arena == null ? Direction.AHEAD : Direction.ARENA) : requested;
        if (!Float.isFinite(yaw)) return;
        var aim = new Vector3d(-Math.sin(yaw), 0, -Math.cos(yaw));
        var settings = islands.mobility().travel();
        var stations = islands.stations((int) world.getWorldConfig().getSeed(), departure.x(), departure.z(), settings.range());
        var targets = destinations(stations, departure, aim, arena, direction, settings.range());
        if (targets.isEmpty()) {
            tell.accept("Nenhuma estação elegível neste sentido. Escolha outra rota.");
            return;
        }
        state.travelling = true;
        tell.accept("Travessia em " + settings.waitSeconds() + " s. Permaneça no cristal.");
        new Trip(ref, islands, departure, targets, arena, now, state, true).check(world, store, tell);
    }

    static BotTrip planBotTrip(Ref<EntityStore> actor, Store<EntityStore> store, World world,
                              IslandWorldGenerator islands, Vector3dc position, Vector3dc goal, boolean objective,
                              Arena workshop, BotWorkshopRoutes routes, double time) {
        if (!islands.mobility().travel().enabled() || IslandTerrainReset.isRunning(world)
            || !IslandMobility.available(store, actor) || position.distanceSquared(goal) < 38 * 38) return null;
        var state = store.getComponent(actor, PvPArenaPlugin.instance.mobilityState);
        long now = System.nanoTime();
        var race = ArenaRace.get(store);
        // Start walking toward a crystal before the cooldown ends. beginBotTrip enforces the actual deadline.
        double remaining = state == null || state.travelAgain == 0 ? 0 : Math.max(0, (state.travelAgain - now) * 1e-9);
        if (remaining > (workshop == null ? 0 : 24) || race.travelLocked(RACE_LOCK_SECONDS)
            || (state != null && (state.travelling || recentCombat(state, now)))) return null;
        int seed = (int) world.getWorldConfig().getSeed();
        var at = BotHookshot.site(position);
        var settings = islands.mobility().travel();
        boolean marked = islands.mobility().mapMarkers();
        int radius = marked && workshop != null ? 88 : marked && position.distanceSquared(goal) >= 120 * 120 ? 76 : 34;
        var sources = islands.stations(seed, at.x(), at.z(), radius).stream()
            .filter(site -> IslandSpawns.distanceSquared(site, position) <= radius * radius)
            .filter(site -> Math.abs(site.y() - position.y()) <= 6)
            .filter(site -> workshop == null || !routes.blocked(site, workshop, time))
            .filter(site -> routes.sourceAvailable(site,
                BotHookshot.blockAt(world, site.x(), site.y() - 1, site.z()), islands.mobility().pad(), marked, time))
            .sorted(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, position)))
            .limit(workshop == null ? 1 : 3).toList();
        if (sources.isEmpty()) return null;
        var arena = race.activeArena();
        var first = sources.getFirst();
        // Share a single terrain query among departures. destinations still checks the exact range per source.
        var stations = sources.size() == 1 ? islands.stations(seed, first.x(), first.z(), settings.range())
            : islands.stations(seed, at.x(), at.z(), settings.range() + radius);
        stations = stations.stream().filter(site -> !routes.missing(site, time)).toList();
        BotTrip best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        // Only price the shortlists of eligible stations. Several departures can share a landing.
        var landings = new HashMap<Site, Double>();
        java.util.function.ToDoubleFunction<Site> costToGoal = site -> landings.computeIfAbsent(site, candidate ->
            landingCost(candidate, goal) + (workshop != null || objective
                ? IslandWorldGenerator.bridgeDetour(islands.scatter(), seed, islands.connectIslands(), candidate, goal) : 0));
        for (var source : sources) {
            var aim = new Vector3d(goal).sub(source.x() + .5, source.y(), source.z() + .5);
            var direction = botDirection(aim, objective && arena != null);
            aim.y = 0;
            if (aim.lengthSquared() > 0) aim.normalize();
            var targets = destinations(stations, source, aim, arena, direction, settings.range(), goal);
            if (targets.isEmpty()) continue;
            double walk = Math.sqrt(IslandSpawns.distanceSquared(source, position));
            if (workshop != null || objective) {
                targets = targets.stream().sorted(Comparator.comparingDouble(site ->
                    costToGoal.applyAsDouble(site) - (workshop == null ? 0 : routes.landingBonus(source, site, workshop, time)))).toList();
            }
            var landing = targets.getFirst();
            double cost = Math.max(walk, remaining * 3) + costToGoal.applyAsDouble(landing);
            if (workshop == null) {
                if (walk > 34 && cost + MIN_ROUTE >= position.distance(goal)) continue;
            } else {
                // Nearby islands can be many floors apart. Price both walks, including the return to a known pad.
                if (cost + 12 >= position.distance(goal) + 2 * Math.abs(position.y() - goal.y())) continue;
                cost -= routes.landingBonus(source, landing, workshop, time);
            }
            if (cost < bestCost) {
                bestCost = cost;
                best = new BotTrip(source, targets, arena, new Vector3d(goal), workshop, costToGoal.applyAsDouble(landing));
            }
        }
        return best;
    }

    static Direction botDirection(Vector3dc offset, boolean arena) {
        if (arena) return Direction.ARENA;
        if (Math.abs(offset.y()) >= Math.max(MIN_HEIGHT_CHANGE, Math.hypot(offset.x(), offset.z()))) {
            return offset.y() > 0 ? Direction.UP : Direction.DOWN;
        }
        return Direction.AHEAD;
    }

    static boolean travelling(Store<EntityStore> store, Ref<EntityStore> actor) {
        var state = store.getComponent(actor, PvPArenaPlugin.instance.mobilityState);
        return state != null && state.travelling;
    }

    static boolean beginBotTrip(Ref<EntityStore> actor, Store<EntityStore> store, World world,
                                IslandWorldGenerator islands, BotTrip plan, Vector3dc position) {
        if (IslandSpawns.distanceSquared(plan.source(), position) > .6
            || !IslandMobility.present(world, plan.source(), islands.mobility().pad())) return false;
        var state = store.ensureAndGetComponent(actor, PvPArenaPlugin.instance.mobilityState);
        long now = System.nanoTime();
        if (recentCombat(state, now) || state.travelling || (state.travelAgain != 0 && state.travelAgain - now > 0)
            || ArenaRace.get(store).travelLocked(RACE_LOCK_SECONDS)) return false;
        state.travelling = true;
        new Trip(actor, islands, plan.source(), plan.destinations(), plan.arena(), now, state, false)
            .check(world, store, message -> {});
        return true;
    }

    private record Trip(Ref<EntityStore> ref, IslandWorldGenerator islands, Site source, List<Site> targets,
                        Arena arena, long started, IslandMobility.State state, boolean player) {
        boolean ready(Store<EntityStore> store, World world) {
            if (!IslandMobility.available(store, ref) || !world.isAlive() || IslandTerrainReset.isRunning(world)
                || world.getChunkStore().getGenerator() != islands || recentCombat(state, System.nanoTime())) return false;
            var race = ArenaRace.get(store);
            if (!Objects.equals(race.activeArena(), arena) || race.travelLocked(RACE_LOCK_SECONDS)) return false;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            return transform != null && IslandSpawns.distanceSquared(source, transform.getPosition()) <= .6
                && IslandMobility.present(world, source, islands.mobility().pad());
        }

        void check(World world, Store<EntityStore> store, Consumer<String> tell) {
            if (!ready(store, world)) {
                finish(tell, "Travessia cancelada. Permaneça na estação e fora de combate durante a espera.");
                return;
            }
            if (System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(islands.mobility().travel().waitSeconds())) {
                arrive(world, store, tell, 0);
                return;
            }
            CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS).execute(() -> {
                if (world.isAlive()) world.execute(() -> check(world, store, tell));
            });
        }

        void arrive(World world, Store<EntityStore> store, Consumer<String> tell, int index) {
            if (index >= targets.size()) {
                finish(tell, "As estações de destino estão bloqueadas ou ainda não existem no terreno atual.");
                return;
            }
            Site target = targets.get(index);
            var chunks = world.getChunkStore();
            var landing = player
                ? chunks.getChunkReferenceAsync(ChunkUtil.indexChunkFromBlock(target.x(), target.z()), GetChunkFlags.SET_TICKING)
                : chunks.getChunkSectionReferenceAtBlockAsync(target.x(), target.y() - 1, target.z(), GetChunkFlags.SET_TICKING)
                    .thenCompose(ground -> ground == null ? CompletableFuture.completedFuture(null)
                        : chunks.getChunkSectionReferenceAtBlockAsync(target.x(), target.y() + 1, target.z(), GetChunkFlags.SET_TICKING));
            landing.copy().orTimeout(8, TimeUnit.SECONDS).whenCompleteAsync((loaded, failure) -> {
                    if (!ready(store, world)) {
                        finish(tell, "Travessia cancelada antes da chegada.");
                        return;
                    }
                    if (failure != null || loaded == null || !IslandMobility.present(world, target, islands.mobility().pad())
                        || !IslandSpawns.safe(world, target) || IslandSpawns.occupied(world, target)) {
                        arrive(world, store, tell, index + 1);
                        return;
                    }
                    var transform = store.getComponent(ref, TransformComponent.getComponentType());
                    state.travelAgain = System.nanoTime() + TimeUnit.SECONDS.toNanos(islands.mobility().travel().cooldown());
                    var arrival = new Vector3d(target.x() + .5, target.y(), target.z() + .5);
                    store.putComponent(ref, Teleport.getComponentType(), player
                        ? Teleport.createForPlayer(arrival, transform.getRotation())
                        : Teleport.createExact(arrival, transform.getRotation()));
                    if (!player) BotCombatLog.gear(ref, "travel", "station");
                    finish(tell, "Você chegou a outra estação.");
                }, world);
        }

        private void finish(Consumer<String> tell, String message) {
            state.travelling = false;
            if (ref.isValid()) tell.accept(message);
        }
    }

    private static boolean recentCombat(IslandMobility.State state, long now) {
        return state.combatAt != 0 && now - state.combatAt < COMBAT_WAIT;
    }

    static List<Site> destinations(List<Site> stations, Site source, Vector3dc aim, Arena arena, Direction direction, int range) {
        return destinations(stations, source, aim, arena, direction, range, null);
    }

    private static List<Site> destinations(List<Site> stations, Site source, Vector3dc aim, Arena arena,
                                            Direction direction, int range, Vector3dc goal) {
        var from = new Vector3d(source.x() + .5, source.y(), source.z() + .5);
        var center = arena == null ? null : new Vector3d(arena.x() + .5, arena.y() + 1, arena.z() + .5);
        double originDistance = center == null ? 0 : from.distance(center);
        return stations.stream().distinct()
            .filter(site -> {
                double distance = IslandSpawns.distanceSquared(site, from);
                if (distance < MIN_ROUTE * MIN_ROUTE || distance > (double) range * range) return false;
                if (goal != null && Math.sqrt(IslandSpawns.distanceSquared(site, goal)) + MIN_ROUTE > from.distance(goal)) return false;
                double toArena = center == null ? 0 : Math.sqrt(IslandSpawns.distanceSquared(site, center));
                if (arena != null && toArena <= (double) arena.radius() + ARENA_BUFFER) return false;
                int height = site.y() - source.y();
                return switch (direction) {
                    case UP -> height >= MIN_HEIGHT_CHANGE;
                    case DOWN -> height <= -MIN_HEIGHT_CHANGE;
                    case ARENA -> toArena + MIN_ROUTE <= originDistance;
                    case AHEAD, AUTOMATIC -> {
                        double dx = (double) site.x() - source.x(), dz = (double) site.z() - source.z();
                        yield dx * aim.x() + dz * aim.z() >= .55 * Math.hypot(dx, dz) && (dx != 0 || dz != 0);
                    }
                };
            }).sorted(Comparator.comparingDouble(site -> goal == null
                ? IslandSpawns.distanceSquared(site, direction == Direction.ARENA ? center : from)
                : landingCost(site, goal)))
            .limit(5).toList();
    }

    // Two nearby map markers can be separated by an entire island layer.
    static double landingCost(Site site, Vector3dc goal) {
        return Math.sqrt(IslandSpawns.distanceSquared(site, goal)) + 3 * Math.abs(site.y() - goal.y());
    }

    public static final class Combat extends DamageEventSystem {
        @Override
        public Query<EntityStore> getQuery() {
            return Query.or(PlayerRef.getComponentType(), TransformComponent.getComponentType());
        }

        @Override
        public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getInspectDamageGroup(); }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            var world = store.getExternalData().getWorld();
            if (damage.isCancelled() || damage.getAmount() <= 0 || !(damage.getSource() instanceof Damage.EntitySource source)
                || !(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
                || !islands.mobility().travel().enabled()) return;
            var attacker = source.getRef();
            long now = System.nanoTime();
            var stateType = PvPArenaPlugin.instance.mobilityState;
            if (chunk.getComponent(index, PlayerRef.getComponentType()) != null
                || MatchBots.body(chunk.getReferenceTo(index), store) != null) {
                buffer.ensureAndGetComponent(chunk.getReferenceTo(index), stateType).combatAt = now;
            }
            if (attacker != null && attacker.isValid() && attacker.getStore() == store
                && (store.getComponent(attacker, PlayerRef.getComponentType()) != null || MatchBots.body(attacker, store) != null)) {
                buffer.ensureAndGetComponent(attacker, stateType).combatAt = now;
            }
        }
    }
}
