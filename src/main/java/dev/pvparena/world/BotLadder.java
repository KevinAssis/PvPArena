package dev.pvparena.world;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

final class BotLadder {
    private BotLadder() {}

    record Route(int x, int z, int ladder, Vector3d entry, Vector3d exit, boolean ascending) {
        boolean intact(World world) {
            int start = (int) Math.min(entry.y, exit.y);
            int end = (int) Math.max(entry.y, exit.y);
            for (int y = start; y < end; y++) {
                if (BotHookshot.blockAt(world, x, y, z) != ladder) return false;
            }
            return IslandSpawns.safe(world, BotHookshot.site(exit));
        }
    }

    static Route find(World world, IslandWorldGenerator generator, Vector3dc from, Vector3dc goal) {
        if (Math.abs(from.y() - goal.y()) < 2.5 && from.distanceSquared(goal) < 30 * 30) return null;
        int seed = (int) world.getWorldConfig().getSeed();
        for (var shaft : generator.botShafts(seed, from)) {
            double fromShaft = Math.hypot(from.x() - shaft.x() - .5, from.z() - shaft.z() - .5);
            if (fromShaft > 27) continue;
            int fromY = nearestFloor(shaft, from.y());
            int toY = destinationFloor(shaft, goal);
            if (fromY == toY || Math.abs(from.y() - fromY) > 1.3) continue;
            var entry = landing(world, shaft, fromY, from);
            var exit = landing(world, shaft, toY, goal);
            if (entry == null || exit == null) continue;
            var route = new Route(shaft.x(), shaft.z(), generator.interiors().ladder(), entry, exit, toY > fromY);
            if (route.intact(world)) return route;
        }
        return null;
    }

    static int destinationFloor(IslandWorldGenerator.Shaft shaft, Vector3dc goal) {
        // Stacked islands can share the same x/z. A ladder ends at its own island.
        if (goal.y() < shaft.bottom() - 2 || goal.y() > shaft.top() + 3
            || Math.hypot(goal.x() - shaft.x() - .5, goal.z() - shaft.z() - .5) > 24) {
            return shaft.outside();
        }
        return nearestFloor(shaft, goal.y());
    }

    private static int nearestFloor(IslandWorldGenerator.Shaft shaft, double y) {
        int first = shaft.firstFloor();
        int floor = first - IslandInterior.FLOOR_STEP * (int) Math.round((first - y) / IslandInterior.FLOOR_STEP);
        floor = Math.clamp(floor, shaft.bottom(), first);
        return Math.abs(y - shaft.top() - 1) < Math.abs(y - floor) ? shaft.top() + 1 : floor;
    }

    private static Vector3d landing(World world, IslandWorldGenerator.Shaft shaft, int y, Vector3dc toward) {
        Vector3d best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (Math.abs(dx) + Math.abs(dz) != 1) continue;
            var pos = new Vector3d(shaft.x() + dx + .5, y, shaft.z() + dz + .5);
            double distance = toward.distanceSquared(pos);
            if (distance < nearest && IslandSpawns.safe(world, BotHookshot.site(pos))) {
                nearest = distance;
                best = pos;
            }
        }
        return best;
    }

    static Vector3dc avoidShaft(World world, Route route, Vector3dc from, Vector3dc goal) {
        if (Math.abs(from.y() - route.exit().y) > .6 || from.distanceSquared(route.exit()) > 12) return goal;
        var direction = new Vector3d(goal).sub(from);
        direction.y = 0;
        double length = direction.length();
        if (length < 2) return goal;
        direction.div(length);
        var shaft = new Vector3d(route.x() + .5, from.y(), route.z() + .5);
        var offset = new Vector3d(shaft).sub(from);
        double along = offset.dot(direction);
        if (along <= 0 || along >= length || offset.fma(-along, direction).lengthSquared() > 1) return goal;
        Vector3d best = null;
        for (int side : new int[]{-1, 1}) {
            var point = new Vector3d(shaft).add(-direction.z * side * 1.8, 0, direction.x * side * 1.8);
            var site = BotHookshot.site(point);
            point.set(site.x() + .5, site.y(), site.z() + .5);
            if (IslandSpawns.safe(world, site) && BotCombat.canApproach(world, from, point)
                && (best == null || goal.distanceSquared(point) < goal.distanceSquared(best))) best = point;
        }
        return best == null ? goal : best;
    }

    static final class Traversal {
        final Route route;
        Vector3d last;
        double nextAt;
        boolean arrived;

        Traversal(Route route) { this.route = route; }

        boolean advance(World world, Store<EntityStore> store, Ref<EntityStore> actor, TransformComponent transform, double now) {
            if (now < nextAt) return true;
            if (!route.intact(world) || (last != null && transform.getPosition().distanceSquared(last) > 1.44)) return false;
            var velocity = store.getComponent(actor, Velocity.getComponentType());
            if (velocity != null) velocity.setZero();
            if (last != null && Math.abs(last.y - route.exit.y) < .05) {
                transform.teleportPosition(route.exit);
                arrived = true;
                return false;
            }
            double y = last == null ? route.entry.y : last.y;
            if (last != null) y += Math.copySign(Math.min(.42, Math.abs(route.exit.y - y)), route.ascending ? 1 : -1);
            last = new Vector3d(route.x + .5, y, route.z + .5);
            transform.teleportPosition(last);
            nextAt = now + .12;
            return true;
        }
    }
}
