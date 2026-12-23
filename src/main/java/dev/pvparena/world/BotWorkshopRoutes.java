package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3dc;

import dev.pvparena.world.IslandWorldGenerator.Site;

/** A bot's own verified station connections. The terrain and travel rules still decide eligibility. */
final class BotWorkshopRoutes {
    private record Leg(Site from, Site to, Arena workshop, double until) {}
    private record Failure(Site source, Arena workshop, double until) {}
    private record Missing(Site site, double until) {}

    private final List<Leg> routes = new ArrayList<>();
    private final List<Failure> failures = new ArrayList<>();
    private final List<Missing> missing = new ArrayList<>();
    private IslandTransit.BotTrip pending;
    private double arrivalDeadline;
    private Leg walking;

    // A map marker is only a candidate. Terrain may have prevented the pad from
    // generating, and an unloaded section must not erase that observation.
    boolean sourceAvailable(Site site, int floor, int pad, boolean marked, double now) {
        if (floor < 0) return marked && !missing(site, now);
        if (!missing.isEmpty()) missing.removeIf(old -> now >= old.until || old.site.equals(site));
        if (floor == pad && pad > 0) return true;
        if (missing.size() >= 24) missing.removeFirst();
        missing.add(new Missing(site, now + 180));
        routes.removeIf(leg -> leg.from.equals(site) || leg.to.equals(site));
        return false;
    }

    boolean missing(Site site, double now) {
        for (var entry : missing) if (now < entry.until && entry.site.equals(site)) return true;
        return false;
    }

    void depart(IslandTransit.BotTrip trip, double now, int waitSeconds) {
        pending = trip;
        walking = null;
        arrivalDeadline = now + waitSeconds + 45;
    }

    void interrupt() {
        pending = null;
        walking = null;
    }

    // A queued teleport may be cancelled or redirected to a fallback crystal.
    // Learn only after observing both the landing and the end of the walk.
    boolean observe(Vector3dc position, double now) {
        if (pending != null) {
            if (now > arrivalDeadline) pending = null;
            else for (var site : pending.destinations()) {
                if (IslandSpawns.distanceSquared(site, position) > 9) continue;
                walking = new Leg(pending.source(), site, pending.workshop(), now + 90);
                pending = null;
                break;
            }
        }
        if (walking == null) return false;
        if (now > walking.until) {
            walking = null;
            return false;
        }
        var goal = walking.workshop;
        if (position.distanceSquared(goal.x() + .5, goal.y() + 1, goal.z() + .5) > 25) return false;
        routes.removeIf(r -> now >= r.until || (r.from.equals(walking.from) && r.workshop.equals(goal)));
        if (routes.size() >= 16) routes.removeFirst();
        routes.add(new Leg(walking.from, walking.to, goal, now + 600));
        walking = null;
        return true;
    }

    // A different departure can still use the verified walk from the same landing.
    double landingBonus(Site source, Site destination, Arena goal, double now) {
        double bonus = 0;
        for (var leg : routes) {
            if (now >= leg.until || !leg.workshop.equals(goal) || !leg.to.equals(destination)) continue;
            if (leg.from.equals(source)) return 16;
            bonus = 8;
        }
        return bonus;
    }

    void avoid(Site source, Arena goal, double now) {
        failures.removeIf(f -> now >= f.until || (f.source.equals(source) && f.workshop.equals(goal)));
        if (failures.size() >= 8) failures.removeFirst();
        failures.add(new Failure(source, goal, now + 50));
        routes.removeIf(r -> r.from.equals(source) && r.workshop.equals(goal));
    }

    boolean blocked(Site source, Arena goal, double now) {
        for (var f : failures) {
            if (now < f.until && f.source.equals(source) && f.workshop.equals(goal)) return true;
        }
        return false;
    }
}
