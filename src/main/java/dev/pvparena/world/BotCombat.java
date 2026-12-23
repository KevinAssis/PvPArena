package dev.pvparena.world;

import java.util.List;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.CombatEffects;
import dev.pvparena.state.GameManager;
import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;

final class BotCombat {
    private BotCombat() {}

    record Profile(double weapon, double condition, double modifiers) {
        double power() { return weapon * condition * modifiers; }

        boolean outmatchedBy(Profile enemy, int aggression, int attackBias, double support) {
            if (attackBias <= 0) return true;
            if (attackBias >= 100) return false;
            double threshold = (1.30 + Math.clamp(aggression, 0, 100) * .006)
                * attackBias / (100 - attackBias);
            return enemy.power() > threshold * (power() + support);
        }
    }

    static boolean closingFast(Vector3dc actor, Vector3dc previous, Vector3dc current, double elapsed) {
        return elapsed >= .05 && elapsed < 1 && previous.distance(actor) - current.distance(actor) > 3 * elapsed;
    }

    static boolean movingAway(Vector3dc actor, Vector3dc previous, Vector3dc current, double elapsed) {
        return elapsed >= .05 && elapsed < 1 && current.distance(actor) - previous.distance(actor) > 1.5 * elapsed;
    }

    static boolean guardWindow(double untilAttack) {
        return untilAttack > .14 && untilAttack <= .46;
    }

    // Recheck when an attack becomes available or the gap is likely to close.
    // This only schedules a decision. The weapon cooldown is always checked again.
    static double nextCheck(double now, double scheduled, double ready, double distance) {
        if (ready > now) return Math.min(scheduled, ready);
        if (distance > 2.65 && distance < 5) {
            return Math.min(scheduled, now + Math.max(.12, (distance - 2.65) / 8));
        }
        return scheduled;
    }

    /** Seeing a rival through a shaft does not mean we can reach their floor. */
    static final class Pursuit {
        private final BotSearch.Progress progress = new BotSearch.Progress();
        private final Vector3d blockedAt = new Vector3d();
        private final Vector3d rivalAt = new Vector3d();
        private double retryAt;

        void reset() {
            progress.reset();
        }

        boolean stalled(Vector3dc position, Vector3dc target, double now) {
            if (position.distanceSquared(target) <= 2.65 * 2.65) {
                reset();
                return false;
            }
            if (!progress.stalled(position, target, now)) return false;
            blockedAt.set(position);
            rivalAt.set(target);
            retryAt = now + 18;
            return true;
        }

        boolean blocked(Vector3dc position, Vector3dc target, double now) {
            return now < retryAt && position.distanceSquared(target) > 2.65 * 2.65
                && blockedAt.distanceSquared(position) < 8 * 8 && rivalAt.distanceSquared(target) < 3 * 3;
        }
    }

    static final class RetreatProgress {
        private final Vector3d origin = new Vector3d();
        private final Vector3d heading = new Vector3d();
        private double since;
        private double last = Double.NEGATIVE_INFINITY;
        private double lastReversal = Double.NEGATIVE_INFINITY;
        private int reversals;

        boolean stalled(Vector3dc position, Vector3dc destination, double time) {
            if (time - last > 2) reset();
            if (!Double.isFinite(last) || origin.distanceSquared(position) > 4.5 * 4.5) {
                origin.set(position);
                since = time;
            }
            last = time;
            if (time - lastReversal > 4.5) reversals = 0;
            if (destination != null) {
                double dx = destination.x() - position.x(), dz = destination.z() - position.z();
                double length = Math.hypot(dx, dz);
                if (length > 1) {
                    dx /= length;
                    dz /= length;
                    if (dx * heading.x() + dz * heading.z() < -.5) {
                        reversals++;
                        lastReversal = time;
                    }
                    heading.set(dx, 0, dz);
                }
            }
            return time - since >= 3.5 || reversals >= 2;
        }

        void reset() {
            last = Double.NEGATIVE_INFINITY;
            lastReversal = Double.NEGATIVE_INFINITY;
            reversals = 0;
            heading.zero();
        }
    }

    static Profile assess(Store<EntityStore> store, Ref<EntityStore> actor, PvPConfig config, boolean own, double distance) {
        var held = InventoryComponent.getItemInHand(store, actor);
        double damage = weaponThreat(held, distance);
        if (own) {
            // A bot knows what it can equip. The opponent's unselected inventory is private.
            var inventory = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            short melee = BotEquipment.best(inventory, BotEquipment::isMelee);
            if (melee >= 0) damage = Math.max(damage, weaponThreat(inventory.getItemStack(melee), distance));
            if (config.extras().botRanged() && distance >= 5 && BotEquipment.best(inventory, BotActions.ARROW::equals) >= 0) {
                short bow = BotEquipment.best(inventory, BotEquipment::isBow);
                if (bow >= 0) damage = Math.max(damage, weaponThreat(inventory.getItemStack(bow), distance));
            }
        }
        float modifier = CombatEffects.of(GameManager.getScore(actor, store, config), config).damagePercent();
        double multiplier = 1 + modifier / 100.0;
        if (MatchBots.body(actor, store) != null) {
            multiplier *= 1 + Math.clamp(config.extras().botDamagePercent(), -90, 300) / 100.0;
        }

        var stats = store.getComponent(actor, EntityStatMap.getComponentType());
        var health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        double current = health == null ? 100 : Math.max(1, health.get());
        double maximum = health == null ? 100 : Math.max(1, health.getMax());
        var armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType());
        double protection = 0;
        if (armor != null) {
            var inventory = armor.getInventory();
            for (short slot = 0; slot < inventory.getCapacity(); slot++) {
                var item = inventory.getItemStack(slot);
                if (!ItemStack.isEmpty(item) && !item.isBroken() && item.getItem().getArmor() != null) {
                    protection += .035 + .003 * Math.max(0, item.getItem().getItemLevel());
                }
            }
        }
        // Wounds and equipment count in full. Compress stat bonuses so a small score penalty does not dictate the tactic.
        double condition = Math.min(1, current / maximum) * (1 + Math.min(.7, protection));
        double modifiers = Math.pow(Math.clamp(multiplier, .1, 6), .75) * Math.sqrt(Math.clamp(maximum / 100, .1, 6));
        return new Profile(damage, condition, modifiers);
    }

    private static double weaponThreat(ItemStack held, double distance) {
        if (ItemStack.isEmpty(held) || held.isBroken() || held.getItem().getWeapon() == null) return 8;
        boolean ranged = rangedWeapon(held);
        double level = Math.max(0, held.getItem().getItemLevel());
        return ranged && distance < 4.5 ? 8 + .15 * level : 16 + .4 * level;
    }

    static boolean rangedWeapon(ItemStack held) {
        if (ItemStack.isEmpty(held) || held.isBroken()) return false;
        String animation = held.getItem().getPlayerAnimationsId();
        return BotEquipment.isBow(held.getItemId()) || "Crossbow".equals(animation)
            || "Crossbow_Heavy".equals(animation) || "Handgun".equals(animation);
    }

    // Cross the line of fire without drifting out of accurate bow range.
    static Vector3d strafeDirection(Vector3dc from, Vector3dc enemy, int side) {
        double dx = enemy.x() - from.x(), dz = enemy.z() - from.z();
        double length = Math.hypot(dx, dz);
        if (length < 7 || length > 17) return null;
        double approach = Math.clamp((length - 9) / 8, 0, .65);
        return new Vector3d(approach * dx - side * dz, 0, approach * dz + side * dx).normalize();
    }

    // Check the whole step before asking Seek to follow it.
    static Vector3d sidestep(World world, Vector3dc from, Vector3dc enemy, int side) {
        var direction = strafeDirection(from, enemy, side);
        if (direction == null) return null;
        Vector3d next = null;
        int y = (int) Math.floor(from.y());
        for (int step = 1; step <= 4; step++) {
            int x = (int) Math.floor(from.x() + direction.x * step);
            int z = (int) Math.floor(from.z() + direction.z * step);
            next = groundAt(world, x, y, z);
            if (next == null) return null;
            y = (int) next.y();
        }
        return next;
    }

    static Vector3d roundGuard(World world, Vector3dc from, Vector3dc enemy, int side) {
        var offset = new Vector3d(from).sub(enemy);
        offset.y = 0;
        if (offset.lengthSquared() < .5) return null;
        offset.normalize();
        int x = (int) Math.floor(enemy.x() + 1.1 * offset.x - 1.65 * side * offset.z);
        int z = (int) Math.floor(enemy.z() + 1.1 * offset.z + 1.65 * side * offset.x);
        var step = groundAt(world, x, (int) Math.floor(from.y()), z);
        return step != null && step.distanceSquared(from) > .6 && canApproach(world, from, step) ? step : null;
    }

    static boolean safePickup(Vector3dc from, Vector3dc point, List<Vector3d> threats) {
        if (from.distanceSquared(point) > 18 * 18 || Math.abs(point.y() - from.y()) > 2) return false;
        for (var enemy : threats) {
            double current = from.distance(enemy);
            if (point.distance(enemy) < from.distance(point) + 1 || point.distance(enemy) < Math.min(6, current)) return false;
        }
        return true;
    }

    static Vector3d retreat(World world, Vector3dc position, List<Vector3d> threats,
                            Vector3dc objective, boolean seekCover) {
        if (threats.isEmpty()) return null;
        double start = separation(position, threats);
        int startY = (int) Math.floor(position.y());
        double minDistance = start + 1.25;
        double bestScore = Double.NEGATIVE_INFINITY;
        var shooter = seekCover ? new Vector3d(threats.getFirst()).add(0, 1.35, 0) : null;
        Vector3d best = null;
        for (int turn = 0; turn < 16; turn++) {
            double direction = turn * Math.TAU / 16;
            int y = startY;
            for (int step = 1; step <= 7; step++) {
                int x = (int) Math.floor(position.x() + Math.cos(direction) * step);
                int z = (int) Math.floor(position.z() + Math.sin(direction) * step);
                var next = groundAt(world, x, y, z);
                if (next == null) break;
                y = (int) next.y();
                double distance = separation(next, threats);
                if (distance < Math.min(3, start) - .4) break;
                if (step < 2 || next.distanceSquared(position) < 4 || distance <= minDistance) continue;
                double score = distance;
                if (objective != null) score += .65 * (position.distance(objective) - next.distance(objective));
                // Sample only a few promising destinations per direction.
                if (shooter != null && step >= 4 && step % 2 == 0 && score + 4 > bestScore
                    && !BotHookshot.clear(world, shooter, new Vector3d(next).add(0, 1, 0), .3)) score += 4;
                if (score > bestScore) {
                    bestScore = score;
                    best = next;
                }
            }
        }
        return best;
    }

    private static double separation(Vector3dc position, List<Vector3d> threats) {
        double nearest = Double.POSITIVE_INFINITY;
        for (var threat : threats) nearest = Math.min(nearest, position.distanceSquared(threat));
        return Math.sqrt(nearest);
    }

    static Vector3d cutoff(World world, Vector3dc from, Vector3dc target, Vector3dc velocity) {
        double speed = Math.hypot(velocity.x(), velocity.z());
        if (speed < 1.5 || speed > 9 || Math.abs(from.y() - target.y()) > 1.5) return null;
        double dx = velocity.x() / speed, dz = velocity.z() / speed;
        double lead = Math.min(6, speed * Math.clamp(from.distance(target) / 5, .55, 1.35));
        var point = new Vector3d(target);
        for (int step = 0; step < lead; step++) {
            if (!canStep(world, point, dx, dz)) {
                var turn = tangent(from, point, dx, dz);
                if (!canStep(world, point, turn.x, turn.z)) turn.negate();
                if (!canStep(world, point, turn.x, turn.z)) break;
                dx = turn.x;
                dz = turn.z;
            }
            point.add(dx, 0, dz);
        }
        if (point.distanceSquared(target) < .5 || !canApproach(world, from, point)
            || !BotHookshot.clear(world, new Vector3d(from).add(0, 1, 0), new Vector3d(point).add(0, 1, 0), .3)) return null;
        return point;
    }

    static Vector3d tangent(Vector3dc from, Vector3dc point, double dx, double dz) {
        double side = (point.z() - from.z()) * dx - (point.x() - from.x()) * dz;
        return side >= 0 ? new Vector3d(-dz, 0, dx) : new Vector3d(dz, 0, -dx);
    }

    private static boolean canStep(World world, Vector3dc point, double dx, double dz) {
        return IslandSpawns.safe(world, new Site((int) Math.floor(point.x() + dx), (int) Math.floor(point.y()),
            (int) Math.floor(point.z() + dz), SiteKind.PLAIN));
    }

    static boolean canApproach(World world, Vector3dc position, Vector3dc target) {
        double dx = target.x() - position.x(), dz = target.z() - position.z();
        double distance = Math.hypot(dx, dz);
        if (distance <= 2 && Math.abs(target.y() - position.y()) <= 1.1) return true;
        if (distance < .01) return false;
        int y = (int) Math.floor(position.y());
        for (int step = 1; step <= Math.min(3, distance); step++) {
            int x = (int) Math.floor(position.x() + dx * step / distance);
            int z = (int) Math.floor(position.z() + dz * step / distance);
            var next = groundAt(world, x, y, z);
            if (next == null) return false;
            y = (int) next.y();
        }
        return true;
    }

    private static Vector3d groundAt(World world, int x, int y, int z) {
        for (int offset : new int[] {0, -1, 1}) {
            if (IslandSpawns.safe(world, new Site(x, y + offset, z, SiteKind.PLAIN))) {
                return new Vector3d(x + .5, y + offset, z + .5);
            }
        }
        return null;
    }
}
