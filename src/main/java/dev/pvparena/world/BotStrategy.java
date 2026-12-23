package dev.pvparena.world;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.state.Competitor;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.MatchTeams;

/** Shared public standings and a per-decision budget for leaving the objective. */
final class BotStrategy {
    private BotStrategy() {}

    record Standing(double score, double needed) {
        static final Standing UNKNOWN = new Standing(0, Double.POSITIVE_INFINITY);
        boolean winsWith(double points) { return points > 0 && points + 1e-9 >= needed; }
    }

    static final class Board {
        private final Map<UUID, Standing> standings = new HashMap<>();
        private double refreshAt;
        private UUID match;

        Standing get(UUID id) { return standings.getOrDefault(id, Standing.UNKNOWN); }

        void refresh(Store<EntityStore> store, PvPConfig config, double now) {
            if (now < refreshAt && config.matchId().equals(match)) return;
            match = config.matchId();
            refreshAt = now + .75;
            standings.clear();
            var competitors = Competitor.list(store);
            if (MatchTeams.enabled(config)) {
                var teams = MatchTeams.get(store);
                var sorted = teams.standings(store, config, competitors);
                var sides = new HashMap<Integer, Standing>();
                for (var team : sorted) {
                    int other = team == sorted.getFirst() ? 1 : 0;
                    double rival = other < sorted.size() ? sorted.get(other).score() : 0;
                    int divisor = config.extras().teamMean() ? team.members() : 1;
                    sides.put(team.number(), standing(team.score(), rival, config.victoryScore(), divisor));
                }
                for (var c : competitors) standings.put(c.id(), sides.get(teams.team(c.id())));
            } else {
                var totals = new HashMap<UUID, Double>();
                for (var c : competitors) totals.put(c.id(), GameManager.totalScore(c.score(store, config, false), config));
                var leaders = totals.values().stream().sorted(Comparator.reverseOrder()).limit(2).toList();
                totals.forEach((id, total) -> {
                    int other = total.equals(leaders.getFirst()) ? 1 : 0;
                    double rival = other < leaders.size() ? leaders.get(other) : 0;
                    standings.put(id, standing(total, rival, config.victoryScore(), 1));
                });
            }
        }
    }

    static Standing standing(double score, double rival, int goal, int divisor) {
        return new Standing(score, (Math.max(goal, rival + GameManager.WIN_ADVANTAGE) - score) * divisor);
    }

    record Plan(double priority, boolean stayOnCourse, boolean hold, double spareSeconds) {
        static final Plan FREE = new Plan(.2, false, false, Double.POSITIVE_INFINITY);

        boolean allowsEscort(String policy) {
            return stayOnCourse && "BEST".equals(policy) && spareSeconds > 4;
        }

        boolean allowsInterception(boolean allyCarrying) {
            return allyCarrying && spareSeconds >= 2;
        }

        boolean allowsRearm(boolean seekingArtifact, boolean decisive) {
            if (spareSeconds <= 12) return false;
            if (hold || !stayOnCourse) return true;
            return seekingArtifact && !decisive && spareSeconds > 16;
        }
    }

    static Plan plan(ArenaRace arena, UUID id, Vector3dc position, Vector3dc goal, PvPConfig config, Standing standing) {
        if (goal == null || arena.secondsRemaining() <= 0) return Plan.FREE;
        var kind = arena.kind();
        boolean race = kind == ArenaRace.Kind.RACE;
        double prize = race ? Math.max(config.raceFirst(), Math.max(config.raceSecond(), config.raceThird()))
            : config.extras().objectivePoints();
        if (race && GameManager.VictoryMode.of(config) == GameManager.VictoryMode.KILLS) prize = 0;
        if (prize <= 0 && !(race && (config.raceFrontEffect() || config.raceBackEffect()))) return Plan.FREE;
        boolean pickup = arena.seekingArtifact(id);
        double distance = position.distance(goal) + (pickup ? goal.distance(arena.center()) : 0);
        double speed = 3 * (1 + config.extras().botSpeedPercent() / 100.);
        double slack = arena.secondsRemaining() - distance / speed - Math.abs(position.y() - goal.y()) * .35;
        return objective(kind, slack, prize, standing.winsWith(prize), !pickup, position.distance(goal),
            arena.activeArena().radius());
    }

    static Plan objective(ArenaRace.Kind kind, double slack, double prize, boolean decisive, boolean carrying,
                          double distance, double radius) {
        // Races reward relative proximity even if reaching the center is impossible.
        if (kind != ArenaRace.Kind.RACE && slack < -5 && distance > radius) return Plan.FREE;
        double value = Math.min(1.2, prize * .2) + (decisive ? .8 : 0);
        // Hold and relay reward early arrival. A landing on the arena island should not
        // start a mining expedition just because the crystal saved plenty of time.
        boolean approaching = distance <= Math.max(64, radius + 3);
        return switch (kind) {
            case RACE -> {
                boolean rush = slack <= (decisive ? 14 : 8);
                yield new Plan(rush ? 3.1 : .4 + value + Math.max(0, 1 - slack / 40), rush, false, slack);
            }
            case RELAY -> {
                boolean rush = carrying || approaching || slack < 10 || decisive;
                yield new Plan(rush ? 3.2 : 1.5 + value, rush, false, slack);
            }
            case HOLD -> new Plan(1.6 + value, slack <= 8 || approaching || decisive, true, slack);
        };
    }

    // The route is only considered if the walking plan has already ruled out the objective.
    static Plan crystalObjective(ArenaRace.Kind kind, double remaining, double speed, double approach,
                                 int waitSeconds, double onward) {
        if (kind == ArenaRace.Kind.RACE || speed <= 0) return Plan.FREE;
        double atStation = remaining - approach / speed;
        double spare = atStation - waitSeconds - onward / speed;
        if (atStation <= IslandTransit.RACE_LOCK_SECONDS || spare < 2) return Plan.FREE;
        return new Plan(3.2, true, kind == ArenaRace.Kind.HOLD, spare);
    }

    static Vector3d guardPost(Vector3dc center, double radius, int slot, int members) {
        var post = new Vector3d(center);
        if (slot == 0 || members < 2) return post;
        double angle = 2 * Math.PI * (slot - 1) / (members - 1);
        return post.add(.55 * radius * Math.cos(angle), 0, .55 * radius * Math.sin(angle));
    }

    static Vector3d escortPost(Vector3dc carrier, Vector3dc center) {
        var direction = new Vector3d(center).sub(carrier);
        direction.y = 0;
        if (direction.lengthSquared() < 4) return null;
        direction.normalize();
        return new Vector3d(carrier).add(direction.x - 2 * direction.z, 0, direction.z + 2 * direction.x);
    }

    static double supportValue(boolean carrier, boolean attacked, double health, double distance, boolean continuing) {
        if (!attacked && !carrier) return 0;
        return (attacked ? 40 : 0) + (carrier ? 20 : 0) + 12 * (1 - health)
            - distance + (continuing ? 3 : 0);
    }

    static double huntValue(double creaturePoints, double hp, double contract, int remaining, boolean decisive) {
        double reward = creaturePoints + contract / Math.max(1, remaining);
        return .35 + Math.min(3, 3 * reward / (1 + Math.max(0, hp) / 45))
            + (remaining == 1 && contract > 0 ? .9 : 0) + (decisive ? 4 : 0);
    }

    static double focusBonus(double health, double distance, boolean carrier) {
        double vulnerable = Math.clamp((.7 - health) / .5, 0, 1);
        return (vulnerable * 2.5 + (carrier ? 2 : 0)) * Math.clamp((18 - distance) / 8, 0, 1);
    }

    /** Approach from the open side only while both attackers are on the same side. */
    static Vector3d flank(Vector3dc from, Vector3dc ally, Vector3dc enemy, int side) {
        var axis = new Vector3d(ally).sub(enemy);
        var approach = new Vector3d(from).sub(enemy);
        axis.y = approach.y = 0;
        if (axis.lengthSquared() < .25 || approach.lengthSquared() < 3 * 3
            || approach.lengthSquared() > 11 * 11 || Math.abs(from.y() - enemy.y()) > 1) return null;
        axis.normalize();
        if (axis.dot(approach.normalize()) < .45) return null;
        return new Vector3d(enemy).add(-axis.z * side * 2.1, 0, axis.x * side * 2.1);
    }

    static double duelValue(double aggression, boolean scores, double advantage, double distance,
                            boolean penalizeDeath, boolean leader, boolean decisive, boolean supported) {
        double risk = Math.clamp(advantage, .35, 2);
        if (penalizeDeath && risk < 1) risk *= risk;
        double gain = (scores ? 2.3 : .6) + (leader ? 1 : 0) + (supported ? .8 : 0);
        return aggression * gain * risk + (distance <= 4.5 ? 3 : 0) + (decisive ? 4 : 0);
    }
}
