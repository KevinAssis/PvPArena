package dev.pvparena.commands;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import dev.pvparena.ui.ScoreHistoryPage;

public final class HistoryCommand extends AbstractCommand {
    public HistoryCommand() {
        super("pvphistorico", "server.pvp.command.pvphistorico.description");
        addAliases("pvphistory");
        requireNoPermission();
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        return CompletableFuture.runAsync(() -> {
            if (!ref.isValid() || ref.getStore() != store) return;
            var player = store.getComponent(ref, Player.getComponentType());
            var viewer = store.getComponent(ref, PlayerRef.getComponentType());
            if (player != null && viewer != null) player.getPageManager().openCustomPage(ref, store, new ScoreHistoryPage(viewer));
        }, store.getExternalData().getWorld());
    }
}
