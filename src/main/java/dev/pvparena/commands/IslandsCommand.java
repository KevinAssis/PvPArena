package dev.pvparena.commands;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.world.IslandRecovery;
import dev.pvparena.world.IslandTerrainReset;

public final class IslandsCommand extends AbstractCommand {
    private CompletableFuture<World> opening;

    public IslandsCommand() {
        super("ilhas", "server.pvp.command.ilhas.description");
        addAliases("pvpislands");
        requireNoPermission();
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) {
            context.sendMessage(L10n.message("pvp.command.islands.playerOnly"));
            return CompletableFuture.completedFuture(null);
        }
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        World origin = store.getExternalData().getWorld();
        if (IslandTerrainReset.supports(origin)) {
            context.sendMessage(L10n.message("pvp.command.islands.alreadyThere"));
            return CompletableFuture.completedFuture(null);
        }

        var id = context.sender().getUuid();
        boolean operator = PermissionsModule.get().getGroupsForUser(id).contains("hytale:Admin");
        return destination(Universe.get(), operator, () -> CompletableFuture.completedFuture(origin).thenComposeAsync(world -> {
            if (!ref.isValid() || store.getComponent(ref, Teleport.getComponentType()) != null
                || !PermissionsModule.get().getGroupsForUser(id).contains("hytale:Admin")) {
                return CompletableFuture.completedFuture(null);
            }
            var position = store.getComponent(ref, TransformComponent.getComponentType());
            if (position == null) return CompletableFuture.completedFuture(null);
            context.sendMessage(L10n.message("pvp.command.islands.creating"));
            return InstancesPlugin.get().spawnInstance(IslandTerrainReset.INSTANCE, world, position.getTransform().clone());
        }, origin)).thenAcceptAsync(target -> {
            if (!ref.isValid() || store.getComponent(ref, Teleport.getComponentType()) != null) return;
            if (target == null || !target.isAlive() || !IslandTerrainReset.supports(target)) {
                context.sendMessage(L10n.message("pvp.command.islands.noInstance"));
                return;
            }
            var position = store.getComponent(ref, TransformComponent.getComponentType());
            if (position != null) {
                InstancesPlugin.teleportPlayerToInstance(ref, store, target, position.getTransform().clone());
            }
        }, origin).exceptionally(failure -> {
            PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                .log("Não foi possível abrir as ilhas pelo comando /ilhas");
            context.sendMessage(L10n.message("pvp.command.islands.enterFailed"));
            return null;
        });
    }

    // Share the disk lookup and creation so simultaneous operators cannot spawn two copies.
    synchronized CompletableFuture<World> destination(Universe universe, boolean operator,
                                                       Supplier<CompletableFuture<World>> spawn) {
        if (opening != null && !opening.isDone()) return opening;
        var existing = findExisting(universe);
        if (!operator) return existing;
        var result = existing.thenCompose(world -> world != null ? CompletableFuture.completedFuture(world) : spawn.get());
        opening = result;
        result.whenComplete((world, error) -> {
            synchronized (this) {
                if (opening == result) opening = null;
            }
        });
        return result;
    }

    private static CompletableFuture<World> findExisting(Universe universe) {
        World open = universe.getWorlds().values().stream()
            .filter(world -> world.isAlive() && IslandTerrainReset.supports(world))
            .max(Comparator.comparingInt(World::getPlayerCount).thenComparing(World::getName))
            .orElse(null);
        if (open != null) return CompletableFuture.completedFuture(open);

        return CompletableFuture.supplyAsync(() -> {
            try (var worlds = Files.list(universe.getWorldsPath())) {
                return worlds.filter(path -> IslandTerrainReset.isIslandInstanceName(path.getFileName().toString()))
                    .filter(path -> Files.isRegularFile(path.resolve("config.json")))
                    .max(Comparator.comparingLong(path -> path.resolve("config.json").toFile().lastModified()))
                    .map(path -> path.getFileName().toString()).orElse(null);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }).thenCompose(name -> name == null ? CompletableFuture.completedFuture(null) : IslandRecovery.reopen(name));
    }
}
