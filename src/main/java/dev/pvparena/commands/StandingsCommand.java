package dev.pvparena.commands;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;

import dev.pvparena.util.L10n;
import dev.pvparena.state.GameManager;

public final class StandingsCommand extends AbstractCommand {
    private static final int PAGE_SIZE = 12;
    private final OptionalArg<Integer> page = withOptionalArg("pagina", "server.pvp.command.arg.standingsPage", ArgTypes.INTEGER);

    public StandingsCommand() {
        super("pvpplacar", "server.pvp.command.pvpplacar.description");
        addAliases("pvpstandings");
        requireNoPermission();
    }

    @Override protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        var world = store.getExternalData().getWorld();
        return CompletableFuture.runAsync(() -> {
            if (!ref.isValid() || ref.getStore() != store) return;
            var rows = GameManager.getStandings(world, store, GameManager.getConfig(store));
            int pages = Math.max(1, Math.ceilDiv(rows.size(), PAGE_SIZE));
            int selected = page.provided(context) ? Math.clamp(context.get(page), 1, pages) : 1;
            context.sendMessage(L10n.message("pvp.command.standings.heading").param("page", selected).param("pages", pages));
            for (int i = (selected - 1) * PAGE_SIZE; i < Math.min(selected * PAGE_SIZE, rows.size()); i++) {
                var row = rows.get(i);
                context.sendMessage(row.nameMessage().insert(" · " + GameManager.formatScore(row.score())));
            }
        }, world);
    }
}
