package dev.pvparena.state;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.ui.EndGamePage;
import dev.pvparena.ui.Hud;
import dev.pvparena.world.ArenaCatalog;
import dev.pvparena.world.IslandTerrainReset;
import dev.pvparena.world.IslandSpawns;
import dev.pvparena.world.MatchBots;

public final class GameManager {

    public static final int WIN_ADVANTAGE = 2;

    private static final Map<UUID, Set<UUID>> VOTES = new ConcurrentHashMap<>();

    private GameManager() {}

    public record ScoreEntry(String username, int kills, int deaths, int race, double score, double distance,
                             CombatEffects effects, int teamNumber) {
        public Message nameMessage() {
            return teamNumber == 0 ? Message.raw(username) : L10n.message("pvp.team.name").param("number", teamNumber);
        }
        public String displayName(PlayerRef viewer) {
            return teamNumber == 0 ? username : L10n.text(viewer, "pvp.team.title", teamNumber);
        }
    }

    public static PvPConfig getConfig(@Nonnull Store<EntityStore> store) {
        return store.getResource(PvPConfig.getPvpConfigType());
    }

    public static Pontuacao getScore(Ref<EntityStore> ref, Store<EntityStore> store, PvPConfig config) {
        var bot = MatchBots.body(ref, store);
        Pontuacao score = bot == null ? store.getComponent(ref, Pontuacao.getComponentType()) : bot.score();
        return score != null && Objects.equals(score.matchId(), config.matchId()) ? score : null;
    }

    public static void applyEffects(Ref<EntityStore> ref, Store<EntityStore> store, PvPConfig config) {
        if (ref != null && ref.isValid() && ref.getStore() == store) {
            CombatEffects.of(getScore(ref, store, config), config).applyHealth(ref, store);
        }
    }

    public static void refreshEffects(World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        PvPConfig config = getConfig(store);
        for (var competitor : Competitor.list(store)) {
            applyEffects(competitor.ref(), store, config);
        }
        Hud.refresh(world);
    }

    public enum VictoryMode {
        KILLS("pvp.match.mode.kills"), RACE("pvp.match.mode.race"), COMBINED("pvp.match.mode.combined");

        private final String label;

        VictoryMode(String label) {
            this.label = label;
        }

        public String label(PlayerRef player) { return L10n.text(player, label); }

        public VictoryMode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static VictoryMode of(PvPConfig config) {
            return switch (config.victoryMode()) {
                case "RACE" -> RACE;
                case "COMBINED" -> COMBINED;
                case null, default -> KILLS;
            };
        }
    }

    public static int scoreOf(int kills, int deaths, int race, VictoryMode mode, boolean subtractDeaths) {
        return (int) Math.clamp(baseScore(kills, race, mode) - (subtractDeaths ? deaths : 0),
            Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    private static double baseScore(double kills, int race, VictoryMode mode) {
        return switch (mode) {
            case KILLS -> kills;
            case RACE -> race;
            case COMBINED -> kills + race;
        };
    }

    public static double totalScore(Pontuacao score, PvPConfig config) {
        if (score == null) return 0;
        return Math.clamp(baseScore(score.kills() + score.creatureAdjustment(), score.racePoints(), VictoryMode.of(config))
            + score.bonusPoints() - (config.subtractDeaths() ? score.deaths() : 0),
            config.allowNegativeScore() ? Integer.MIN_VALUE : 0, Integer.MAX_VALUE);
    }

    public static void awardBonus(Pontuacao score, PvPConfig config, String description, double points) {
        double before = totalScore(score, config);
        score.bonusPoints(Math.min(Integer.MAX_VALUE, score.bonusPoints() + points));
        score.record(description, totalScore(score, config) - before);
    }

    public static String formatScore(double score) {
        if (score == 0) return "0";
        // Ignore round-off at hundredth boundaries without showing a score the player has yet to earn.
        double magnitude = Math.abs(score);
        var shown = java.math.BigDecimal.valueOf(magnitude + scoreTolerance(magnitude))
            .setScale(2, java.math.RoundingMode.DOWN).stripTrailingZeros();
        String sign = score < 0 ? "-" : "";
        return sign + (shown.signum() == 0 ? "<0,01" : shown.toPlainString().replace('.', ','));
    }

    private static double scoreTolerance(double score) {
        return 4 * Math.ulp(score);
    }

    private static boolean reachesScore(double score, double goal) {
        return score >= goal || goal - score <= scoreTolerance(goal);
    }

    public static List<ScoreEntry> getStandings(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull PvPConfig config) {
        List<ScoreEntry> list = new ArrayList<>();
        ArenaRace raceState = ArenaRace.get(store);
        var competitors = Competitor.list(store);
        if (MatchTeams.enabled(config)) {
            var teams = MatchTeams.get(store);
            for (var team : teams.standings(store, config, competitors)) {
                list.add(new ScoreEntry(team.name(), 0, 0, 0, team.score(), -1, CombatEffects.of(null, config), team.number()));
            }
        }
        int teamRows = list.size();
        for (var competitor : competitors) {
            var data = competitor.score(store, config, false);
            int kills = data != null ? data.kills() : 0;
            int deaths = data != null ? data.deaths() : 0;
            int race = data != null ? data.racePoints() : 0;
            int team = MatchTeams.enabled(config) ? MatchTeams.get(store).team(competitor.id()) : 0;
            String name = team == 0 ? competitor.name() : "[" + team + "] " + competitor.name();
            list.add(new ScoreEntry(name, kills, deaths, race, totalScore(data, config),
                competitor.present() ? raceState.distanceSquared(competitor.ref(), store) : -1, CombatEffects.of(data, config), 0));
        }
        list.subList(teamRows, list.size()).sort(Comparator.comparingDouble(ScoreEntry::score).reversed()
            .thenComparing(Comparator.comparingInt(ScoreEntry::kills).reversed())
            .thenComparing(ScoreEntry::username));
        return list;
    }

    private static List<ScoreEntry> competition(PvPConfig config, List<ScoreEntry> standings) {
        if (!MatchTeams.enabled(config)) return standings;
        return standings.stream().filter(entry -> entry.teamNumber() != 0).toList();
    }

    public static void startGame(@Nonnull World world, @Nonnull Store<EntityStore> store) {
        startGame(world, store, null);
    }

    public static void startAfterReset(World world, Store<EntityStore> store, Vector3dc spawn) {
        startGame(world, store, spawn);
    }

    private static void startGame(World world, Store<EntityStore> store, Vector3dc resetSpawn) {
        PvPConfig config = getConfig(store);
        if (config == null || config.iniciado() || IslandSpawns.isStarting(world)) return;

        if (IslandTerrainReset.isRunning(world)) {
            world.sendMessage(L10n.message("pvp.match.resetRunning"));
            return;
        }
        if (IslandTerrainReset.needsReset(world)) {
            world.sendMessage(L10n.message("pvp.match.resetInterrupted"));
            return;
        }
        if (resetSpawn == null && ArenaRace.enabled(config)) {
            try {
                ArenaCatalog.includeSavedChunks(world);
            } catch (IOException failure) {
                PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                    .log("Falha ao indexar as arenas salvas no mundo %s", world.getName());
                world.sendMessage(L10n.message("pvp.match.arenaReadFailed"));
                return;
            }
        }
        if (VictoryMode.of(config) == VictoryMode.RACE
            && (!ArenaRace.enabled(config) || (resetSpawn == null
                && store.getResource(PvPArenaPlugin.instance.arenaCatalogType).locations().isEmpty()))) {
            world.sendMessage(L10n.message("pvp.match.arenaRequired"));
            return;
        }
        IslandSpawns.distribute(world, store, resetSpawn, () -> beginGame(world, store, config));
    }

    private static void beginGame(World world, Store<EntityStore> store, PvPConfig config) {
        ArenaRace.get(store).reset();
        config.matchId(UUID.randomUUID());
        MatchHistory.get(store).clear();
        config.iniciado(true);
        MatchBots.get(store).begin(store, config.matchId());
        MatchTeams.get(store).begin(store, config);
        VOTES.remove(world.getWorldConfig().getUuid());

        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> r = playerRef.getReference();
            if (r == null || !r.isValid() || r.getStore() != store) continue;
            store.ensureAndGetComponent(r, Pontuacao.getComponentType()).reset(config.matchId());
            InventoryComponent.getCombined(store, r, InventoryComponent.EVERYTHING).clear();
            InventoryComponent.getCombined(store, r, InventoryComponent.Tool.getComponentType(),
                InventoryComponent.RuneBag.getComponentType(), InventoryComponent.AbilitySlots.getComponentType()).clear();
            IslandSpawns.giveStartingItems(store, r);
            Player.setGameMode(r, GameMode.Adventure, store);
            applyEffects(r, store, config);
        }

        Hud.refresh(world);
        Universe.get().sendMessage(L10n.message("pvp.match.started"));
    }

    public static void endGame(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull String triggerLabel) {
        PvPConfig config = getConfig(store);
        if (config == null || !config.iniciado()) return;

        config.iniciado(false);
        ArenaRace.get(store).reset();
        VOTES.remove(world.getWorldConfig().getUuid());

        List<ScoreEntry> standings = getStandings(world, store, config);
        var sides = competition(config, standings);
        ScoreEntry leader = sides.isEmpty() ? null : sides.getFirst();
        double second = sides.size() >= 2 ? sides.get(1).score() : 0;
        boolean tie = leader == null || leader.score() <= second;
        MatchBots.get(store).stop(store);

        for (PlayerRef viewer : Universe.get().getPlayers()) {
            String result = tie ? L10n.text(viewer, "pvp.match.draw")
                : L10n.text(viewer, "pvp.match.winner", leader.displayName(viewer));
            viewer.sendMessage(Message.raw(L10n.text(viewer, "pvp.match.ended", L10n.text(viewer, triggerLabel), result)));
        }

        for (PlayerRef playerRef : world.getPlayerRefs()) {
            if (playerRef == null) continue;
            Ref<EntityStore> r = playerRef.getReference();
            if (r == null || !r.isValid() || r.getStore() != store) continue;
            applyEffects(r, store, config);
            Player.setGameMode(r, GameMode.Creative, store);
            Player player = store.getComponent(r, Player.getComponentType());
            if (player != null) {
                player.getPageManager().openCustomPage(r, store, new EndGamePage(playerRef,
                    tie ? L10n.text(playerRef, "pvp.match.draw")
                        : L10n.text(playerRef, "pvp.match.winnerScore", leader.displayName(playerRef), formatScore(leader.score())),
                    L10n.text(playerRef, triggerLabel), standings));
            }
        }
        Hud.refresh(world);
    }

    public static void checkScoreWin(@Nonnull World world, @Nonnull Store<EntityStore> store) {
        PvPConfig config = getConfig(store);
        if (config == null || !config.iniciado()) return;

        List<ScoreEntry> standings = getStandings(world, store, config);
        var sides = competition(config, standings);
        if (sides.isEmpty()) return;
        var leader = sides.getFirst();
        double second = sides.size() >= 2 ? sides.get(1).score() : 0;
        if (reachesScore(leader.score(), config.victoryScore()) && reachesScore(leader.score(), second + WIN_ADVANTAGE)) {
            endGame(world, store, "pvp.match.endByScore");
        }
    }

    public static void castVote(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull UUID voterUuid) {
        PvPConfig config = getConfig(store);
        if (config == null || !config.iniciado()) return;

        // Remove votos de jogadores que já saíram do mundo
        Set<UUID> connected = new java.util.HashSet<>();
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            if (playerRef != null) connected.add(playerRef.getUuid());
        }
        Set<UUID> votes = VOTES.computeIfAbsent(world.getWorldConfig().getUuid(), ignored -> ConcurrentHashMap.newKeySet());
        votes.removeIf(uuid -> !connected.contains(uuid));

        String voterName = voterUuid.toString();
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            if (playerRef != null && playerRef.getUuid().equals(voterUuid)) {
                voterName = playerRef.getUsername();
                break;
            }
        }

        if (!votes.add(voterUuid)) {
            votes.remove(voterUuid);
            Universe.get().sendMessage(L10n.message("pvp.match.voteRemoved").param("player", voterName));
            return;
        }

        Universe.get().sendMessage(L10n.message("pvp.match.voteAdded").param("player", voterName));

        int total = connected.size();
        int yes = 0;
        for (UUID uuid : votes) {
            if (connected.contains(uuid)) yes++;
        }
        if (total > 0 && yes * 2 > total) {
            endGame(world, store, "pvp.match.endByVote");
        }
    }

    public static int currentVoteYes(@Nonnull World world) {
        Set<UUID> connected = new java.util.HashSet<>();
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            if (playerRef != null) connected.add(playerRef.getUuid());
        }
        int yes = 0;
        for (UUID uuid : VOTES.getOrDefault(world.getWorldConfig().getUuid(), Set.of())) {
            if (connected.contains(uuid)) yes++;
        }
        return yes;
    }

    public static void clearVoteFor(@Nonnull UUID playerUuid) {
        VOTES.values().forEach(votes -> votes.remove(playerUuid));
    }

}
