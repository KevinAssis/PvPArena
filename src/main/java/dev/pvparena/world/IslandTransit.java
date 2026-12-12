package dev.pvparena.world;

import java.util.Comparator;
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
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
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
    private static final int RACE_LOCK_SECONDS = 12;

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
        var departure = IslandMobility.departure(world, islands, transform.getPosition(), tell);
        if (departure == null) return;
        var arena = race.activeArena();
        Direction direction = requested == Direction.AUTOMATIC ? (arena == null ? Direction.AHEAD : Direction.ARENA) : requested;
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        float yaw = head == null ? transform.getRotation().yaw() : head.getRotation().yaw();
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
        new Trip(ref, islands, departure, targets, arena, now, state).check(world, store, tell);
    }

    private record Trip(Ref<EntityStore> ref, IslandWorldGenerator islands, Site source, List<Site> targets,
                        Arena arena, long started, IslandMobility.State state) {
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
            world.getChunkStore().getChunkReferenceAsync(ChunkUtil.indexChunkFromBlock(target.x(), target.z()), GetChunkFlags.SET_TICKING)
                .copy().orTimeout(8, TimeUnit.SECONDS).whenCompleteAsync((loaded, failure) -> {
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
                    store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(
                        new Vector3d(target.x() + .5, target.y(), target.z() + .5), transform.getRotation()));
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
        var from = new Vector3d(source.x() + .5, source.y(), source.z() + .5);
        var center = arena == null ? null : new Vector3d(arena.x() + .5, arena.y() + 1, arena.z() + .5);
        double originDistance = center == null ? 0 : from.distance(center);
        return stations.stream().distinct()
            .filter(site -> {
                double distance = IslandSpawns.distanceSquared(site, from);
                if (distance < MIN_ROUTE * MIN_ROUTE || distance > (double) range * range) return false;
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
            }).sorted(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, direction == Direction.ARENA ? center : from)))
            .limit(5).toList();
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
            if (chunk.getComponent(index, PlayerRef.getComponentType()) != null) {
                buffer.ensureAndGetComponent(chunk.getReferenceTo(index), stateType).combatAt = now;
            }
            if (attacker != null && attacker.isValid() && attacker.getStore() == store
                && store.getComponent(attacker, PlayerRef.getComponentType()) != null) {
                buffer.ensureAndGetComponent(attacker, stateType).combatAt = now;
            }
        }
    }
}
