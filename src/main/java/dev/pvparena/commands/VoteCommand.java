package dev.pvparena.commands;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.state.GameManager;

public final class VoteCommand extends AbstractCommand {

    public VoteCommand() {
        super("pvpvotar", "server.pvp.command.pvpvotar.description");
        addAliases("pvpvote");
        requireNoPermission();
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) {
            context.sendMessage(L10n.message("pvp.command.vote.playerOnly"));
            return CompletableFuture.completedFuture(null);
        }
        Ref<EntityStore> ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);

        var store = ref.getStore();
        var world = store.getExternalData().getWorld();
        return CompletableFuture.runAsync(() -> {
            if (!ref.isValid()) return;
            var config = GameManager.getConfig(store);
            if (config == null || !config.iniciado()) {
                context.sendMessage(L10n.message("pvp.command.vote.noMatch"));
                return;
            }
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player != null) GameManager.castVote(world, store, player.getUuid());
        }, world);
    }
}
