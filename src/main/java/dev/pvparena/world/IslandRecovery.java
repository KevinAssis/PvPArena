package dev.pvparena.world;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.DrainPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;

public final class IslandRecovery {
    private static final int REMOVE_CHECKS = 40;
    private static final Map<String, CompletableFuture<World>> REOPENING = new ConcurrentHashMap<>();
    private final Map<World, Map<PlayerRef, Return>> evacuated = new ConcurrentHashMap<>();
    private final Set<String> recovering = ConcurrentHashMap.newKeySet();

    public DrainPlayerFromWorldEvent onDrain(DrainPlayerFromWorldEvent event) {
        World source = event.getSourceWorld();
        if (!event.isRemovalExceptional() || !IslandTerrainReset.supports(source)) return event;

        PlayerRef player = event.getHolder().getComponent(PlayerRef.getComponentType());
        var position = event.getHolder().getComponent(TransformComponent.getComponentType());
        if (player != null && position != null) {
            evacuated.computeIfAbsent(source, ignored -> new ConcurrentHashMap<>())
                .put(player, new Return(event.getDestinationWorld(), position.getTransform().clone()));
        }
        return event;
    }

    public void onRemove(RemoveWorldEvent event) {
        World world = event.getWorld();
        if (!IslandTerrainReset.supports(world) || event.getRemovalReason() != RemoveWorldEvent.RemovalReason.EXCEPTIONAL) return;

        // The universe checks this flag after dispatching the removal event.
        world.getWorldConfig().setDeleteOnRemove(false);
        String name = world.getName();
        if (!recovering.add(name)) {
            evacuated.remove(world);
            return;
        }
        HytaleServer.get().getTaskScheduler().schedule(() -> reloadAfterRemoval(world, REMOVE_CHECKS), 250, TimeUnit.MILLISECONDS);
    }

    private void reloadAfterRemoval(World failedWorld, int checks) {
        Universe universe = Universe.get();
        String name = failedWorld.getName();
        if (universe.getWorld(name) == failedWorld && checks > 0) {
            HytaleServer.get().getTaskScheduler().schedule(() -> reloadAfterRemoval(failedWorld, checks - 1), 250, TimeUnit.MILLISECONDS);
            return;
        }

        var savedPlayers = evacuated.remove(failedWorld);
        Map<PlayerRef, Return> players = savedPlayers == null ? Map.of() : savedPlayers;
        CompletableFuture<World> reopening = universe.getWorld(name) == failedWorld
            ? CompletableFuture.failedFuture(new IllegalStateException("A instância com falha continua registrada."))
            : reopen(name);
        reopening.thenAccept(world -> {
            PvPArenaPlugin.instance.getLogger().atInfo().log("Instância PvP recuperada: %s", name);
            players.forEach((player, arrival) -> returnPlayer(world, player, arrival, REMOVE_CHECKS));
        }).whenComplete((ignored, failure) -> {
            if (failure != null) {
                PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                    .log("Não foi possível recuperar a instância PvP %s", name);
            }
            // Stop a repeated crash from sending the same players back into a loop.
            HytaleServer.get().getTaskScheduler().schedule(() -> recovering.remove(name), 60, TimeUnit.SECONDS);
        });
    }

    public static CompletableFuture<World> reopen(String name) {
        var opening = REOPENING.computeIfAbsent(name, key -> CompletableFuture.supplyAsync(() -> {
            Universe universe = Universe.get();
            World existing = universe.getWorld(key);
            return existing == null ? universe.loadWorld(key) : CompletableFuture.completedFuture(existing);
        }).thenCompose(future -> future));
        opening.whenComplete((world, failure) -> REOPENING.remove(name, opening));
        return opening;
    }

    private void returnPlayer(World world, PlayerRef player, Return arrival, int checks) {
        World fallback = arrival.fallback();
        if (!fallback.isAlive() || !world.isAlive()) return;
        fallback.execute(() -> {
            var ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            var store = ref.getStore();
            if (store.getExternalData().getWorld() != fallback
                || store.getComponent(ref, Teleport.getComponentType()) != null) return;

            Player entity = store.getComponent(ref, Player.getComponentType());
            if (entity == null) return;
            if (entity.isWaitingForClientReady()) {
                if (checks > 0) HytaleServer.get().getTaskScheduler().schedule(
                    () -> returnPlayer(world, player, arrival, checks - 1), 250, TimeUnit.MILLISECONDS);
                return;
            }

            store.addComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(world, arrival.position()));
            player.sendMessage(L10n.message("pvp.world.recovered"));
        });
    }

    private record Return(World fallback, Transform position) {}
}
