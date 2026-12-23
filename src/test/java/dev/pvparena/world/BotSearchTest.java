package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;

class BotSearchTest {
    private static final Site START = new Site(0, 12, 0, SiteKind.PLAIN);

    @Test void lookForTheLastUnitsWithoutDivertingFromAnObjective() {
        var free = new BotEquipment.Detour(null, 999);
        assertTrue(BotEquipment.nearBatch(9, 8, free));
        assertTrue(BotEquipment.nearBatch(9, 7, free));
        assertFalse(BotEquipment.nearBatch(9, 6, free));
        assertFalse(BotEquipment.nearBatch(9, 9, free));
        assertFalse(BotEquipment.nearBatch(2, 0, free));
        assertFalse(BotEquipment.nearBatch(9, 8, new BotEquipment.Detour(new Vector3d(), 999)));
    }

    @Test void rememberedOreAtAChunkEdgeMustBeOnTheSameFloorAndReachable() {
        var memory = new BotMemory();
        var origin = new Vector3d(4.5, 142, 27.5);
        var desired = new Vector3d(2.5, 141.5, 33.5);
        memory.remember(BotMemory.Kind.ORE, new Vector3d(5, 142, 27), 2, 1);
        memory.remember(BotMemory.Kind.ORE, new Vector3d(4.5, 137, 27.5), 1, 1);
        memory.remember(BotMemory.Kind.ORE, new Vector3d(4.5, 142, 47.5), 1, 1);
        memory.remember(BotMemory.Kind.ORE, desired, 1, 1);
        assertEquals(desired, memory.nearbyVein(origin, 5, s -> s.block() == 1).point());
        memory.survey(desired, 6, false);
        assertNull(memory.nearbyVein(origin, 7, s -> s.block() == 1));
        assertNotNull(memory.nearbyVein(origin, 42, s -> s.block() == 1));
        assertNull(memory.nearbyVein(origin, 601, s -> true));
    }

    @Test void minerKeepsOneStepOutOfTheIronVein() {
        // Seed 1797174526655. The vein goes from y=261 to 259 below a cave floor at 262.
        Predicate<Site> ledge = s -> s.x() == -106 && s.y() == 262 && s.z() == -236;
        assertTrue(BotSearch.miningExit(-107, 261, -236, 262, ledge));
        assertFalse(BotSearch.miningExit(-107, 260, -236, 261, ledge));
        assertFalse(BotSearch.miningExit(-107, 260, -236, 262, s -> true));
        assertFalse(BotSearch.miningExit(-107, 261, -236, 262, s -> s.x() == -106 && s.z() == -235));
    }

    @Test void aSteppedVeinCanStillBeWorkedFromTheSide() {
        for (int y = 40; y > 36; y--) {
            var step = new Site(y + 1, y + 1, -5, SiteKind.PLAIN);
            assertTrue(BotSearch.miningExit(y, y, -5, y + 1, step::equals));
        }
    }

    @Test void shallowVeinAllowsOneFlatStepButCannotUseTheRemovedOreAsTheRim() {
        var ore = new Site(3, 142, 32, SiteKind.PLAIN);
        var flat = new Site(4, 141, 32, SiteKind.PLAIN);
        var rim = new Site(5, 142, 32, SiteKind.PLAIN);
        assertTrue(BotSearch.miningExit(3, 141, 32, 142, List.of(flat, rim)::contains));
        assertFalse(BotSearch.miningExit(3, 141, 32, 142, List.of(ore, flat)::contains));
        assertFalse(BotSearch.miningExit(3, 141, 32, 142, List.of(ore, rim)::contains));
    }

    @Test void doNotTargetTheCeilingOfTheFloorBelowFromAbove() {
        assertFalse(BotSearch.candidateOre(140, 141, 0));
        assertTrue(BotSearch.candidateOre(141, 142, 795));
        assertTrue(BotSearch.candidateOre(140, 138, 0));
        assertTrue(BotSearch.candidateOre(140, 141, -1));
    }

    @Test void sideRoomsFollowOpenCorridorsOnThisFloorEvenAtNegativeCoordinates() {
        var interior = new IslandInterior.Layout(43, false, 3, 2, 7, 65, 14, 1, 1, List.of(), .35);
        var sites = new ArrayList<Site>();
        IslandWorldGenerator.addSideRooms(sites, interior, -30, 75, 45, -43, -3, 45, 18);
        assertTrue(sites.contains(new Site(-58, 72, 45, SiteKind.INTERIOR)));
        assertTrue(sites.contains(new Site(-30, 72, 45, SiteKind.INTERIOR)));
        for (var room : sites) {
            assertEquals(72, room.y());
            assertTrue(interior.open((room.x() + 30 - 14) / 2, -3, (room.z() - 45) / 2, 18));
        }
        sites.clear();
        IslandWorldGenerator.addSideRooms(sites, interior, -30, 75, 45, -43, -4, 45, 18);
        assertTrue(sites.isEmpty());
    }

    @Test void repeatedFailedSearchesBackOffUntilTheBotActuallyGetsThere() {
        var memory = new BotMemory();
        var point = new Vector3d(12, 50, -30);
        memory.survey(point, 0, false);
        memory.survey(point, 10, false);
        assertFalse(memory.blocked(point, 35));
        memory.survey(new Vector3d(point).add(1, 0, 0), 35, false);
        assertTrue(memory.blocked(point, 104));
        assertFalse(memory.blocked(point, 105));
        memory.survey(point, 105, false);
        assertTrue(memory.blocked(point, 244));
        memory.survey(new Vector3d(point).add(0, 5, 0), 244, true);
        assertTrue(memory.blocked(point, 244));
        memory.survey(new Vector3d(point).add(2, 0, 0), 244, true);
        assertFalse(memory.blocked(point, 244));
        memory.survey(point, 245, false);
        assertFalse(memory.blocked(point, 280));
    }

    @Test void mazeExitIsAtGroundLevelAndCaveExitIsAboveTheLadder() {
        var maze = new IslandWorldGenerator.Shaft(-134, 26, 82, 73, 78, 73);
        assertFalse(maze.needsExit(73));
        assertTrue(maze.needsExit(78));
        var cave = new IslandWorldGenerator.Shaft(2, 2, 71, 58);
        assertFalse(cave.needsExit(72));
        assertTrue(cave.needsExit(68));
        assertFalse(cave.needsExit(50));
    }

    @Test void stackedIslandsAreNotAdditionalFloorsOfTheSameLadder() {
        var cave = new IslandWorldGenerator.Shaft(5, 30, 145, 132);
        assertEquals(146, BotLadder.destinationFloor(cave, new Vector3d(2, 92, 28)));
        assertEquals(146, BotLadder.destinationFloor(cave, new Vector3d(-50, 132, 28)));
        assertEquals(132, BotLadder.destinationFloor(cave, new Vector3d(2, 131, 28)));
        assertEquals(137, BotLadder.destinationFloor(cave, new Vector3d(2, 137, 28)));
        var maze = new IslandWorldGenerator.Shaft(-134, 26, 82, 73, 78, 73);
        assertEquals(73, BotLadder.destinationFloor(maze, new Vector3d(-130, 120, 21)));
        assertEquals(78, BotLadder.destinationFloor(maze, new Vector3d(-130, 78, 21)));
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

    @Test void unloadingAMissingPadDoesNotMakeItAValidDepartureAgain() {
        var routes = new BotWorkshopRoutes();
        var source = new Site(-8, 185, 328, SiteKind.PLAIN);
        assertFalse(routes.sourceAvailable(source, -1, 80, false, 0));
        assertTrue(routes.sourceAvailable(source, -1, 80, true, 1));
        assertFalse(routes.sourceAvailable(source, 14, 80, true, 10));
        assertFalse(routes.sourceAvailable(source, -1, 80, true, 189));
        assertTrue(new BotWorkshopRoutes().sourceAvailable(source, -1, 80, true, 15));
        assertTrue(routes.sourceAvailable(source, -1, 80, true, 190));
        assertFalse(routes.sourceAvailable(source, 0, 80, true, 191));
        assertTrue(routes.sourceAvailable(source, 80, 80, false, 192));
        assertFalse(routes.missing(source, 193));
    }

    @Test void learnsOnlyAfterObservingTheActualLandingAndFinishingTheWalk() {
        var memory = new BotWorkshopRoutes();
        var closed = new Site(60, 30, 0, SiteKind.PLAIN);
        var fallback = new Site(62, 30, 5, SiteKind.PLAIN);
        var site = new Arena(80, 29, 5, 5);
        var goal = new Vector3d(80.5, 30, 5.5);
        var trip = new IslandTransit.BotTrip(START, List.of(closed, fallback), null, goal, site, 0);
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
        var trip = new IslandTransit.BotTrip(START, List.of(pad), null, goal, site, 0);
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

    @Test void afterSmeltingCompareTheFinalBenchFromTheFurnace() {
        var furnace = new Vector3d(6.5, 185, 317.5);
        var original = new Arena(-21, 145, -32, 7);
        var underfoot = new Arena(-40, 145, 316, 7);
        var sameLevel = new Arena(-139, 184, 244, 7);
        assertTrue(BotEquipment.finishingCost(furnace, sameLevel) < BotEquipment.finishingCost(furnace, underfoot));
        assertTrue(BotEquipment.finishingCost(furnace, underfoot) < BotEquipment.finishingCost(furnace, original));
        assertEquals(0, BotEquipment.finishingCost(furnace, new Arena(6, 184, 317, 7)));
    }

    @Test void prefersAStationOnTheWorkshopLevelToAnOverlappingIsland() {
        var furnace = new Vector3d(-163.5, 146, -52.5);
        var upper = new Site(-188, 185, -31, SiteKind.PLAIN);
        var sameLevel = new Site(-133, 146, 10, SiteKind.PLAIN);
        assertTrue(IslandTransit.landingCost(sameLevel, furnace) < IslandTransit.landingCost(upper, furnace));
    }

    @Test void aSlightlyFartherCrystalAvoidsTwoLongCrossingsToTheFurnace() {
        int seed = (int) 1797174526656L;
        var terrain = new IslandScatter(112, .8, 5, 100, 65, 265, 5, 40, 7, 0, true, .78);
        var furnace = new Vector3d(370.5, 71, 50.5);
        var otherIsland = new Site(447, 69, 104, SiteKind.PLAIN);
        var sameIsland = new Site(464, 71, -11, SiteKind.PLAIN);
        double nearer = IslandTransit.landingCost(otherIsland, furnace);
        double farther = IslandTransit.landingCost(sameIsland, furnace);
        assertTrue(nearer < farther);
        assertEquals(0, IslandWorldGenerator.bridgeDetour(terrain, seed, true, sameIsland, furnace));
        assertTrue(nearer + IslandWorldGenerator.bridgeDetour(terrain, seed, true, otherIsland, furnace) > farther);
        assertEquals(0, IslandWorldGenerator.bridgeDetour(null, seed, true, otherIsland, furnace));
    }

    @Test void reachingTheCenterOfAMergedIslandAdvancesTheRoute() {
        int seed = (int) 1797174526685L;
        var terrain = new IslandScatter(112, .8, 5, 100, 65, 265, 5, 40, 7, 0, true, .78);
        var center = new Vector3d(-59.5, 185, 375.5);
        var neighbor = new Vector3d(-96.5, 185, 386.5);
        var furnace = new Vector3d(7.5, 185, 313.5);
        var a = IslandWorldGenerator.closestPlot(terrain, seed, center);
        var b = IslandWorldGenerator.closestPlot(terrain, seed, neighbor);
        assertEquals(-60, a.x());
        assertEquals(-97, b.x());
        assertEquals(a, IslandWorldGenerator.closestPlot(terrain, seed, furnace));
        assertTrue(IslandWorldGenerator.sharedGround(terrain, seed, b, neighbor, a, furnace));
        var above = new IslandScatter.Spot(-97, 225, 386, 3, 80, 0);
        assertFalse(IslandWorldGenerator.sharedGround(terrain, seed, above, neighbor, a, furnace));
    }

    @Test void plansVerticalTripsFromTheStationEvenWhenHorizontalAimIsZero() {
        var offset = new Vector3d(-25, 197, 116);
        assertEquals(IslandTransit.Direction.UP, IslandTransit.botDirection(offset, false));
        assertEquals(IslandTransit.Direction.ARENA, IslandTransit.botDirection(offset, true));
        assertEquals(IslandTransit.Direction.DOWN, IslandTransit.botDirection(new Vector3d(0, -40, 0), false));
        assertEquals(IslandTransit.Direction.AHEAD, IslandTransit.botDirection(new Vector3d(-164, 74, -53), false));
    }
}
