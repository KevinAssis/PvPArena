package dev.pvparena.ui;

import java.util.Comparator;
import java.util.Locale;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.state.CombatEffects;
import dev.pvparena.state.GameManager;

final class EffectDetailsPage extends InteractiveCustomUIPage<MenuPvP.PageData> {
    private static final Locale BRAZILIAN_PORTUGUESE = Locale.forLanguageTag("pt-BR");
    private int selected;

    EffectDetailsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, MenuPvP.PageData.CODEC);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                      @Nonnull UIEventBuilder evt, @Nonnull Store<EntityStore> store) {
        cmd.append("EffectDetails.ui");
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#Previous", EventData.of("Action", "Previous"));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#Next", EventData.of("Action", "Next"));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#Refresh", EventData.of("Action", "Refresh"));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#Back", EventData.of("Action", "Back"));
        render(cmd, store);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull MenuPvP.PageData data) {
        switch (data.action) {
            case "Previous" -> selected--;
            case "Next" -> selected++;
            case "Back" -> {
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) {
                    player.getPageManager().openCustomPage(ref, store, new MenuPvP(playerRef, GameManager.getConfig(store)));
                }
                return;
            }
            case "Refresh" -> { }
            case null, default -> { return; }
        }
        UICommandBuilder update = new UICommandBuilder();
        render(update, store);
        sendUpdate(update);
    }

    private void render(UICommandBuilder cmd, Store<EntityStore> store) {
        var world = store.getExternalData().getWorld();
        var config = GameManager.getConfig(store);
        var players = world.getPlayerRefs().stream().filter(player -> {
            var ref = player.getReference();
            return ref != null && ref.isValid() && ref.getStore() == store;
        }).sorted(Comparator.comparing(PlayerRef::getUsername, String.CASE_INSENSITIVE_ORDER)).toList();

        boolean active = config.iniciado() && !players.isEmpty();
        cmd.set("#Breakdown.Visible", active);
        cmd.set("#SummaryHint.Visible", !active);
        cmd.set("#Previous.Visible", active && players.size() > 1);
        cmd.set("#Next.Visible", active && players.size() > 1);
        if (!active) return;

        selected = Math.floorMod(selected, players.size());
        var player = players.get(selected);
        var score = GameManager.getScore(player.getReference(), store, config);
        var breakdown = CombatEffects.breakdown(score, config);
        var applied = breakdown.applied();

        cmd.set("#SelectedPlayer.Text", player.getUsername() + "   " + (selected + 1) + "/" + players.size());
        cmd.set("#Mode.Text", config.effectsByScore() ? L10n.text(playerRef, "pvp.ui.effectDetails.byScore") : L10n.text(playerRef, "pvp.ui.effectDetails.byEvents"));
        cmd.set("#Events.Visible", !config.effectsByScore());
        cmd.set("#Points.Visible", config.effectsByScore());
        if (config.effectsByScore()) {
            renderSource(cmd, "#Points", L10n.text(playerRef, "pvp.ui.effectDetails.score", GameManager.formatScore(breakdown.points())),
                breakdown.score(), config.scoreHealthPercent(), config.scoreDamagePercent());
        } else {
            renderSource(cmd, "#Kills", L10n.text(playerRef, "pvp.ui.effectDetails.kills", breakdown.killEvents()), breakdown.kills(),
                config.killHealthPercent(), config.killDamagePercent());
            renderSource(cmd, "#Deaths", L10n.text(playerRef, "pvp.ui.effectDetails.deaths", breakdown.deathEvents()), breakdown.deaths(),
                config.deathHealthPercent(), config.deathDamagePercent());
        }
        cmd.set("#FinalHealth.Text", percent(applied.healthPercent()));
        cmd.set("#FinalDamage.Text", percent(applied.damagePercent()));
    }

    private static void renderSource(UICommandBuilder cmd, String id, String label, CombatEffects.Contribution effects,
                                     double healthRate, double damageRate) {
        cmd.set(id + " #Source.Text", label);
        cmd.set(id + " #Health.Text", percent(healthRate) + " → " + percent(effects.health()));
        cmd.set(id + " #Damage.Text", percent(damageRate) + " → " + percent(effects.damage()));
    }

    private static String percent(double value) {
        if (value == 0) return "0%";
        if (!Double.isFinite(value)) return "—";
        if (Math.abs(value) < .01) return (value > 0 ? "+" : "-") + "<0,01%";
        if (Math.abs(value) >= 10_000) return String.format(BRAZILIAN_PORTUGUESE, "%+.0e%%", value);
        String text = String.format(BRAZILIAN_PORTUGUESE, "%+.2f", value);
        if (text.endsWith(",00")) return text.substring(0, text.length() - 3) + "%";
        if (text.endsWith("0")) return text.substring(0, text.length() - 1) + "%";
        return text + "%";
    }
}
