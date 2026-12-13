package dev.pvparena.world;

import java.util.LinkedHashMap;
import java.util.UUID;

/** Learn only from our own encounters, without consulting another player's cooldowns. */
final class BotOpponent {
    static final class History {
        private final LinkedHashMap<UUID, BotOpponent> rivals = new LinkedHashMap<>(16, .75f, true);

        BotOpponent observed(UUID id) { return id == null ? null : rivals.get(id); }

        BotOpponent forRival(UUID id) {
            if (id == null) return null;
            var rival = rivals.computeIfAbsent(id, ignored -> new BotOpponent());
            if (rivals.size() > 16) rivals.pollFirstEntry();
            return rival;
        }
    }

    private double lastMelee = Double.NEGATIVE_INFINITY;
    private double lastShot = Double.NEGATIVE_INFINITY;
    private double guardSince = Double.NaN;
    private double observedGuard = Double.NEGATIVE_INFINITY;
    private double period;
    private int shots;
    private double fledAt = Double.NEGATIVE_INFINITY;
    private double flight;
    private double chaseWithoutProgress;
    private double chaseSampleAt = Double.NEGATIVE_INFINITY;
    private double disengageUntil;
    private double approachedAt = Double.NEGATIVE_INFINITY;

    void contact(double now, boolean projectile) {
        if (projectile) {
            shots = now - lastShot < 8 ? shots + 1 : 1;
            lastShot = now;
            return;
        }
        double elapsed = now - lastMelee;
        if (elapsed < .32) return; // Multiple effects of a single attack.
        lastMelee = now;
        if (elapsed > 1.5) period = 0;
        else if (period > 0 && Math.abs(elapsed - period) < .18) period = .65 * period + .35 * elapsed;
        else period = elapsed;
    }

    double nextContact(double now) {
        return period > 0 && now <= lastMelee + period && lastMelee > lastShot
            ? lastMelee + period - now : Double.POSITIVE_INFINITY;
    }

    void motion(double now, double dt, boolean away, boolean closing) {
        if (closing) {
            approachedAt = now;
            flight = 0;
        } else if (away && dt >= .05 && dt < 1) {
            flight = (now - fledAt <= .75 ? flight : 0) + dt;
            fledAt = now;
        }
    }

    // A short, visible guard can be waited out. Never let a held shield stall the fight.
    boolean waitForOpening(double now, boolean guarding) {
        if (!guarding) {
            guardSince = Double.NaN;
            return false;
        }
        if (Double.isNaN(guardSince) || now - observedGuard > .65) guardSince = now;
        observedGuard = now;
        return now - guardSince < .45;
    }

    boolean running(double now) {
        return flight >= .5 && now - fledAt < .65;
    }

    void trackPursuit(double now, double elapsed, double gapChange) {
        if (elapsed < .05) return;
        if (elapsed > .65 || now - chaseSampleAt > .65 || gapChange < -.5 * elapsed) chaseWithoutProgress = 0;
        else chaseWithoutProgress += elapsed;
        chaseSampleAt = now;
    }

    boolean losingGround(double now) {
        return chaseWithoutProgress >= 1.5 && now - chaseSampleAt < .65 && running(now);
    }

    void disengage(double now) {
        disengageUntil = now + 5;
        chaseWithoutProgress = 0;
    }

    boolean disengaged(double now) { return now < disengageUntil; }

    boolean archer(double now) {
        return shots >= 2 && now - lastShot < 7 && lastShot > lastMelee && lastShot > approachedAt;
    }
}
