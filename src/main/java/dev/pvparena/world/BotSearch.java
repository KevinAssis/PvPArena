package dev.pvparena.world;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.server.core.universe.world.World;

import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;

/** Short, bounded walking detours when the native controller stops making progress. */
final class BotSearch {
    private BotSearch() {}

    record Detour(String reason, List<Vector3d> steps) {}
    private record Node(Site site, Node parent, int depth) {}

    static boolean candidateOre(int y, int feet, int below) {
        // A block in the ceiling is a legitimate target from below. From above it
        // would open a shaft into the next room. Unknown terrain can be revisited.
        return y >= feet || below != 0;
    }

    static boolean miningExit(int x, int y, int z, int feet, Predicate<Site> safe) {
        // Do not dig a second block down through the very ledge we need to climb out.
        if (y < feet - 1) return false;
        if (ledge(x, z, feet, x, z, safe)) return true;
        // The middle of a shallow vein may be one flat step away from the rim.
        // Never count the block being removed as the ledge for that second step.
        for (int i = 0; i < 4; i++) {
            int dx = x + (i == 0 ? 1 : i == 2 ? -1 : 0);
            int dz = z + (i == 1 ? 1 : i == 3 ? -1 : 0);
            if (safe.test(new Site(dx, y, dz, SiteKind.PLAIN)) && ledge(dx, dz, feet, x, z, safe)) return true;
        }
        return false;
    }

    private static boolean ledge(int x, int z, int feet, int minedX, int minedZ, Predicate<Site> safe) {
        for (int i = 0; i < 4; i++) {
            int dx = x + (i == 0 ? 1 : i == 2 ? -1 : 0);
            int dz = z + (i == 1 ? 1 : i == 3 ? -1 : 0);
            if ((dx != minedX || dz != minedZ) && safe.test(new Site(dx, feet, dz, SiteKind.PLAIN))) return true;
        }
        return false;
    }

    static double prospectCost(Site site, Vector3dc from, boolean seekMazeLoot) {
        double distance = IslandSpawns.distanceSquared(site, from);
        // Prefer a nearby maze for leather and fabric, but keep looking locally if it is far away.
        return distance + (Math.abs(site.y() - from.y()) > 2 ? 180 : 0) - (seekMazeLoot ? 48 * 48 : 0);
    }

    /** Detect pacing between waypoints without penalizing a long walk around a cliff. */
    static final class Progress {
        private final Vector3d goal = new Vector3d();
        private final Vector3d origin = new Vector3d();
        private double best, since;
        private double last = Double.NEGATIVE_INFINITY;

        void reset() {
            last = Double.NEGATIVE_INFINITY;
        }

        boolean stalled(Vector3dc position, Vector3dc target, double now) {
            double distance = position.distance(target);
            boolean reset = now - last > 4 || goal.distanceSquared(target) > 9
                || origin.distanceSquared(position) > 36 || distance < 1.5 || distance < best - 1.5;
            last = now;
            if (!reset && now - since < 10) return false;
            goal.set(target);
            origin.set(position);
            best = distance;
            since = now;
            return !reset;
        }
    }

    static Detour around(World world, Vector3dc from, Vector3dc goal, BotMemory memory, double now) {
        var aim = new Vector3d(goal).add(0, 1, 0);
        return around(BotHookshot.site(from), goal, site -> IslandSpawns.safe(world, site),
            point -> memory.risk(point, now) < 3 && !memory.explored(point, now),
            point -> {
                var eye = new Vector3d(point).add(0, 1.4, 0);
                var end = new Vector3d(aim);
                if (eye.distance(end) > 18) eye.lerp(end, 18 / eye.distance(end), end);
                return BotHookshot.clear(world, eye, end, .5);
            }, ThreadLocalRandom.current().nextInt(4));
    }

    static Detour around(Site start, Vector3dc goal, Predicate<Site> safe, Predicate<Vector3d> fresh,
                         Predicate<Vector3d> view, int heading) {
        var open = new ArrayDeque<Node>();
        var seen = new HashSet<Site>();
        open.add(new Node(start, null, 0));
        seen.add(start);
        Node closer = null, lookout = null, wander = null;
        var origin = center(start);
        double best = goal.distance(origin) - 2;
        int height = start.y();
        int views = 0;
        for (int i = 0; i < 180 && !open.isEmpty(); i++) {
            var node = open.removeFirst();
            var here = node.site;
            var point = center(here);
            double distance = goal.distance(point);
            if (node.depth > 0 && distance < .9) return path("around", node);
            if (point.distanceSquared(origin) >= 9 && fresh.test(point)) {
                if (distance < best) {
                    closer = node;
                    best = distance;
                }
                if (here.y() > height && views++ < 16 && view.test(point)) {
                    lookout = node;
                    height = here.y();
                }
                if (wander == null || node.depth > wander.depth) wander = node;
            }
            if (node.depth >= 12) continue;
            for (int j = 0; j < 4; j++) {
                int dir = (j + heading) & 3;
                int x = here.x() + (dir == 0 ? 1 : dir == 2 ? -1 : 0);
                int z = here.z() + (dir == 1 ? 1 : dir == 3 ? -1 : 0);
                for (int dy = -1; dy <= 1; dy++) {
                    var next = new Site(x, here.y() + dy, z, SiteKind.PLAIN);
                    if (seen.add(next) && safe.test(next)) {
                        open.addLast(new Node(next, node, node.depth + 1));
                        break;
                    }
                }
            }
        }
        if (closer != null) return path("around", closer);
        if (lookout != null) return path("lookout", lookout);
        return wander == null ? null : path("wander", wander);
    }

    private static Vector3d center(Site site) {
        return new Vector3d(site.x() + .5, site.y(), site.z() + .5);
    }

    private static Detour path(String reason, Node end) {
        var steps = new ArrayDeque<Vector3d>();
        for (var n = end; n.parent != null; n = n.parent) steps.addFirst(center(n.site));
        return new Detour(reason, List.copyOf(steps));
    }
}
