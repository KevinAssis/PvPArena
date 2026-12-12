package dev.pvparena.ui;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.ScoreEvent;
import dev.pvparena.state.GameManager;

public final class ScoreHistoryPage extends InteractiveCustomUIPage<ScoreHistoryPage.Action> {
    private static final int PER_PAGE = 9;
    private int page;

    public ScoreHistoryPage(PlayerRef player) { super(player, CustomPageLifetime.CanDismiss, Action.CODEC); }

    static final class Action {
        static final BuilderCodec<Action> CODEC = BuilderCodec.builder(Action.class, Action::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (a, s) -> a.name = s, a -> a.name).add().build();
        private String name;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                      @Nonnull UIEventBuilder evt, @Nonnull Store<EntityStore> store) {
        cmd.append("PvPScoreHistory.ui");
        var config = GameManager.getConfig(store);
        var score = GameManager.getScore(ref, store, config);
        List<ScoreEvent> events = score == null ? List.of() : score.events().reversed();
        int pages = Math.max(1, Math.ceilDiv(events.size(), PER_PAGE));
        page = Math.clamp(page, 0, pages - 1);
        cmd.set("#Summary.Text", "Total " + GameManager.formatScore(GameManager.totalScore(score, config))
            + "  ·  " + GameManager.VictoryMode.of(config).label()
            + (config.subtractDeaths() ? "  ·  com desconto por morte" : ""));
        cmd.set("#Index.Text", (page + 1) + "/" + pages);
        cmd.set("#Previous.Visible", page > 0);
        cmd.set("#Next.Visible", page + 1 < pages);
        cmd.set("#Empty.Visible", events.isEmpty());
        for (int i = page * PER_PAGE; i < Math.min(events.size(), (page + 1) * PER_PAGE); i++) {
            var event = events.get(i);
            cmd.appendInline("#Rows", "Label { Anchor: (Height: 25); Style: (FontSize: 15, TextColor: #E3EBF7); }");
            double points = event.points();
            String delta = (points > 0 ? "+" : "") + GameManager.formatScore(points);
            cmd.set("#Rows[" + (i % PER_PAGE) + "].Text", delta + "  ·  " + event.description());
        }
        for (String button : List.of("Previous", "Next", "Close")) {
            evt.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of("Action", button));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Action action) {
        switch (action.name) {
            case "Previous" -> page--;
            case "Next" -> page++;
            case "Close" -> { close(); return; }
            case null, default -> { return; }
        }
        rebuild();
    }
}
