package dev.pvparena.ui;

import java.util.List;
import java.util.UUID;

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

import dev.pvparena.util.L10n;
import dev.pvparena.persistencia.ScoreEvent;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.MatchHistory;

public final class ScoreHistoryPage extends InteractiveCustomUIPage<ScoreHistoryPage.Action> {
    private static final int PER_PAGE = 9;
    private int page;
    private UUID selected;
    private List<MatchHistory.Participant> participants = List.of();
    private int index;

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
        participants = MatchHistory.get(store).participants(store, config);
        if (selected == null) selected = playerRef.getUuid();
        index = 0;
        for (int i = 0; i < participants.size(); i++) {
            if (participants.get(i).id().equals(selected)) { index = i; break; }
        }
        var person = participants.isEmpty() ? null : participants.get(index);
        if (person != null && !person.id().equals(selected)) { selected = person.id(); page = 0; }
        var score = person == null ? null : person.score();
        String name = person == null ? playerRef.getUsername() : person.name();
        cmd.set("#Participant.Text", name + "  ·  " + (index + 1) + "/" + Math.max(1, participants.size()));
        cmd.set("#PrevPlayer.Visible", participants.size() > 1);
        cmd.set("#NextPlayer.Visible", participants.size() > 1);
        cmd.set("#Mine.Visible", !selected.equals(playerRef.getUuid()));
        int pages = Math.max(1, Math.ceilDiv(score == null ? 0 : score.eventCount(), PER_PAGE));
        page = Math.clamp(page, 0, pages - 1);
        List<ScoreEvent> events = score == null ? List.of() : score.recentEvents(page * PER_PAGE, PER_PAGE);
        cmd.set("#Summary.Text", L10n.text(playerRef, "pvp.ui.scoreHistory.summary", GameManager.formatScore(GameManager.totalScore(score, config)))
            + "  ·  " + GameManager.VictoryMode.of(config).label(playerRef)
            + (config.subtractDeaths() ? "  ·  " + L10n.text(playerRef, "pvp.ui.scoreHistory.deathPenalty") : ""));
        cmd.set("#Index.Text", (page + 1) + "/" + pages);
        cmd.set("#First.Visible", page > 0);
        cmd.set("#Last.Visible", page + 1 < pages);
        cmd.set("#Previous.Visible", page > 0);
        cmd.set("#Next.Visible", page + 1 < pages);
        cmd.set("#Empty.Visible", events.isEmpty());
        for (int i = 0; i < events.size(); i++) {
            var event = events.get(i);
            cmd.appendInline("#Rows", "Label { Anchor: (Height: 25); Style: (FontSize: 15, TextColor: #E3EBF7); }");
            double points = event.points();
            String delta = (points > 0 ? "+" : "") + GameManager.formatScore(points);
            cmd.set("#Rows[" + i + "].Text", delta + "  ·  " + event.displayDescription(playerRef));
        }
        for (String button : List.of("PrevPlayer", "NextPlayer", "Mine", "First", "Previous", "Next", "Last", "Close")) {
            evt.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of("Action", button));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Action action) {
        switch (action.name) {
            case "PrevPlayer", "NextPlayer" -> {
                if (participants.isEmpty()) return;
                int step = "PrevPlayer".equals(action.name) ? -1 : 1;
                selected = participants.get(Math.floorMod(index + step, participants.size())).id();
                page = 0;
            }
            case "Mine" -> { selected = playerRef.getUuid(); page = 0; }
            case "First" -> page = 0;
            case "Last" -> page = Integer.MAX_VALUE;
            case "Previous" -> page--;
            case "Next" -> page++;
            case "Close" -> { close(); return; }
            case null, default -> { return; }
        }
        rebuild();
    }
}
