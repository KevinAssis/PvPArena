package dev.pvparena.ui;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.GameManager;
import dev.pvparena.world.IslandTerrainReset;

public class MenuPvP extends InteractiveCustomUIPage<MenuPvP.PageData> {

    private static final String ACTION_START = "StartGame";
    private static final String ACTION_VOTE = "Vote";
    private static final String ACTION_CLOSE = "Close";

    private final PvPConfig config;
    private Boolean confirmTerrainReset;

    public MenuPvP(@Nonnull PlayerRef playerRef, @Nonnull PvPConfig config) {
        super(playerRef, CustomPageLifetime.CanDismiss, PageData.CODEC);
        this.config = config;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder evt, @Nonnull Store<EntityStore> store) {
        cmd.append("MenuPvP.ui");

        checkBox(cmd, evt, "CountNonPlayerDeaths", config.countNonPlayerDeaths());
        checkBox(cmd, evt, "CountNonPlayerKills", config.countNonPlayerKills());
        checkBox(cmd, evt, "SubtractDeaths", config.subtractDeaths());
        checkBox(cmd, evt, "EffectPlayerKills", config.effectPlayerKills());
        checkBox(cmd, evt, "EffectEntityKills", config.effectEntityKills());
        checkBox(cmd, evt, "EffectPlayerDeaths", config.effectPlayerDeaths());
        checkBox(cmd, evt, "EffectEntityDeaths", config.effectEntityDeaths());
        textField(cmd, evt, "VictoryScoreField", Integer.toString(config.victoryScore()));
        checkBox(cmd, evt, "EffectsByScore", config.effectsByScore());
        checkBox(cmd, evt, "AllowNegativeScore", config.allowNegativeScore());
        textField(cmd, evt, "KillHealthPercent", signedRate(config.killHealthPercent()));
        textField(cmd, evt, "KillDamagePercent", signedRate(config.killDamagePercent()));
        textField(cmd, evt, "DeathHealthPercent", signedRate(config.deathHealthPercent()));
        textField(cmd, evt, "DeathDamagePercent", signedRate(config.deathDamagePercent()));
        textField(cmd, evt, "ScoreHealthPercent", signedRate(config.scoreHealthPercent()));
        textField(cmd, evt, "ScoreDamagePercent", signedRate(config.scoreDamagePercent()));
        updateEffectFields(cmd);
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#EffectDetailsButton", EventData.of("Action", "EffectDetails"));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#HistoryButton", EventData.of("Action", "History"));
        checkBox(cmd, evt, "RaceEnabled", config.raceEnabled());
        checkBox(cmd, evt, "RaceFrontEffect", config.raceFrontEffect());
        checkBox(cmd, evt, "RaceBackEffect", config.raceBackEffect());
        textField(cmd, evt, "RaceSeconds", Integer.toString(config.raceSeconds()));
        textField(cmd, evt, "RaceFirst", Integer.toString(config.raceFirst()));
        textField(cmd, evt, "RaceSecond", Integer.toString(config.raceSecond()));
        textField(cmd, evt, "RaceThird", Integer.toString(config.raceThird()));
        textField(cmd, evt, "RaceMinDistanceRatio", Double.toString(config.raceMinDistanceRatio()));
        textField(cmd, evt, "RaceArenaMaxDistance", Integer.toString(config.raceArenaMaxDistance()));
        cmd.set("#VictoryModeButton.Text", L10n.text(playerRef, "pvp.ui.menuPvP.victoryMode", GameManager.VictoryMode.of(config).label(playerRef)));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#VictoryModeButton", EventData.of("Action", "VictoryMode"));
        cmd.set("#VoteStatus.Text", voteStatusText(store));
        boolean canReset = canResetTerrain(store.getExternalData().getWorld());
        cmd.set("#ResetTerrainButton.Visible", canReset);
        cmd.set("#ResetStartButton.Visible", canReset);
        cmd.set("#TerrainEditorButton.Visible", canReset);
        if (canReset) {
            evt.addEventBinding(CustomUIEventBindingType.Activating, "#TerrainEditorButton",
                EventData.of("Action", "TerrainEditor"));
            evt.addEventBinding(CustomUIEventBindingType.Activating, "#ResetTerrainButton",
                EventData.of("Action", "ResetTerrain"));
            evt.addEventBinding(CustomUIEventBindingType.Activating, "#ResetStartButton",
                EventData.of("Action", "ResetStart"));
        }

        evt.addEventBinding(CustomUIEventBindingType.Activating, "#StartButton",
            new EventData().put("Action", ACTION_START));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#VoteButton",
            new EventData().put("Action", ACTION_VOTE));
        evt.addEventBinding(CustomUIEventBindingType.Activating, "#PvPCloseButton",
            new EventData().put("Action", ACTION_CLOSE));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        if (data.action == null) {
            sendUpdate();
            return;
        }

        World world = store.getExternalData().getWorld();

        switch (data.action) {
            case "CountNonPlayerDeaths" -> config.countNonPlayerDeaths(Boolean.TRUE.equals(data.value));
            case "CountNonPlayerKills" -> config.countNonPlayerKills(Boolean.TRUE.equals(data.value));
            case "EffectPlayerKills" -> config.effectPlayerKills(Boolean.TRUE.equals(data.value));
            case "EffectEntityKills" -> config.effectEntityKills(Boolean.TRUE.equals(data.value));
            case "EffectPlayerDeaths" -> config.effectPlayerDeaths(Boolean.TRUE.equals(data.value));
            case "EffectEntityDeaths" -> config.effectEntityDeaths(Boolean.TRUE.equals(data.value));
            case "EffectsByScore" -> {
                config.effectsByScore(Boolean.TRUE.equals(data.value));
                GameManager.refreshEffects(world);
                UICommandBuilder update = new UICommandBuilder();
                updateEffectFields(update);
                sendUpdate(update);
            }
            case "RaceEnabled" -> {
                config.raceEnabled(Boolean.TRUE.equals(data.value));
                if (!config.raceEnabled()) ArenaRace.get(store).reset();
                Hud.refresh(world);
            }
            case "RaceFrontEffect" -> config.raceFrontEffect(Boolean.TRUE.equals(data.value));
            case "RaceBackEffect" -> config.raceBackEffect(Boolean.TRUE.equals(data.value));
            case "RaceSeconds", "RaceFirst", "RaceSecond", "RaceThird", "RaceArenaMaxDistance" ->
                updateRaceNumber(data.action, data.text);
            case "RaceMinDistanceRatio" -> {
                if (data.text != null) {
                    try {
                        config.raceMinDistanceRatio(Double.parseDouble(data.text.strip().replace(',', '.')));
                    } catch (NumberFormatException ignored) {
                        // Mantém o último valor válido enquanto o campo é editado.
                    }
                }
            }
            case "VictoryMode" -> {
                GameManager.VictoryMode mode = GameManager.VictoryMode.of(config).next();
                config.victoryMode(mode.name());
                GameManager.refreshEffects(world);
                sendUpdate(new UICommandBuilder().set("#VictoryModeButton.Text", L10n.text(playerRef, "pvp.ui.menuPvP.victoryMode", mode.label(playerRef))));
            }
            case "SubtractDeaths" -> {
                config.subtractDeaths(Boolean.TRUE.equals(data.value));
                GameManager.refreshEffects(world);
            }
            case "AllowNegativeScore" -> {
                config.allowNegativeScore(Boolean.TRUE.equals(data.value));
                GameManager.refreshEffects(world);
            }
            case "VictoryScoreField" -> {
                if (data.text != null) {
                    try {
                        config.victoryScore(Math.max(1, Integer.parseInt(data.text.strip())));
                    } catch (NumberFormatException ignored) {
                        // Enquanto o campo está incompleto, conserva o último valor válido.
                    }
                }
            }
            case "KillHealthPercent", "KillDamagePercent", "DeathHealthPercent", "DeathDamagePercent",
                 "ScoreHealthPercent", "ScoreDamagePercent" ->
                updateEffectRate(world, data.action, data.text);
            case "EffectDetails" -> {
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) {
                    player.getPageManager().openCustomPage(ref, store, new EffectDetailsPage(playerRef));
                }
            }
            case "History" -> {
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) player.getPageManager().openCustomPage(ref, store, new ScoreHistoryPage(playerRef));
            }
            case ACTION_START -> {
                GameManager.startGame(world, store);
                close();
            }
            case ACTION_VOTE -> {
                GameManager.castVote(world, store, playerRef.getUuid());
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null && player.getPageManager().getCustomPage() == this) {
                    UICommandBuilder update = new UICommandBuilder();
                    update.set("#VoteStatus.Text", voteStatusText(store));
                    sendUpdate(update);
                }
            }
            case "TerrainEditor" -> {
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null && canResetTerrain(world)) {
                    try {
                        player.getPageManager().openCustomPage(ref, store, new TerrainEditor(playerRef, world, config));
                    } catch (java.io.IOException | RuntimeException error) {
                        playerRef.sendMessage(L10n.message("pvp.ui.menuPvP.editorFailed"));
                    }
                }
            }
            case "ResetTerrain" -> resetTerrain(world, false);
            case "ResetStart" -> resetTerrain(world, true);
            case ACTION_CLOSE -> close();
            default -> sendUpdate();
        }
    }

    private boolean canResetTerrain(World world) {
        return IslandTerrainReset.supports(world)
            && PermissionsModule.get().hasPermission(playerRef.getUuid(), IslandTerrainReset.PERMISSION);
    }

    private void resetTerrain(World world, boolean start) {
        UICommandBuilder update = new UICommandBuilder();
        update.set("#ResetTerrainButton.Text", L10n.text(playerRef, "pvp.ui.menuPvP.regenerateTerrain"));
        update.set("#ResetStartButton.Text", L10n.text(playerRef, "pvp.ui.menuPvP.regenerateAndStart"));
        if (!canResetTerrain(world) || config.iniciado() || IslandTerrainReset.isRunning(world)) {
            confirmTerrainReset = null;
            update.set("#ResetStatus.Text", L10n.text(playerRef, "pvp.ui.menuPvP.resetAvailable"));
        } else if (!java.util.Objects.equals(confirmTerrainReset, start)) {
            confirmTerrainReset = start;
            update.set(start ? "#ResetStartButton.Text" : "#ResetTerrainButton.Text", start ? L10n.text(playerRef, "pvp.ui.menuPvP.confirmStart") : L10n.text(playerRef, "pvp.ui.menuPvP.confirmReset"));
            update.set("#ResetStatus.Text", L10n.text(playerRef, "pvp.ui.menuPvP.resetWarning"));
        } else {
            confirmTerrainReset = null;
            IslandTerrainReset.start(world, start);
            close();
            return;
        }
        sendUpdate(update);
    }

    private static void checkBox(UICommandBuilder cmd, UIEventBuilder evt, String id, boolean checked) {
        String selector = "#" + id + " #CheckBox";
        cmd.set(selector + ".Value", checked);
        evt.addEventBinding(CustomUIEventBindingType.ValueChanged, selector,
            EventData.of("Action", id).put("@Value", selector + ".Value"), false);
    }

    private static void textField(UICommandBuilder cmd, UIEventBuilder evt, String id, String value) {
        String selector = "#" + id;
        cmd.set(selector + ".Value", value);
        evt.addEventBinding(CustomUIEventBindingType.ValueChanged, selector,
            EventData.of("Action", id).put("@Text", selector + ".Value"), false);
    }

    private void updateRaceNumber(String action, @Nullable String input) {
        if (input == null) return;
        try {
            int number = Integer.parseInt(input.strip());
            switch (action) {
                case "RaceSeconds" -> config.raceSeconds(Math.clamp(number, 1, 86400));
                case "RaceFirst" -> config.raceFirst(Math.max(0, number));
                case "RaceSecond" -> config.raceSecond(Math.max(0, number));
                case "RaceThird" -> config.raceThird(Math.max(0, number));
                case "RaceArenaMaxDistance" -> config.raceArenaMaxDistance(number);
            }
        } catch (NumberFormatException ignored) {
            // Mantém o último valor válido enquanto o campo é editado.
        }
    }

    private void updateEffectRate(World world, String action, @Nullable String input) {
        if (input == null) {
            return;
        }

        double percent;
        try {
            percent = Double.parseDouble(input.strip().replace(',', '.'));
        } catch (NumberFormatException ignored) {
            return;
        }
        if (!Double.isFinite(percent)) {
            return;
        }

        switch (action) {
            case "KillHealthPercent" -> config.killHealthPercent(percent);
            case "KillDamagePercent" -> config.killDamagePercent(percent);
            case "DeathHealthPercent" -> config.deathHealthPercent(percent);
            case "DeathDamagePercent" -> config.deathDamagePercent(percent);
            case "ScoreHealthPercent" -> config.scoreHealthPercent(percent);
            case "ScoreDamagePercent" -> config.scoreDamagePercent(percent);
        }
        GameManager.refreshEffects(world);
    }

    private void updateEffectFields(UICommandBuilder cmd) {
        cmd.set("#EventEffectFields.Visible", !config.effectsByScore());
        cmd.set("#RaceEffectGroup.Visible", !config.effectsByScore());
        cmd.set("#ScoreEffectFields.Visible", config.effectsByScore());
    }

    private static String signedRate(double percent) {
        if (!Double.isFinite(percent) || percent == 0) return "0";
        return (percent > 0 ? "+" : "") + Double.toString(percent).replace('.', ',');
    }

    private String voteStatusText(@Nonnull Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        int total = world.getPlayerRefs().size();
        int yes = GameManager.currentVoteYes(world);
        return total > 0 ? L10n.text(playerRef, "pvp.ui.menuPvP.voteStatus", yes, total) : "";
    }

    public static class PageData {
        @Nullable public String action;
        @Nullable public Boolean value;
        @Nullable public String text;

        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(
            PageData.class,
            PageData::new
        )
        .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
        .add()
        .append(new KeyedCodec<>("@Value", Codec.BOOLEAN), (d, v) -> d.value = v, d -> d.value)
        .add()
        .append(new KeyedCodec<>("@Text", Codec.STRING), (d, v) -> d.text = v, d -> d.text)
        .add()
        .build();
    }
}
