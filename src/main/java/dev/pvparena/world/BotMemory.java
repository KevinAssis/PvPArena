package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Personal observations, retained across lives only for the current match. */
final class BotMemory {
    enum Kind { CACHE, WEAPON, WOOD, ORE, DANGER, EMPTY }

    record Spot(Kind kind, Vector3dc point, int block, double until) {}
    private record Visit(Vector3dc point, double until, int failures) {
        boolean reached() { return failures == 0; }
    }
    private final List<Visit> visits = new ArrayList<>();
    private final List<Spot> spots = new ArrayList<>();
    private final List<Arena> benches = new ArrayList<>();
    double scanAt;
    boolean lookout;
    double workshopAt;

    void remember(Kind kind, Vector3dc point, int block, double now) {
        double radius = kind == Kind.DANGER || kind == Kind.EMPTY ? 4 : 0.9;
        spots.removeIf(s -> now >= s.until || (s.kind == kind && s.point.distanceSquared(point) < radius * radius));
        int limit = switch (kind) {
            case DANGER, EMPTY -> 6;
            case ORE -> 32;
            case WEAPON -> 4;
            default -> 12;
        };
        // A large vein must not evict observations of all the other metals.
        int sameOre = 0;
        int count = 0;
        for (int i = spots.size() - 1; i >= 0; i--) {
            var old = spots.get(i);
            if (old.kind != kind) continue;
            if (kind == Kind.ORE && old.block == block && ++sameOre >= 6) spots.remove(i);
            else if (++count >= limit) spots.remove(i);
        }
        double ttl = switch (kind) {
            case DANGER -> 16;
            case EMPTY -> 10;
            case WEAPON -> 12;
            case CACHE -> 70;
            case WOOD -> 100;
            case ORE -> 600;
        };
        spots.add(new Spot(kind, new Vector3d(point), block, now + ttl));
    }

    void forget(Predicate<Spot> stale) {
        spots.removeIf(stale);
    }

    double risk(Vector3dc point, double now) {
        double cost = 0;
        for (var s : spots) {
            if (s.until <= now || (s.kind != Kind.DANGER && s.kind != Kind.EMPTY)) continue;
            double radius = s.kind == Kind.DANGER ? 12 : 7;
            cost = Math.max(cost, (radius - point.distance(s.point)) * Math.min(1, (s.until - now) / 6));
        }
        return cost;
    }

    // A corridor directly above another one is a separate search area.
    private static boolean nearby(Vector3dc a, Vector3dc b, double radius) {
        return Math.abs(a.y() - b.y()) < 2 && a.distanceSquared(b) < radius * radius;
    }

    void survey(Vector3dc point, double now, boolean reached) {
        // Keep a short history of failed approaches after they become eligible again.
        visits.removeIf(v -> v.reached() ? v.until <= now
            : v.until + 300 <= now || (reached && nearby(v.point, point, 2.25)));
        // Refresh the original position. Moving it a step at a time would erase the start of a corridor.
        Vector3dc anchor = new Vector3d(point);
        int failures = reached ? 0 : 1;
        for (int i = visits.size() - 1; i >= 0; i--) {
            var previous = visits.get(i);
            if (previous.reached() == reached && nearby(previous.point, point, 3)) {
                if (!reached) {
                    if (now < previous.until) return;
                    failures = Math.min(4, previous.failures + 1);
                }
                anchor = visits.remove(i).point;
                break;
            }
        }
        if (visits.size() >= 96) visits.removeFirst();
        visits.add(new Visit(anchor, now + (reached ? 360 : 35 * (1 << (failures - 1))), failures));
    }

    boolean explored(Vector3dc point, double now) {
        for (var v : visits) {
            if (v.reached() && v.until > now && nearby(point, v.point, 5)) return true;
        }
        return false;
    }

    boolean blocked(Vector3dc point, double now) {
        for (var v : visits) {
            if (!v.reached() && v.until > now && nearby(point, v.point, 4)) return true;
        }
        return false;
    }

    // A previously seen vein can still be useful after changing tools or recipes.
    Spot vein(Vector3dc from, double now, Predicate<Spot> eligible) {
        return vein(from, now, 3, eligible);
    }

    Spot nearbyVein(Vector3dc from, double now, Predicate<Spot> eligible) {
        return vein(from, now, 0, spot -> Math.abs(from.y() - spot.point.y()) <= 2
            && from.distanceSquared(spot.point) <= 18 * 18 && eligible.test(spot));
    }

    Spot vein(Vector3dc from, double now, double minimumDistance, Predicate<Spot> eligible) {
        Spot best = null;
        double distance = 110 * 110;
        for (var spot : spots) {
            if (spot.kind != Kind.ORE || spot.until <= now) continue;
            double d = from.distanceSquared(spot.point);
            if (d < minimumDistance * minimumDistance || d >= distance || blocked(spot.point, now) || risk(spot.point, now) > 3) continue;
            if (eligible.test(spot)) {
                distance = d;
                best = spot;
            }
        }
        return best;
    }

    Spot supplies(Vector3dc from, double now, Predicate<Spot> eligible) {
        Spot best = null;
        double score = 44;
        for (var spot : spots) {
            if (spot.until <= now || spot.kind == Kind.DANGER || spot.kind == Kind.EMPTY) continue;
            double distance = from.distance(spot.point);
            double cost = distance + risk(spot.point, now) * 2 - (spot.kind == Kind.WEAPON ? 5 : 0);
            if (distance <= 42 && cost < score && eligible.test(spot)) {
                best = spot;
                score = cost;
            }
        }
        return best;
    }

    boolean knowsBench(Arena bench) {
        return benches.contains(bench);
    }

    void rememberBench(Arena bench) {
        benches.remove(bench);
        if (benches.size() >= 16) benches.removeFirst();
        benches.add(bench);
    }

    List<Arena> workshops(Vector3dc from, List<Arena> local) {
        var result = new ArrayList<>(local);
        for (var site : benches) {
            if (from.distanceSquared(site.x(), site.y(), site.z()) <= 72 * 72 && !result.contains(site)) result.add(site);
        }
        result.sort(Comparator.comparingDouble(b -> from.distanceSquared(b.x(), b.y(), b.z())));
        return result;
    }
}
