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

        boolean outmatchedBy(Profile enemy, int aggression) {
            double threshold = 1.30 + Math.clamp(aggression, 0, 100) * .006;
            return enemy.power() > threshold * power();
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
        String animation = held.getItem().getPlayerAnimationsId();
        boolean ranged = BotEquipment.isBow(held.getItemId()) || "Crossbow".equals(animation)
            || "Crossbow_Heavy".equals(animation) || "Handgun".equals(animation);
        double level = Math.max(0, held.getItem().getItemLevel());
        return ranged && distance < 4.5 ? 8 + .15 * level : 16 + .4 * level;
    }

    static Vector3d retreat(World world, Vector3dc position, List<Vector3d> threats) {
        if (threats.isEmpty()) return null;
        double start = separation(position, threats);
        int startY = (int) Math.floor(position.y());
        double bestDistance = start + 1.25;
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
                if (step >= 2 && next.distanceSquared(position) >= 4 && distance > bestDistance) {
                    bestDistance = distance;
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
