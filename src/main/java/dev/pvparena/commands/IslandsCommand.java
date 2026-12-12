package dev.pvparena.commands;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.world.IslandRecovery;
import dev.pvparena.world.IslandTerrainReset;

public final class IslandsCommand extends AbstractCommand {
    public IslandsCommand() {
        super("ilhas", "Entra nas ilhas do PvP");
        requireNoPermission();
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) {
            context.sendMessage(Message.raw("Use /ilhas no chat do jogo para entrar nas ilhas PvP."));
            return CompletableFuture.completedFuture(null);
        }
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        World origin = store.getExternalData().getWorld();
        if (IslandTerrainReset.supports(origin)) {
            context.sendMessage(Message.raw("Você já está nas ilhas PvP."));
            return CompletableFuture.completedFuture(null);
        }

        return destination(Universe.get()).thenAcceptAsync(target -> {
            if (!ref.isValid() || store.getComponent(ref, Teleport.getComponentType()) != null) return;
            if (target == null || !target.isAlive() || !IslandTerrainReset.supports(target)) {
                context.sendMessage(Message.raw("Nenhuma instância das ilhas PvP está disponível."));
                return;
            }
            var position = store.getComponent(ref, TransformComponent.getComponentType());
            if (position != null) {
                InstancesPlugin.teleportPlayerToInstance(ref, store, target, position.getTransform().clone());
            }
        }, origin).exceptionally(failure -> {
            PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                .log("Não foi possível abrir as ilhas pelo comando /ilhas");
            context.sendMessage(Message.raw("Não foi possível entrar nas ilhas PvP."));
            return null;
        });
    }

    static CompletableFuture<World> destination(Universe universe) {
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
