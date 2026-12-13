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
    private final List<Spot> spots = new ArrayList<>();
    private final List<Arena> benches = new ArrayList<>();
    double scanAt;
    double workshopAt;

    void remember(Kind kind, Vector3dc point, int block, double now) {
        double radius = kind == Kind.DANGER || kind == Kind.EMPTY ? 4 : 0.9;
        spots.removeIf(s -> now >= s.until || (s.kind == kind && s.point.distanceSquared(point) < radius * radius));
        int limit = switch (kind) {
            case DANGER, EMPTY -> 6;
            case WEAPON -> 4;
            default -> 12;
        };
        // A large vein must not evict observations of all the other metals.
        int sameOre = 0;
        int count = 0;
        for (int i = spots.size() - 1; i >= 0; i--) {
            var old = spots.get(i);
            if (old.kind != kind) continue;
            if (kind == Kind.ORE && old.block == block && ++sameOre >= 4) spots.remove(i);
            else if (++count >= limit) spots.remove(i);
        }
        double ttl = switch (kind) {
            case DANGER -> 16;
            case EMPTY -> 10;
            case WEAPON -> 12;
            case CACHE -> 70;
            case WOOD, ORE -> 100;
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
