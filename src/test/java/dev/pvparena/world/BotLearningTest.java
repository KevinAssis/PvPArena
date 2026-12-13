package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.asset.type.gameplay.DeathConfig.ItemsLossMode;

import dev.pvparena.world.BotMemory.Kind;

class BotLearningTest {
    @Test void saferRouteWinsUntilDangerFades() {
        var memory = new BotMemory();
        var from = new Vector3d();
        var near = new Vector3d(5, 0, 0);
        var safe = new Vector3d(-9, 0, 0);
        memory.remember(Kind.CACHE, near, 1, 0);
        memory.remember(Kind.CACHE, safe, 1, 0);
        memory.remember(Kind.DANGER, near, 0, 0);
        assertEquals(safe, memory.supplies(from, 1, s -> true).point());
        assertEquals(near, memory.supplies(from, 17, s -> true).point());
        assertNull(memory.supplies(from, 71, s -> true));
    }

    @Test void personalObservationsExpireAndDoNotTrackEntities() {
        var memory = new BotMemory();
        var point = new Vector3d(3, 0, 1);
        memory.remember(Kind.WEAPON, point, 0, 0);
        point.x = 20;
        assertEquals(3, memory.supplies(point, 1, s -> true).point().x());
        assertNull(memory.supplies(point, 13, s -> true));
        memory.remember(Kind.ORE, point, 5, 14);
        memory.forget(s -> s.block() == 5);
        assertNull(memory.supplies(point, 15, s -> true));
    }

    @Test void preferTheAffordableToolWhenBothUnlockTheSameOre() {
        assertTrue(BotEquipment.toolPriority(0) > BotEquipment.toolPriority(25));
        assertTrue(BotEquipment.toolPriority(25) > BotEquipment.toolPriority(160));
        assertTrue(BotEquipment.toolPriority(160) > 0);
    }

    @Test void aLargeVeinDoesNotEraseTheIntermediateMetalOrNearbyWood() {
        var memory = new BotMemory();
        var origin = new Vector3d();
        memory.remember(Kind.ORE, new Vector3d(0, 0, 1), 1, 1);
        memory.remember(Kind.WOOD, new Vector3d(0, 0, 2), 3, 1);
        for (int x = 2; x < 20; x++) memory.remember(Kind.ORE, new Vector3d(x, 0, 0), 2, 2);
        assertEquals(1, memory.supplies(origin, 5, s -> s.kind() == Kind.ORE).block());
        assertEquals(3, memory.supplies(origin, 5, s -> s.kind() == Kind.WOOD).block());
        assertNull(memory.supplies(origin, 103, s -> true));
    }

    @Test void itemLossFollowsWorldModeAndRespectsProtectedStacks() {
        assertEquals(0, BotDeath.lost(ItemsLossMode.NONE, 10, true, 100));
        assertEquals(10, BotDeath.lost(ItemsLossMode.ALL, 10, false, 0));
        assertEquals(3, BotDeath.lost(ItemsLossMode.CONFIGURED, 10, true, 30));
        assertEquals(0, BotDeath.lost(ItemsLossMode.CONFIGURED, 10, false, 30));
        assertEquals(0, BotDeath.lost(ItemsLossMode.CONFIGURED, 10, true, 0));
        assertEquals(1, BotDeath.lost(ItemsLossMode.CONFIGURED, 2, true, 1));
        assertEquals(2, BotDeath.lost(ItemsLossMode.CONFIGURED, 2, true, 100));
    }

    @Test void workshopsAreDeduplicatedAndRangeLimited() {
        var memory = new BotMemory();
        var local = new Arena(7, 1, 0, 3);
        var far = new Arena(53, 1, 0, 3);
        memory.rememberBench(new Arena(7, 1, 0, 3));
        memory.rememberBench(far);
        memory.rememberBench(new Arena(80, 1, 0, 3));
        assertEquals(List.of(local, far), memory.workshops(new Vector3d(), List.of(local)));
    }

    @Test void pickupMustBeReachableBeforeThePursuers() {
        var from = new Vector3d();
        var pursuer = new Vector3d(6, 0, 0);
        var cache = new Vector3d(-6, 0, 4);
        assertTrue(BotCombat.safePickup(from, cache, List.of(pursuer)));
        assertFalse(BotCombat.safePickup(from, cache, List.of(pursuer, new Vector3d(-5, 0, 4))));
        assertFalse(BotCombat.safePickup(from, new Vector3d(9, 0, 0), List.of(pursuer)));
        assertFalse(BotCombat.safePickup(from, new Vector3d(-6, 4, 0), List.of(pursuer)));
    }

    @Test void turnAwayFromThePursuerAtAnObstacle() {
        var turn = BotCombat.tangent(new Vector3d(0, 0, 3), new Vector3d(5, 0, 0), 1, 0);
        assertEquals(-1, turn.z);
        assertEquals(1, BotCombat.tangent(new Vector3d(0, 0, -1), new Vector3d(5, 0, 0), 1, 0).z);
    }

    @Test void rhythmsArePersonalAndDoNotLeakBetweenEnemies() {
        var history = new BotOpponent.History();
        var id = UUID.randomUUID();
        var rival = history.forRival(id);
        rival.contact(1, false);
        rival.contact(1.02, false);
        assertFalse(Double.isFinite(rival.nextContact(1.1)));
        rival.contact(1.8, false);
        assertEquals(.25, history.forRival(id).nextContact(2.35), 1e-6);
        assertFalse(Double.isFinite(history.forRival(UUID.randomUUID()).nextContact(2.35)));
        assertFalse(Double.isFinite(rival.nextContact(3)));
        assertNull(history.forRival(null));
    }

    @Test void waitingForDefenseToDropHasALimit() {
        var rival = new BotOpponent();
        assertTrue(rival.waitForOpening(10, true));
        assertTrue(rival.waitForOpening(10.3, true));
        assertFalse(rival.waitForOpening(10.5, true));
        assertFalse(rival.waitForOpening(10.9, true));
        assertFalse(rival.waitForOpening(11, false));
        assertTrue(rival.waitForOpening(11.2, true));
    }

    @Test void unproductivePursuitPausesOnlyForTheObservedRival() {
        var history = new BotOpponent.History();
        var id = UUID.randomUUID();
        assertNull(history.observed(id));
        var rival = history.forRival(id);
        for (int sample = 1; sample <= 6; sample++) {
            rival.motion(sample * .3, .3, true, false);
            rival.trackPursuit(sample * .3, .3, .2);
        }
        assertTrue(rival.losingGround(1.8));
        rival.trackPursuit(2.1, .3, -.3);
        assertFalse(rival.losingGround(2.1));
        rival.disengage(2.1);
        assertTrue(history.observed(id).disengaged(7));
        assertFalse(history.observed(id).disengaged(7.2));
        assertFalse(history.forRival(UUID.randomUUID()).disengaged(2.1));
    }

    @Test void movementAndWeaponChangesOverrideOldObservations() {
        var rival = new BotOpponent();
        rival.contact(1, true);
        assertFalse(rival.archer(1.1));
        rival.contact(3, true);
        assertTrue(rival.archer(7));
        rival.motion(7.1, .3, true, false);
        assertFalse(rival.running(7.1));
        rival.motion(7.4, .3, true, false);
        assertTrue(rival.running(7.5));
        rival.motion(7.6, .2, false, true);
        assertFalse(rival.running(7.6));
        assertFalse(rival.archer(7.6));
        rival.contact(8, true);
        rival.contact(9, false);
        assertFalse(rival.archer(9));
    }
}
