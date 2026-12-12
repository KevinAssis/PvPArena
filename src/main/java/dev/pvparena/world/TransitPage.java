package dev.pvparena.world;

import javax.annotation.Nonnull;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.state.ArenaRace;

final class TransitPage extends InteractiveCustomUIPage<TransitPage.Selection> {
    TransitPage(PlayerRef viewer) { super(viewer, CustomPageLifetime.CanDismiss, Selection.CODEC); }

    static final class Selection {
        static final BuilderCodec<Selection> CODEC = BuilderCodec.builder(Selection.class, Selection::new)
            .append(new KeyedCodec<>("Route", Codec.STRING), (s, v) -> s.route = v, s -> s.route).add().build();
        private String route;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder commands,
                      @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        commands.append("PvPTransit.ui");
        boolean arenaActive = ArenaRace.get(store).activeArena() != null;
        commands.set("#Arena.Visible", arenaActive);
        for (String button : new String[] {"Arena", "Forward", "Up", "Down", "Close"}) {
            events.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of("Route", button));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Selection selection) {
        var direction = switch (selection.route) {
            case "Arena" -> IslandTransit.Direction.AUTOMATIC;
            case "Forward" -> IslandTransit.Direction.AHEAD;
            case "Up" -> IslandTransit.Direction.UP;
            case "Down" -> IslandTransit.Direction.DOWN;
            case null, default -> null;
        };
        close();
        if (direction != null) {
            IslandTransit.begin(ref, store, store.getExternalData().getWorld(), direction,
                text -> playerRef.sendMessage(Message.raw(text)));
        }
    }
}
