package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.gameplay.DeathConfig.ItemsLossMode;

import dev.pvparena.world.BotMemory.Kind;

class BotLearningTest {
    @Test void stalledRareLootSearchPausesOnlyWhileTheMaterialIsMissing() {
        var task = new BotEquipment.Task();
        String leather = "Ingredient_Leather_Medium";
        task.deferred = "Weapon_Daggers_Thorium";
        task.missedLoot("Ingredient_Fabric_Scrap_Linen", 100);
        assertEquals("Weapon_Daggers_Thorium", task.deferred);
        task.missedLoot(leather, 100);
        assertNull(task.deferred);
        assertTrue(task.waitingForLoot(leather, 1, 141));
        assertFalse(task.waitingForLoot(leather, 0, 141));
        assertFalse(task.waitingForLoot("Ingredient_Fabric_Scrap_Linen", 2, 141));
        assertFalse(task.waitingForLoot("Ingredient_Leather_Heavy", 2, 141));
        assertFalse(task.waitingForLoot(leather, 1, 220));
        assertFalse(new BotEquipment.Task().waitingForLoot(leather, 1, 141));
    }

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
        assertNull(memory.supplies(origin, 103, s -> s.kind() == Kind.WOOD));
        assertNull(memory.supplies(origin, 603, s -> true));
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

    @Test void seeksObservedMazePotsWithinBudgetAndSwitchesWhenStuck() {
        var task = new BotEquipment.Task();
        task.memory = new BotMemory();
        var loot = new IslandWorldGenerator.Loot(.5, 12, .1, 13);
        var from = new Vector3d();
        var near = new Vector3d(8, 0, 0);
        var far = new Vector3d(18, 0, 0);
        task.memory.remember(Kind.CACHE, new Vector3d(4, 0, 0), 11, 0);
        task.memory.remember(Kind.CACHE, near, 12, 0);
        task.memory.remember(Kind.CACHE, far, 13, 0);
        var race = new BotEquipment.Detour(new Vector3d(-10, 0, 0), 15);
        assertNull(BotEquipment.rememberedPot(task, from, 0, loot, race));
        var free = BotEquipment.Detour.REARM;
        assertEquals(near, BotEquipment.rememberedPot(task, from, 1, loot, free));
        assertEquals(near, BotEquipment.rememberedPot(task, from, 14, loot, free));
        assertEquals(far, BotEquipment.rememberedPot(task, from, 15, loot, free));
        assertTrue(task.memory.blocked(near, 16));
        task.memory.forget(s -> s.point().equals(far));
        assertNull(BotEquipment.rememberedPot(task, from, 40, loot, free));
        assertFalse(task.memory.blocked(far, 40));
        assertEquals(near, BotEquipment.rememberedPot(task, from, 51, loot, free));
        assertNull(BotEquipment.rememberedPot(task, from, 71, loot, free));
    }

    @Test void arrivingAtWorkshopKeepsItAvailableAndOnlyFailuresDelayRetry() {
        var task = new BotEquipment.Task();
        task.memory = new BotMemory();
        var first = new Arena(2, 4, 6, 1);
        var second = new Arena(8, 4, 6, 1);
        task.surveyWorkshop = first;
        BotEquipment.finishWorkshopSurvey(task, 15, false);
        assertEquals(105., task.triedWorkshops.get(first));
        task.surveyWorkshop = second;
        BotEquipment.finishWorkshopSurvey(task, 32, true);
        assertNull(task.surveyWorkshop);
        assertEquals(32, task.reconsiderAt);
        assertFalse(task.triedWorkshops.containsKey(second));
        assertTrue(task.triedWorkshops.containsKey(first));
        assertEquals(List.of(second), task.memory.workshops(new Vector3d(), List.of()));
    }

    @Test void interruptingAfterArrivalDoesNotBlockTheLootArea() {
        var task = new BotEquipment.Task();
        task.memory = new BotMemory();
        var pot = new Vector3d(8, 0, 0);
        task.potGoal = pot;
        task.potUntil = 20;
        BotEquipment.reachedPot(task, new Vector3d(5, 0, 0));
        assertEquals(pot, task.potGoal);
        BotEquipment.reachedPot(task, new Vector3d(6, 0, 1));
        assertNull(task.potGoal);
        BotEquipment.abandonSurvey(task, 10);
        assertFalse(task.memory.blocked(pot, 11));
    }

    @Test void expeditionsDoNotImmediatelyRetryTheSameEntrance() {
        var memory = new BotMemory();
        var task = new BotEquipment.Task();
        task.memory = memory;
        task.surveyGoal = new Vector3d(9, 15, 2);
        BotEquipment.abandonSurvey(task, 30);
        assertNull(task.surveyGoal);
        assertFalse(memory.explored(new Vector3d(11, 15, 2), 50));
        assertTrue(memory.blocked(new Vector3d(11, 15, 2), 50));
        assertFalse(memory.blocked(new Vector3d(11, 20, 2), 50));
        assertFalse(memory.blocked(new Vector3d(11, 15, 2), 66));
    }

    @Test void exploredCorridorsArePersonalAndDoNotHideOtherFloors() {
        var memory = new BotMemory();
        var position = new Vector3d(-7, 68, 3);
        memory.survey(position, 12, true);
        position.y += 5;
        assertFalse(memory.explored(position, 15));
        var nearby = new Vector3d(-5, 68, 3);
        assertTrue(memory.explored(nearby, 300));
        assertFalse(new BotMemory().explored(nearby, 300));
        assertFalse(memory.explored(nearby, 373));
    }

    @Test void searchingByShortStepsKeepsTheBeginningOfTheCorridor() {
        var memory = new BotMemory();
        var start = new Vector3d(0, 68, 0);
        memory.survey(start, 0, false);
        for (int x = 0; x <= 16; x += 2) memory.survey(new Vector3d(x, 68, 0), x + 1, true);
        assertTrue(memory.explored(start, 20));
        assertFalse(memory.blocked(start, 20));
        assertTrue(memory.explored(new Vector3d(16, 68, 0), 20));
    }

    @Test void remembersUsefulVeinsUntilDepletedEvenAfterSearchingTheCorridor() {
        var memory = new BotMemory();
        var from = new Vector3d(0, 68, 0);
        var point = new Vector3d(81, 68, 0);
        memory.remember(Kind.ORE, point, 5, 1);
        memory.survey(point, 2, true);
        assertNull(memory.vein(from, 100, s -> s.block() == 6));
        assertEquals(point, memory.vein(from, 200, s -> s.block() == 5).point());
        memory.survey(point, 201, false);
        assertNull(memory.vein(from, 202, s -> true));
        assertEquals(point, memory.vein(from, 240, s -> true).point());
        memory.forget(s -> s.point().equals(point));
        assertNull(memory.vein(from, 241, s -> true));
    }

    @Test void nearOreCountsForToolChoiceAndOneLargeVeinDoesNotEraseOtherMetals() {
        var memory = new BotMemory();
        var from = new Vector3d(0, 68, 0);
        memory.remember(Kind.ORE, new Vector3d(1, 68, 0), 8, 10);
        for (int i = 0; i < 40; i++) memory.remember(Kind.ORE, new Vector3d(i, 68, 8), 9, 20);
        assertNull(memory.vein(from, 30, s -> s.block() == 8));
        assertNotNull(memory.vein(from, 30, 0, s -> s.block() == 8));
        assertNull(memory.vein(from, 611, 0, s -> s.block() == 8));
    }

    @Test void onlyNewProgressTowardsEachProcessorExtendsTheTrip() {
        var task = new BotEquipment.Task();
        task.metalTrip = true;
        var bench = new Arena(0, 67, 0, 0);
        var far = new Vector3d(80.5, 68, .5);
        var near = new Vector3d(64.5, 68, .5);
        task.approachProcessor(bench, far, 10);
        task.approachProcessor(bench, near, 20);
        assertEquals(20, task.progressAt);
        task.approachProcessor(bench, far, 30);
        task.approachProcessor(new Arena(20, 67, 0, 0), near, 40);
        task.approachProcessor(bench, near, 50);
        assertEquals(20, task.progressAt);
        task.approachProcessor(bench, new Vector3d(56.5, 68, .5), 60);
        assertEquals(60, task.progressAt);
    }

    @Test void handCraftingRequiresExplicitFieldcraft() {
        assertFalse(BotEquipment.allowsFieldcraft(null));
        assertFalse(BotEquipment.allowsFieldcraft(new BenchRequirement[0]));
        var req = new BenchRequirement();
        req.id = "Fieldcraft";
        req.type = BenchType.Crafting;
        req.requiredTierLevel = 1;
        var requirements = new BenchRequirement[] { req };
        assertTrue(BotEquipment.allowsFieldcraft(requirements));
        req.type = BenchType.Processing;
        assertFalse(BotEquipment.allowsFieldcraft(requirements));
        req.type = BenchType.Crafting;
        req.id = "Weapon_Bench";
        assertFalse(BotEquipment.allowsFieldcraft(requirements));
    }

    @Test void affordableBatchesWinOverProjectsMissingSeveralBars() {
        assertEquals(0, BotEquipment.batchValue(0, 0));
        assertTrue(BotEquipment.batchValue(0, 4) > BotEquipment.batchValue(0, 7));
        assertTrue(BotEquipment.batchValue(1, 0) > BotEquipment.batchValue(.75, 1));
        assertTrue(BotEquipment.batchValue(.75, 1) > BotEquipment.batchValue(.25, 4));
    }

    @Test void stopsChasingAcrossAFloorButRespondsToANewOpportunity() {
        var pursuit = new BotCombat.Pursuit();
        var p = new Vector3d(-5.6, 136, 22.5);
        var rival = new Vector3d(-5.1, 139, 22.4);
        for (int t = 0; t < 10; t++) {
            p.x = t % 2 == 0 ? -5.6 : -5.7;
            assertFalse(pursuit.stalled(p, rival, t));
        }
        assertTrue(pursuit.stalled(p, rival, 10));
        assertTrue(pursuit.blocked(p, rival, 11));
        assertFalse(pursuit.blocked(p, new Vector3d(rival).sub(0, 1, 0), 12));
        assertFalse(pursuit.blocked(p, new Vector3d(rival).add(4, 0, 0), 12));
        assertFalse(pursuit.blocked(new Vector3d(p).add(8, 0, 0), rival, 12));
        assertFalse(pursuit.blocked(p, rival, 28));
    }

    @Test void realProgressAndAttacksKeepAChaseAlive() {
        var pursuit = new BotCombat.Pursuit();
        var p = new Vector3d();
        var rival = new Vector3d(0, 3, 0);
        for (int t = 0; t < 30; t++) {
            p.x = 30 - t;
            assertFalse(pursuit.stalled(p, rival, t));
        }
        for (int t = 30; t < 80; t++) {
            if (t % 8 == 0) pursuit.reset();
            assertFalse(pursuit.stalled(p, rival, t));
        }
        for (int t = 80; t < 100; t++) {
            assertFalse(pursuit.stalled(p, new Vector3d(0, 2, 0), t));
        }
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
