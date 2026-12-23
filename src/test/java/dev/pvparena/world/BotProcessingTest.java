package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.ItemResourceType;

class BotProcessingTest {
    @Test void investingInANewOreTierRequiresAWeaponACompleteKitAndFreeTime() {
        var free = BotEquipment.Detour.REARM;
        assertFalse(BotEquipment.canInvestInPick(6, 6, 6, free));
        assertTrue(BotEquipment.canInvestInPick(10, 6, 6, free));
        assertTrue(BotEquipment.canInvestInPick(20, 0, 0, free));
        assertFalse(BotEquipment.canInvestInPick(20, 7, 6, free));
        assertFalse(BotEquipment.canInvestInPick(20, 6, 6, new BotEquipment.Detour(new Vector3d(30, 40, 2), 80)));
    }

    @Test void positiveDefaultBurnTimeDoesNotTurnRubbleOrOreIntoFuel() {
        var rubble = new ItemResourceType("Rubble", 1);
        var fuel = new ItemResourceType("Fuel", 1);
        var wood = new ItemResourceType("Wood_Trunk", 1);
        assertFalse(BotEquipment.furnaceFuel(1, null));
        assertFalse(BotEquipment.furnaceFuel(1, new ItemResourceType[0]));
        assertFalse(BotEquipment.furnaceFuel(1, new ItemResourceType[] {rubble}));
        assertFalse(BotEquipment.furnaceFuel(6, new ItemResourceType[] {wood}));
        assertFalse(BotEquipment.furnaceFuel(0, new ItemResourceType[] {fuel}));
        assertTrue(BotEquipment.furnaceFuel(1, new ItemResourceType[] {fuel}));
        assertTrue(BotEquipment.furnaceFuel(9, new ItemResourceType[] {wood, fuel}));
    }

    @Test void scoutingRefreshesTheMapAfterMovingButIsRateLimited() {
        var task = new BotEquipment.Task();
        var p = new Vector3d(1, 145, 2);
        assertTrue(task.refreshHints(p, 1));
        p.x += 64;
        assertFalse(task.refreshHints(p, 10));
        assertTrue(task.refreshHints(p, 11));
        p.x += 63;
        assertFalse(task.refreshHints(p, 55));
        assertTrue(task.refreshHints(p, 56));
    }

    @Test void scoutsAnUnvisitedIslandAndRespectsRaceTimeAndFailedRoutes() {
        var task = new BotEquipment.Task();
        task.memory = new BotMemory();
        var p = new Vector3d(0, 145, 0);
        var otherFloor = new Arena(3, 265, -20, 6);
        var nearby = new Arena(35, 144, 0, 6);
        var distant = new Arena(125, 144, 0, 6);
        var vertical = new Arena(95, 224, 0, 6);
        task.hints = List.of(nearby, otherFloor, vertical, distant).stream()
            .map(site -> new IslandWorldGenerator.WorkshopHint(site, "Weapon_Bench", 3)).toList();
        var free = BotEquipment.Detour.REARM;
        assertNull(BotEquipment.nextIsland(task, p, 1, new BotEquipment.Detour(p, 40)));
        assertEquals(distant, BotEquipment.nextIsland(task, p, 1, free));
        task.triedWorkshops.put(distant, 90.);
        assertEquals(vertical, BotEquipment.nextIsland(task, p, 20, free));
        task.memory.rememberBench(vertical);
        assertNull(BotEquipment.nextIsland(task, p, 89, free));
        assertEquals(distant, BotEquipment.nextIsland(task, p, 90, free));
    }

    @Test void selectsLargestFeasibleBatchWithoutExceedingDeficitOrStock() {
        assertEquals(4, BotEquipment.processingRuns(6, 1, 6, n -> true));
        assertEquals(2, BotEquipment.processingRuns(6, 1, 6, n -> n <= 2));
        assertEquals(1, BotEquipment.processingRuns(6, 1, 1, n -> true));
        assertEquals(2, BotEquipment.processingRuns(3, 2, 6, n -> true));
        assertEquals(0, BotEquipment.processingRuns(6, 1, 6, n -> false));
        assertEquals(0, BotEquipment.processingRuns(0, 1, 6, n -> fail()));
        assertEquals(0, BotEquipment.processingRuns(6, 1, 0, n -> fail()));
    }

    @Test void onlyPartialLoadsGetOneShortWoodDetourPerPlan() {
        var task = new BotEquipment.Task();
        assertFalse(task.canTopUp(4, 6, 1));
        assertFalse(task.canTopUp(2, 2, 2));
        assertFalse(task.canTopUp(0, 4, 3));
        assertTrue(task.canTopUp(1, 4, 10));
        assertTrue(task.canTopUp(2, 4, 17));
        assertFalse(task.canTopUp(2, 4, 18));
        assertFalse(task.canTopUp(1, 3, 40));
    }

    @Test void aLongBatchCanMakeProgressAcrossMultipleRuns() {
        var task = new BotEquipment.Task();
        for (int t = 0; t <= 80; t++) {
            assertFalse(task.stalledBatch((t % 20) * .05f, t / 20, t));
        }
        for (int t = 81; t < 125; t++) assertFalse(task.stalledBatch(0, 4, t));
        assertTrue(task.stalledBatch(0, 4, 125));
        assertFalse(task.stalledBatch(0, 5, 126));
    }

    @Test void combatAndNewLoadsDoNotInheritStalledTime() {
        var task = new BotEquipment.Task();
        for (int t = 0; t < 45; t++) assertFalse(task.stalledBatch(.5f, 1, t));
        for (int t = 180; t < 225; t++) assertFalse(task.stalledBatch(.5f, 1, t));
        task.clearBatch();
        assertFalse(task.stalledBatch(.5f, 1, 225));
    }

    @Test void walkingBackAndForthDoesNotRenewTheWorkshopDeadline() {
        var task = new BotEquipment.Task();
        task.workshop = new Arena(0, 0, 0, 6);
        var start = new Vector3d(24.5, 1, .5);
        var closer = new Vector3d(16.5, 1, .5);
        assertFalse(task.workshopTimedOut(start, 1));
        assertEquals(46, task.workshopDeadline);
        assertFalse(task.workshopTimedOut(closer, 44));
        assertEquals(64, task.workshopDeadline);
        assertFalse(task.workshopTimedOut(start, 54));
        assertFalse(task.workshopTimedOut(closer, 61));
        assertTrue(task.workshopTimedOut(closer, 64));
        assertEquals(154, task.triedWorkshops.get(task.workshop));
    }

    @Test void repeatedFailuresBackOffPerBenchUntilVerifiedArrival() {
        var task = new BotEquipment.Task();
        var first = new Arena(0, 0, 0, 6);
        var other = new Arena(10, 0, 0, 6);
        var start = new Vector3d(24.5, 1, .5);
        double now = 0;
        for (double delay : new double[]{90, 180, 360, 360}) {
            task.workshop = first;
            assertFalse(task.workshopTimedOut(start, now));
            now += 45;
            assertTrue(task.workshopTimedOut(start, now));
            assertEquals(now + delay, task.triedWorkshops.get(first));
            assertFalse(task.triedWorkshops.containsKey(other));
            task.clearCraft();
            now += delay;
        }
        task.reachedWorkshop(first);
        assertFalse(task.triedWorkshops.containsKey(first));
        task.workshop = first;
        assertFalse(task.workshopTimedOut(start, now));
        assertTrue(task.workshopTimedOut(start, now + 45));
        assertEquals(now + 135, task.triedWorkshops.get(first));
    }

    @Test void aPendingPickupCanGuideTheReturnEvenAfterRespawn() {
        var task = new BotEquipment.Task();
        var site = new Arena(-90, 145, 72, 7);
        task.furnaceSite = site;
        task.expectedOutput = "Ingredient_Bar_Thorium";
        task.expectedQuantity = 4;
        var approach = new Vector3d(-87.5, 146, 72.5);
        assertEquals(site, task.workshopGoal(approach));
        assertNull(task.workshopGoal(new Vector3d()));
        task.clearBatch();
        assertNull(task.workshopGoal(approach));
        assertNull(task.expectedOutput);
        assertEquals(0, task.expectedQuantity);
    }
}
