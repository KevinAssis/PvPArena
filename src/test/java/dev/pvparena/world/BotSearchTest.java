package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.function.Predicate;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;

class BotSearchTest {
    private static final Site START = new Site(0, 12, 0, SiteKind.PLAIN);

    @Test void mazeExitIsAtGroundLevelAndCaveExitIsAboveTheLadder() {
        var maze = new IslandWorldGenerator.Shaft(-134, 26, 82, 73, 78, 73);
        assertFalse(maze.needsExit(73));
        assertTrue(maze.needsExit(78));
        var cave = new IslandWorldGenerator.Shaft(2, 2, 71, 58);
        assertFalse(cave.needsExit(72));
        assertTrue(cave.needsExit(68));
        assertFalse(cave.needsExit(50));
    }
    @Test void seeksNearbyMazeForMissingLootButKeepsLocalCaveAsFallback() {
        var from = new Vector3d(.5, 12, .5);
        var cave = new Site(4, 8, 0, SiteKind.INTERIOR);
        var maze = new Site(36, 12, 0, SiteKind.INTERIOR);
        var distant = new Site(86, 12, 0, SiteKind.INTERIOR);
        double caveCost = BotSearch.prospectCost(cave, from, false);
        assertTrue(BotSearch.prospectCost(maze, from, true) < caveCost);
        assertTrue(BotSearch.prospectCost(maze, from, false) > caveCost);
        assertTrue(BotSearch.prospectCost(distant, from, true) > caveCost);
    }

    @Test void detectsPacingBetweenWaypointsButAllowsProgressAndChangingPlans() {
        var progress = new BotSearch.Progress();
        var goal = new Vector3d(32.5, 266, 184.5);
        var position = new Vector3d(57.5, 266, 184.5);
        for (int t = 0; t <= 11; t++) {
            position.x = t % 2 == 0 ? 57.5 : 59.3;
            assertEquals(t == 10, progress.stalled(position, goal, t));
        }
        for (int t = 12; t < 35; t++) {
            position.z += 1;
            assertFalse(progress.stalled(position, goal, t));
        }
        for (int t = 35; t < 60; t++) {
            if (t % 7 == 0) goal.x += 8;
            assertFalse(progress.stalled(position, goal, t));
        }
        assertFalse(progress.stalled(position, goal, 80));
    }

    @Test void walksAroundWallWithoutCrossingItOrTheVoid() {
        var goal = new Vector3d(4.5, 12, .5);
        Predicate<Site> safe = s -> s.y() == 12 && s.x() >= 0 && s.x() <= 4
            && s.z() >= 0 && s.z() <= 3 && (s.x() != 2 || s.z() == 3);
        var detour = BotSearch.around(START, goal, safe, p -> true, p -> false, 1);
        assertEquals("around", detour.reason());
        assertEquals(goal, detour.steps().getLast());
        var previous = new Vector3d(.5, 12, .5);
        for (var point : detour.steps()) {
            assertTrue(safe.test(new Site((int) point.x, (int) point.y, (int) point.z, SiteKind.PLAIN)));
            assertEquals(1, point.distance(previous));
            previous = point;
        }
    }

    @Test void lookoutMustOfferAViewAndWanderingMustLeadSomewhereNew() {
        var goal = new Vector3d(15.5, 12, .5);
        Predicate<Site> ridge = s -> s.x() == 0 && s.z() >= 0 && s.z() <= 5 && s.y() == 12 + s.z();
        var climb = BotSearch.around(START, goal, ridge, p -> true, p -> p.y < 17, 0);
        assertEquals("lookout", climb.reason());
        assertEquals(16, climb.steps().getLast().y);
        var wander = BotSearch.around(START, goal, ridge, p -> p.y < 17, p -> false, 0);
        assertEquals("wander", wander.reason());
        assertTrue(wander.steps().getLast().y < 17);
        assertNull(BotSearch.around(START, goal, ridge, p -> false, p -> true, 0));
        assertNull(BotSearch.around(START, goal, s -> false, p -> true, p -> true, 0));
    }

    @Test void learnsOnlyAfterObservingTheActualLandingAndFinishingTheWalk() {
        var memory = new BotWorkshopRoutes();
        var closed = new Site(60, 30, 0, SiteKind.PLAIN);
        var fallback = new Site(62, 30, 5, SiteKind.PLAIN);
        var site = new Arena(80, 29, 5, 5);
        var goal = new Vector3d(80.5, 30, 5.5);
        var trip = new IslandTransit.BotTrip(START, List.of(closed, fallback), null, goal, site);
        memory.depart(trip, 0, 1);
        assertFalse(memory.observe(goal, 2));
        assertFalse(memory.observe(new Vector3d(62.5, 30, 5.5), 4));
        assertEquals(0, memory.landingBonus(START, fallback, site, 4));
        assertTrue(memory.observe(goal, 14));
        assertFalse(memory.observe(goal, 15));
        assertEquals(16, memory.landingBonus(START, fallback, site, 15));
        assertEquals(8, memory.landingBonus(new Site(12, 12, 4, SiteKind.PLAIN), fallback, site, 15));
        assertEquals(0, memory.landingBonus(START, closed, site, 15));
        assertEquals(0, memory.landingBonus(fallback, START, site, 15));
        assertEquals(0, memory.landingBonus(START, fallback, site, 615));
    }

    @Test void abandonedStationDoesNotBlockAnotherWorkshopOrSurviveForever() {
        var memory = new BotWorkshopRoutes();
        var site = new Arena(80, 29, 5, 5);
        var pad = new Site(81, 30, 6, SiteKind.PLAIN);
        var goal = new Vector3d(80.5, 30, 5.5);
        var trip = new IslandTransit.BotTrip(START, List.of(pad), null, goal, site);
        memory.depart(trip, 1, 1);
        memory.interrupt();
        assertFalse(memory.observe(goal, 2));
        memory.depart(trip, 4, 1);
        assertFalse(memory.observe(goal, 55));
        memory.depart(trip, 60, 1);
        assertTrue(memory.observe(goal, 61));
        memory.avoid(START, site, 62);
        assertEquals(0, memory.landingBonus(START, pad, site, 63));
        assertTrue(memory.blocked(START, site, 63));
        assertFalse(memory.blocked(START, new Arena(12, 29, 5, 5), 63));
        assertFalse(memory.blocked(START, site, 112));
    }

    @Test void anotherBatchCanExtendTheWaitOnlyWhileProgressIsVisible() {
        var task = new BotEquipment.Task();
        var site = new Arena(7, 22, 4, 5);
        task.watchProcessor(site, 10, Float.NaN);
        task.watchProcessor(site, 49, .6f);
        task.watchProcessor(site, 50, .6f);
        assertEquals(52, task.retryFurnaceUntil);
        task.watchProcessor(site, 51, .7f);
        assertEquals(61, task.retryFurnaceUntil);
        for (int time = 52; time < 90; time++) task.watchProcessor(site, time, time % 2);
        assertEquals(78, task.retryFurnaceUntil);
        task.watchProcessor(new Arena(11, 22, 14, 5), 90, Float.NaN);
        assertEquals(132, task.retryFurnaceUntil);
    }

    @Test void nextStopBreaksTiesButDoesNotTurnAnOngoingTripAround() {
        var position = new Vector3d(.5, 72, .5);
        var a = new Arena(-50, 71, 0, 6);
        var b = new Arena(50, 71, 0, 6);
        var tannery = new Arena(80, 71, 0, 6);
        assertTrue(BotEquipment.processorCost(position, b, tannery, null)
            < BotEquipment.processorCost(position, a, tannery, null));
        assertTrue(BotEquipment.processorCost(position, a, tannery, a)
            < BotEquipment.processorCost(position, b, tannery, a));
    }

    @Test void prefersAStationOnTheWorkshopLevelToAnOverlappingIsland() {
        var furnace = new Vector3d(-163.5, 146, -52.5);
        var upper = new Site(-188, 185, -31, SiteKind.PLAIN);
        var sameLevel = new Site(-133, 146, 10, SiteKind.PLAIN);
        assertTrue(IslandTransit.landingCost(sameLevel, furnace) < IslandTransit.landingCost(upper, furnace));
    }

    @Test void plansVerticalTripsFromTheStationEvenWhenHorizontalAimIsZero() {
        var offset = new Vector3d(-25, 197, 116);
        assertEquals(IslandTransit.Direction.UP, IslandTransit.botDirection(offset, false));
        assertEquals(IslandTransit.Direction.ARENA, IslandTransit.botDirection(offset, true));
        assertEquals(IslandTransit.Direction.DOWN, IslandTransit.botDirection(new Vector3d(0, -40, 0), false));
        assertEquals(IslandTransit.Direction.AHEAD, IslandTransit.botDirection(new Vector3d(-164, 74, -53), false));
    }
}
