package dev.pvparena.ui;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

import org.joml.Vector3dc;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.GameManager.ScoreEntry;
import dev.pvparena.world.MatchNetwork;
import dev.pvparena.world.Wayfinding;

public class Hud extends CustomUIHud {
    private static final String SCOREBOARD = layout("Hud.ui");
    private static final String SCORE_ROW = layout("PlayerRow.ui");

    private static String layout(String file) {
        // A HUD can be sent during join, before the client activates downloaded UI documents.
        try (var input = Hud.class.getResourceAsStream("/Common/UI/Custom/" + file)) {
            if (input == null) throw new IllegalStateException("Layout PvP ausente: " + file);
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }
    private static final int MAX_HUD_ROWS = 14;
    private static final String LAYER = "dev.killnerdado.Hud";
    private static final Map<UUID, Hud> INSTANCES = new ConcurrentHashMap<>();

    private record Row(String name, int team, String total, String health, String damage) {
        static Row of(ScoreEntry score) {
            return new Row(score.username(), score.teamNumber(), GameManager.formatScore(score.score()),
                percent(score.effects().healthPercent()), percent(score.effects().damagePercent()));
        }

        void write(UICommandBuilder builder, String row, Row previous) {
            if (previous == null || team != previous.team || !name.equals(previous.name)) {
                if (team == 0) builder.set(row + " #PlayerName.Text", name);
                else builder.set(row + " #PlayerName.Text", L10n.message("pvp.team.name").param("number", team));
            }
            if (previous == null || !total.equals(previous.total)) builder.set(row + " #PlayerTotal.Text", total);
            if (previous == null || !health.equals(previous.health)) builder.set(row + " #PlayerHealth.Text", health);
            if (previous == null || !damage.equals(previous.damage)) builder.set(row + " #PlayerDamage.Text", damage);
        }
    }

    private record Board(List<Row> rows, int raceHeight, int guideHeight) {}
    private Board lastBoard;
    private String raceStatus = "";
    private String arenaGuide = "";

    public Hud(@Nonnull PlayerRef player) {
        super(player, LAYER);
        INSTANCES.put(player.getUuid(), this);
    }

    @Override
    protected void build(@Nonnull UICommandBuilder builder) {
        lastBoard = null;
        raceStatus = "";
        arenaGuide = "";
        builder.appendInline(null, SCOREBOARD);
    }

    public static void forget(UUID playerId) {
        INSTANCES.remove(playerId);
    }

    public static void refresh(World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<ScoreEntry> rows = GameManager.getStandings(world, store, GameManager.getConfig(store));
        UICommandBuilder builder = new UICommandBuilder().clear("#PlayerList");
        Anchor panel = new Anchor();
        panel.setTop(Value.of(150));
        panel.setRight(Value.of(20));
        ArenaRace arena = ArenaRace.get(store);
        var center = arena.center();
        int raceHeight = arena.hasHudStatus() ? 22 : 0;
        int guideHeight = center == null ? 0 : 22;
        panel.setWidth(Value.of(336));
        panel.setHeight(Value.of(70 + Math.min(rows.size(), MAX_HUD_ROWS) * 22 + raceHeight + guideHeight));
        Anchor raceRow = new Anchor();
        raceRow.setHeight(Value.of(raceHeight));
        Anchor guideRow = new Anchor();
        guideRow.setHeight(Value.of(guideHeight));
        builder.setObject("#RaceStatus.Anchor", raceRow);
        builder.setObject("#ArenaGuide.Anchor", guideRow);
        builder.set("#ArenaGuide.Visible", center != null);
        builder.setObject("#ScoreboardHud.Anchor", panel);
        var board = new Board(rows.stream().limit(MAX_HUD_ROWS).map(Row::of).toList(), raceHeight, guideHeight);
        boolean optimize = MatchNetwork.enabled() && dev.pvparena.world.IslandTerrainReset.supports(world);
        boolean built = false;
        for (PlayerRef player : world.getPlayerRefs()) {
            Hud hud = INSTANCES.get(player.getUuid());
            if (hud == null) continue;
            var previous = optimize ? hud.lastBoard : null;
            if (board.equals(previous)) continue;
            if (previous != null && previous.raceHeight == raceHeight && previous.guideHeight == guideHeight
                && previous.rows.size() == board.rows.size()) {
                var delta = new UICommandBuilder();
                for (int i = 0; i < board.rows.size(); i++) {
                    board.rows.get(i).write(delta, "#PlayerList[" + i + "]", previous.rows.get(i));
                }
                hud.update(false, delta);
            } else {
                if (!built) {
                    for (int i = 0; i < board.rows.size(); i++) {
                        builder.appendInline("#PlayerList", SCORE_ROW);
                        board.rows.get(i).write(builder, "#PlayerList[" + i + "]", null);
                    }
                    built = true;
                }
                hud.update(false, builder);
            }
            hud.lastBoard = optimize ? board : null;
        }
        refreshArenaGuide(world, store, arena);
    }

    public static void refreshArenaGuide(World world, Store<EntityStore> store, ArenaRace race) {
        for (PlayerRef player : world.getPlayerRefs()) {
            UUID id = player.getUuid();
            Hud hud = INSTANCES.get(id);
            var ref = player.getReference();
            if (hud == null || ref == null || !ref.isValid() || ref.getStore() != store) continue;

            Vector3dc target = race.guideTarget(id);
            String status = race.hudLabel(player, target);
            String guide = "";
            if (target != null) {
                var transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (transform != null) {
                    boolean artifact = race.seekingArtifact(id);
                    guide = race.guideLabel(player) + Wayfinding.describe(transform.getPosition(), target,
                        Wayfinding.yaw(store, ref, transform), player, L10n.text(player, artifact ? "pvp.arena.artifact" : "pvp.arena.arena"),
                        L10n.text(player, artifact ? "pvp.arena.pickupPoint" : "pvp.arena.center"));
                }
            }
            if (status.equals(hud.raceStatus) && guide.equals(hud.arenaGuide)) continue;
            hud.raceStatus = status;
            hud.arenaGuide = guide;
            hud.update(false, new UICommandBuilder().set("#RaceStatus.Text", status).set("#ArenaGuide.Text", guide));
        }
    }

    static void appendRows(UICommandBuilder builder, String list, List<ScoreEntry> entries, int maxRows) {
        for (int index = 0; index < Math.min(entries.size(), maxRows); index++) {
            builder.appendInline(list, SCORE_ROW);
            Row.of(entries.get(index)).write(builder, list + "[" + index + "]", null);
        }
    }

    private static String percent(float value) {
        return value == 0 ? "—" : String.format(Locale.ROOT, "%+.1f%%", value);
    }
}
