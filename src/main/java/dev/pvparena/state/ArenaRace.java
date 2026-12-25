package dev.pvparena.state;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.ui.Hud;
import dev.pvparena.world.Arena;
import dev.pvparena.world.IslandSpawns;

public final class ArenaRace implements Resource<EntityStore> {
    private static final float GUIDE_INTERVAL = 0.15f;

    public static final BuilderCodec<ArenaRace> CODEC = BuilderCodec.builder(ArenaRace.class, ArenaRace::new)
        .append(new KeyedCodec<>("Current", Arena.CODEC), (r, v) -> r.current = v, r -> r.current).add()
        .append(new KeyedCodec<>("Previous", Arena.CODEC), (r, v) -> r.previous = v, r -> r.previous).add()
        .append(new KeyedCodec<>("Remaining", Codec.DOUBLE), (r, v) -> r.remaining = v, r -> r.remaining).add()
        .append(new KeyedCodec<>("RoundKind", Codec.STRING), (r, v) -> r.kind = Kind.parse(v), r -> r.kind.name()).add()
        .append(new KeyedCodec<>("ObjectiveProgress", ArrayCodec.ofBuilderCodec(Progress.CODEC, Progress[]::new)),
            (r, values) -> { for (var value : values) if (value.player != null) r.progress.put(value.player, value); },
            r -> r.progress.values().toArray(Progress[]::new)).add()
        .build();

    public enum Kind {
        RACE("pvp.arena.race"), HOLD("pvp.arena.hold"), RELAY("pvp.arena.artifact");
        final String titleKey;
        Kind(String titleKey) { this.titleKey = titleKey; }
        String title(PlayerRef player) { return L10n.text(player, titleKey); }
        private String legacyTitle() {
            return switch (this) {
                case RACE -> "Corrida";
                case HOLD -> "Domínio";
                case RELAY -> "Artefato";
            };
        }
        static Kind parse(String value) {
            return switch (value) {
                case "HOLD" -> HOLD;
                case "RELAY" -> RELAY;
                case null, default -> RACE;
            };
        }
    }

    private static final class Progress {
        static final BuilderCodec<Progress> CODEC = BuilderCodec.builder(Progress.class, Progress::new)
            .append(new KeyedCodec<>("Player", Codec.UUID_STRING), (p, v) -> p.player = v, p -> p.player).add()
            .append(new KeyedCodec<>("Seconds", Codec.DOUBLE), (p, v) -> p.seconds = v, p -> p.seconds).add()
            .append(new KeyedCodec<>("Deliveries", Codec.INTEGER), (p, v) -> p.deliveries = v, p -> p.deliveries).add()
            .append(new KeyedCodec<>("Carrying", Codec.BOOLEAN), (p, v) -> p.carrying = v, p -> p.carrying).add()
            .build();
        UUID player;
        double seconds;
        int deliveries;
        boolean carrying;
        Progress() {}
        Progress(UUID player) { this.player = player; }
        Progress copy() {
            var copy = new Progress(player);
            copy.seconds = seconds;
            copy.deliveries = deliveries;
            copy.carrying = carrying;
            return copy;
        }
    }

    private Arena current;
    private Arena previous;
    private double remaining;
    private float refreshIn;
    private float guideIn;
    private boolean awarding;
    private int waitingWithin;
    private Kind kind = Kind.RACE;
    private Kind lastKind;
    private final Map<UUID, Progress> progress = new HashMap<>();

    public static ArenaRace get(Store<EntityStore> store) {
        return store.getResource(PvPArenaPlugin.instance.arenaRaceType);
    }

    public void reset() {
        current = null;
        previous = null;
        remaining = 0;
        refreshIn = 0;
        guideIn = 0;
        awarding = false;
        waitingWithin = 0;
        kind = Kind.RACE;
        lastKind = null;
        progress.clear();
    }

    public Vector3d center() {
        return current == null ? null : new Vector3d(current.x() + 0.5, current.y() + 1.0, current.z() + 0.5);
    }

    public Kind kind() { return kind; }

    public Arena activeArena() { return current; }

    public double secondsRemaining() { return current == null || awarding ? 0 : remaining; }

    public static boolean enabled(PvPConfig config) {
        return config.raceEnabled() || config.extras().holdArena() || config.extras().arenaRelay();
    }

    public boolean seekingArtifact(UUID player) {
        var state = progress.get(player);
        return current != null && kind == Kind.RELAY && (state == null || !state.carrying);
    }

    public boolean carryingArtifact(UUID player) {
        var state = progress.get(player);
        return kind == Kind.RELAY && secondsRemaining() > 0 && state != null && state.carrying;
    }

    public Vector3d guideTarget(UUID player) {
        return seekingArtifact(player) ? relayPickup() : center();
    }

    public String guideLabel(PlayerRef player) {
        var state = progress.get(player.getUuid());
        return switch (kind) {
            case RACE -> "";
            case HOLD -> L10n.text(player, "pvp.arena.controlTime", state == null ? 0 : (int) state.seconds) + " · ";
            case RELAY -> L10n.text(player, state != null && state.carrying ? "pvp.arena.deliver" : "pvp.arena.collect", state == null ? 0 : state.deliveries) + " · ";
        };
    }

    public boolean travelLocked(int seconds) { return current != null && (awarding || remaining <= seconds); }

    public double distanceSquared(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (current == null) return -1;
        if (ref == null || !ref.isValid()) return -1;
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return -1;
        return distanceSquared(current, transform.getPosition());
    }

    public boolean hasHudStatus() {
        return current != null || waitingWithin > 0;
    }

    private String label(PlayerRef player) {
        if (current == null) {
            return waitingWithin == 0 ? "" : L10n.text(player, "pvp.arena.waiting", waitingWithin);
        }
        return timedLabel(kind.title(player), current.x(), current.y(), current.z());
    }

    public String hudLabel(PlayerRef player, Vector3dc target) {
        if (current == null || kind != Kind.RELAY) return label(player);
        return timedLabel(L10n.text(player, seekingArtifact(player.getUuid()) ? "pvp.arena.artifact" : "pvp.arena.arena"), target);
    }

    private String timedLabel(String name, Vector3dc target) {
        return timedLabel(name, (int) Math.floor(target.x()), (int) Math.floor(target.y()), (int) Math.floor(target.z()));
    }

    private String timedLabel(String name, int x, int y, int z) {
        int seconds = (int) Math.ceil(remaining);
        return name + "  " + x + " / " + y + " / " + z
            + "    |    " + seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    @Override
    public ArenaRace clone() {
        ArenaRace clone = new ArenaRace();
        clone.current = current;
        clone.previous = previous;
        clone.remaining = remaining;
        clone.kind = kind;
        clone.lastKind = lastKind;
        progress.forEach((player, value) -> clone.progress.put(player, value.copy()));
        return clone;
    }

    private boolean choose(World world, Store<EntityStore> store, PvPConfig config) {
        int maxDistance = config.raceArenaMaxDistance();
        Vector3dc center = maxDistance > 0 ? IslandSpawns.playerCenter(world, store, null) : null;
        var catalog = store.getResource(PvPArenaPlugin.instance.arenaCatalogType);
        var candidates = eligibleArenas(catalog.locations(), previous, center, maxDistance);
        if (candidates.isEmpty() && enabled(config) && (config.extras().holdArena() || config.extras().arenaRelay())) {
            candidates = eligibleArenas(catalog.locations(), null, center, maxDistance);
        }
        if (candidates.isEmpty()) {
            if (waitingWithin != maxDistance) {
                waitingWithin = maxDistance;
                Hud.refresh(world);
            }
            return false;
        }

        waitingWithin = 0;
        current = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        var kinds = new ArrayList<Kind>();
        if (config.raceEnabled()) kinds.add(Kind.RACE);
        if (config.extras().holdArena()) kinds.add(Kind.HOLD);
        if (config.extras().arenaRelay()) kinds.add(Kind.RELAY);
        if (kinds.size() > 1) kinds.remove(lastKind);
        kind = kinds.get(ThreadLocalRandom.current().nextInt(kinds.size()));
        lastKind = kind;
        progress.clear();
        remaining = Math.max(1, config.raceSeconds());
        refreshIn = 1;
        guideIn = GUIDE_INTERVAL;
        for (PlayerRef viewer : world.getPlayerRefs()) {
            String instruction = switch (kind) {
                case RACE -> L10n.text(viewer, "pvp.arena.raceInstruction");
                case HOLD -> L10n.text(viewer, "pvp.arena.holdInstruction");
                case RELAY -> L10n.text(viewer, "pvp.arena.relayInstruction", config.extras().relayStages());
            };
            String announcement = kind == Kind.RELAY ? timedLabel(kind.title(viewer), relayPickup()) : label(viewer);
            viewer.sendMessage(Message.raw(announcement + " · " + instruction));
        }
        Hud.refresh(world);
        return true;
    }

    static List<Arena> eligibleArenas(List<Arena> arenas, Arena previous, Vector3dc center, int maxDistance) {
        if (maxDistance > 0 && center == null) return List.of();
        double limitSquared = (double) maxDistance * maxDistance;
        return arenas.stream()
            .filter(arena -> !arena.equals(previous))
            .filter(arena -> maxDistance == 0 || distanceSquared(arena, center) <= limitSquared)
            .toList();
    }

    private static double distanceSquared(Arena arena, Vector3dc position) {
        return position.distanceSquared(arena.x() + 0.5, arena.y() + 1.0, arena.z() + 0.5);
    }

    private record Runner(Competitor competitor, double distanceSquared) {}

    private record ArenaSide(Competitor representative, int team, double value) {}

    private List<Competitor> runners(Store<EntityStore> store) {
        return Competitor.list(store).stream().filter(Competitor::present).toList();
    }

    private void award(World world, Store<EntityStore> store, PvPConfig config) {
        if (kind != Kind.RACE) {
            awardObjective(world, store, config);
            nextRound(world, store, config);
            return;
        }
        var runners = new ArrayList<Runner>();
        for (var competitor : runners(store)) {
            double distance = distanceSquared(competitor.ref(), store);
            if (distance >= 0 && Double.isFinite(distance)) runners.add(new Runner(competitor, distance));
        }
        runners.sort(Comparator.comparingDouble(Runner::distanceSquared).thenComparing(r -> r.competitor().name()));
        var policy = MatchTeams.arenaPolicy(config);
        var teams = MatchTeams.get(store);
        List<ArenaSide> sides;
        if (policy == MatchTeams.ArenaPolicy.INDIVIDUAL) {
            sides = runners.stream().map(r -> new ArenaSide(r.competitor(), 0, r.distanceSquared())).toList();
        } else {
            Map<Integer, List<Runner>> grouped = new HashMap<>();
            for (var runner : runners) {
                grouped.computeIfAbsent(teams.team(runner.competitor().id()), ignored -> new ArrayList<>()).add(runner);
            }
            sides = new ArrayList<>();
            for (var group : grouped.entrySet()) {
                var representative = group.getValue().getFirst();
                double distance = representative.distanceSquared();
                if (policy == MatchTeams.ArenaPolicy.SUM) {
                    double closeness = group.getValue().stream().mapToDouble(r -> 1 / (1 + Math.sqrt(r.distanceSquared()))).sum();
                    double effective = 1 / closeness;
                    distance = effective * effective;
                }
                sides.add(new ArenaSide(representative.competitor(), group.getKey(), distance));
            }
            sides.sort(Comparator.comparingDouble(ArenaSide::value).thenComparingInt(ArenaSide::team));
        }
        double[] distances = sides.stream().mapToDouble(ArenaSide::value).toArray();
        for (Placement placement : classify(distances, config)) {
            for (int i = placement.rank(); i < placement.end(); i++) {
                var side = sides.get(i);
                var competitor = side.representative();
                Pontuacao score = competitor.score(store, config, true);
                double before = GameManager.totalScore(score, config);
                score.racePoints((int) Math.min(Integer.MAX_VALUE, (long) score.racePoints() + placement.points()));
                score.record("Corrida · posição " + (placement.rank() + 1) + teamLabel(side.team()),
                    GameManager.totalScore(score, config) - before);
                for (var runner : runners) {
                    var participant = runner.competitor();
                    if (side.team() == 0 ? !participant.id().equals(competitor.id()) : teams.team(participant.id()) != side.team()) continue;
                    var effectsScore = participant.score(store, config, true);
                    if (placement.front()) effectsScore.effectKills(effectsScore.effectKills() + 1);
                    if (placement.back()) effectsScore.effectDeaths(effectsScore.effectDeaths() + 1);
                    GameManager.applyEffects(participant.ref(), store, config);
                    participant.tell(L10n.message("pvp.arena.raceResult").param("place", placement.rank() + 1).param("points", placement.points()));
                }
            }
        }
        nextRound(world, store, config);
    }

    private static String teamLabel(int team) {
        return team == 0 ? "" : " · " + MatchTeams.nameOf(team);
    }

    private void nextRound(World world, Store<EntityStore> store, PvPConfig config) {
        previous = current;
        current = null;
        GameManager.checkScoreWin(world, store);
        if (config.iniciado() && !choose(world, store, config)) Hud.refresh(world);
    }

    private Vector3d relayPickup() {
        double offset = Math.max(2, current.radius() * .70);
        return center().add(offset, 0, 0);
    }

    private boolean objectiveTick(double seconds, Store<EntityStore> store, PvPConfig config) {
        if (kind == Kind.RACE) return false;
        var inside = new ArrayList<Competitor>();
        double radius = current.radius();
        var center = center();
        var pickup = kind == Kind.RELAY ? relayPickup() : null;
        boolean delivered = false;
        var competitors = Competitor.list(store);
        for (var competitor : competitors) {
            var state = progress.get(competitor.id());
            if (!competitor.present() || store.getComponent(competitor.ref(), DeathComponent.getComponentType()) != null) {
                if (state != null) state.carrying = false;
                continue;
            }
            var transform = store.getComponent(competitor.ref(), TransformComponent.getComponentType());
            if (transform == null) continue;
            var location = transform.getPosition();
            if (location.distanceSquared(center) > radius * radius || Math.abs(location.y() - center.y()) > 2.5) {
                if (state != null) state.carrying = false;
                continue;
            }
            if (kind == Kind.HOLD) {
                inside.add(competitor);
            } else if (location.distanceSquared(pickup) <= 2.25) {
                var carries = progress.computeIfAbsent(competitor.id(), Progress::new);
                carries.carrying = true;
            } else if (state != null && state.carrying && location.distanceSquared(center) <= 2.25) {
                state.carrying = false;
                state.deliveries++;
                delivered = true;
            }
        }
        if (!inside.isEmpty()) {
            var teams = MatchTeams.get(store);
            int team = MatchTeams.enabled(config) ? teams.team(inside.getFirst().id()) : 0;
            if (inside.size() == 1 || (team != 0 && inside.stream().allMatch(c -> teams.team(c.id()) == team))) {
                for (var competitor : inside) {
                    progress.computeIfAbsent(competitor.id(), Progress::new).seconds += seconds;
                }
            }
        }
        return delivered && objectiveSides(competitors, store, config).stream()
            .anyMatch(side -> side.value() >= config.extras().relayStages());
    }

    private void awardObjective(World world, Store<EntityStore> store, PvPConfig config) {
        var competitors = Competitor.list(store);
        var sides = objectiveSides(competitors, store, config);
        double best = sides.stream().mapToDouble(ArenaSide::value).max().orElse(0);
        if (best <= 0) return;
        for (var side : sides) {
            if (side.value() < best) continue;
            var competitor = side.representative();
            var score = competitor.score(store, config, true);
            GameManager.awardBonus(score, config, "Objetivo de arena · " + kind.legacyTitle() + teamLabel(side.team()), config.extras().objectivePoints());
            if (competitor.present()) GameManager.applyEffects(competitor.ref(), store, config);
            if (side.team() == 0) {
                tellObjectiveResult(competitor, 0, config.extras().objectivePoints());
            } else {
                var teams = MatchTeams.get(store);
                for (var member : competitors) {
                    if (teams.team(member.id()) == side.team()) tellObjectiveResult(member, side.team(), config.extras().objectivePoints());
                }
            }
        }
    }

    private void tellObjectiveResult(Competitor competitor, int team, double points) {
        PlayerRef viewer = competitor.player();
        if (viewer == null) return;
        String teamName = team == 0 ? "" : " · " + L10n.text(viewer, "pvp.team.title", team);
        viewer.sendMessage(Message.raw(L10n.text(viewer, "pvp.arena.objectiveResult",
            kind.title(viewer), teamName, GameManager.formatScore(points))));
    }

    private List<ArenaSide> objectiveSides(List<Competitor> competitors, Store<EntityStore> store, PvPConfig config) {
        var policy = MatchTeams.arenaPolicy(config);
        if (policy == MatchTeams.ArenaPolicy.INDIVIDUAL) {
            return competitors.stream().map(c -> new ArenaSide(c, 0, objectiveValue(progress.get(c.id())))).toList();
        }
        var teams = MatchTeams.get(store);
        Map<Integer, List<Competitor>> grouped = new HashMap<>();
        for (var competitor : competitors) {
            grouped.computeIfAbsent(teams.team(competitor.id()), ignored -> new ArrayList<>()).add(competitor);
        }
        var result = new ArrayList<ArenaSide>();
        for (var group : grouped.entrySet()) {
            var members = group.getValue();
            members.sort(Comparator.comparingDouble((Competitor c) -> objectiveValue(progress.get(c.id()))).reversed()
                .thenComparing(Competitor::name));
            double value = policy == MatchTeams.ArenaPolicy.BEST ? objectiveValue(progress.get(members.getFirst().id()))
                : members.stream().mapToDouble(c -> objectiveValue(progress.get(c.id()))).sum();
            result.add(new ArenaSide(members.getFirst(), group.getKey(), value));
        }
        return result;
    }

    private double objectiveValue(Progress state) {
        return state == null ? 0 : kind == Kind.HOLD ? state.seconds : state.deliveries;
    }

    record Placement(int rank, int end, int points, boolean front, boolean back) {}

    static List<Placement> classify(double[] sortedDistancesSquared, PvPConfig config) {
        var placements = new ArrayList<Placement>();
        int playerCount = sortedDistancesSquared.length;
        int half = playerCount / 2;
        for (int rank = 0; rank < playerCount;) {
            int end = rank + 1;
            while (end < playerCount && Double.compare(sortedDistancesSquared[rank], sortedDistancesSquared[end]) == 0) {
                end++;
            }
            int points = switch (rank) {
                case 0 -> config.raceFirst();
                case 1 -> config.raceSecond();
                case 2 -> config.raceThird();
                default -> 0;
            };
            if (points > 0 && (end == playerCount
                || Math.sqrt(sortedDistancesSquared[end]) < Math.sqrt(sortedDistancesSquared[rank]) * config.raceMinDistanceRatio())) {
                points = 0;
            }
            boolean front = config.raceFrontEffect() && end <= half;
            boolean back = config.raceBackEffect() && rank >= playerCount - half;
            placements.add(new Placement(rank, end, Math.max(0, points), front, back));
            rank = end;
        }
        return placements;
    }

    public static final class Clock extends TickingSystem<EntityStore> {
        @Override
        public void tick(float dt, int index, Store<EntityStore> store) {
            PvPConfig config = GameManager.getConfig(store);
            if (!config.iniciado() || !enabled(config)) return;
            World world = store.getExternalData().getWorld();
            if (world.getPlayerRefs().isEmpty()) return;

            ArenaRace race = get(store);
            race.refreshIn -= dt;
            if (race.current == null) {
                if (race.refreshIn <= 0) {
                    race.refreshIn = 1;
                    race.choose(world, store, config);
                }
                return;
            }

            if (race.awarding) return;
            boolean objectiveWon = race.objectiveTick(Math.min(dt, race.remaining), store, config);
            race.remaining = Math.max(0, race.remaining - dt);
            if (objectiveWon || race.remaining <= 0) {
                Arena finished = race.current;
                race.awarding = true;
                world.execute(() -> {
                    race.awarding = false;
                    if (config.iniciado() && enabled(config) && race.current == finished) {
                        race.award(world, store, config);
                    }
                });
            } else if (race.refreshIn <= 0) {
                race.refreshIn = 1;
                race.guideIn = GUIDE_INTERVAL;
                Hud.refresh(world);
            } else {
                race.guideIn -= dt;
                if (race.guideIn <= 0) {
                    race.guideIn = GUIDE_INTERVAL;
                    Hud.refreshArenaGuide(world, store, race);
                }
            }
        }
    }
}
