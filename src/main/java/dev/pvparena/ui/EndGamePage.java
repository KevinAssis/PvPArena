package dev.pvparena.ui;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.entity.entities.player.pages.BasicCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import dev.pvparena.state.GameManager;

public class EndGamePage extends BasicCustomUIPage {

    private static final int MAX_ROWS = 12;

    private final String result;
    private final String triggerText;
    private final List<GameManager.ScoreEntry> standings;

    public EndGamePage(@Nonnull PlayerRef playerRef, @Nonnull String result, @Nonnull String triggerText, @Nonnull List<GameManager.ScoreEntry> standings) {
        super(playerRef, CustomPageLifetime.CanDismiss);
        this.result = result;
        this.triggerText = triggerText;
        this.standings = standings;
    }

    @Override
    public void build(@Nonnull UICommandBuilder builder) {
        builder.append("EndGame.ui");
        builder.set("#GameTitle.Text", "Fim de Jogo");
        builder.set("#WinnerLabel.Text", result);
        builder.set("#TriggerLabel.Text", "Encerrado " + triggerText);

        Hud.appendRows(builder, "#StandingsList", standings, MAX_ROWS);
    }
}
