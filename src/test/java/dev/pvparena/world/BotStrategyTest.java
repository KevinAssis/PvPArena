package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;

import dev.pvparena.persistencia.MatchExtras;
import dev.pvparena.state.ArenaRace.Kind;

/** Deterministic decisions, independent of NPC movement, assets and random damage rolls. */
class BotStrategyTest {
    @Test void reachableCrystalKeepsDistantObjectivesInPlay() {
        assertTrue(BotStrategy.objective(Kind.RELAY, -40, 3, false, false, 340, 7) == BotStrategy.Plan.FREE);
        var relay = BotStrategy.crystalObjective(Kind.RELAY, 80, 3, 30, 3, 60);
        assertTrue(relay.stayOnCourse());
        assertFalse(relay.hold());
        assertEquals(47, relay.spareSeconds());
        var hold = BotStrategy.crystalObjective(Kind.HOLD, 30, 3, 15, 3, 60);
        assertTrue(hold.hold());
        assertTrue(hold.stayOnCourse());
        assertEquals(2, hold.spareSeconds());
    }

    @Test void respectsStationLockAndFinalWalkEvenAfterAFastTrip() {
        assertEquals(BotStrategy.Plan.FREE, BotStrategy.crystalObjective(Kind.HOLD, 22, 3, 30, 1, 0));
        assertEquals(BotStrategy.Plan.FREE, BotStrategy.crystalObjective(Kind.RELAY, 30, 3, 15, 3, 63));
        assertEquals(BotStrategy.Plan.FREE, BotStrategy.crystalObjective(Kind.HOLD, 30, 0, 15, 3, 3));
        assertEquals(BotStrategy.Plan.FREE, BotStrategy.crystalObjective(Kind.RACE, 80, 3, 15, 3, 20));
    }

    @Test void earlyArrivalMattersForHoldAndRelayWhileRunnersCanPrepare() {
        for (var mode : new Kind[]{Kind.HOLD, Kind.RELAY}) {
            var approach = BotStrategy.objective(mode, 80, 3, false, false, 48.45, 7);
            assertTrue(approach.stayOnCourse());
            assertTrue(approach.allowsRearm(mode == Kind.RELAY, false));
            assertFalse(BotStrategy.objective(mode, 80, 3, false, false, 150, 7).stayOnCourse());
        }
        assertFalse(BotStrategy.objective(Kind.RACE, 80, 3, false, false, 48.45, 7).stayOnCourse());
    }

    @Test void flankApproachesFromOppositeSidesAndLeavesExistingCrossfireAlone() {
        var ally = new Vector3d(5, 121, 0);
        var enemy = new Vector3d(0, 121, 0);
        var from = new Vector3d(8, 121, 0);
        var left = BotStrategy.flank(from, ally, enemy, 1);
        var right = BotStrategy.flank(from, ally, enemy, -1);
        assertTrue(left.z > 0 && right.z < 0);
        assertTrue(left.distance(enemy) <= 2.65 && right.distance(enemy) <= 2.65);
        assertNull(BotStrategy.flank(new Vector3d(-5, 121, 0), ally, enemy, 1));
        assertNull(BotStrategy.flank(new Vector3d(2, 121, 0), ally, enemy, 1));
        assertNull(BotStrategy.flank(new Vector3d(5, 126, 0), ally, enemy, 1));
        assertNull(BotStrategy.flank(from, enemy, enemy, 1));
    }

    @Test void reconcileOnlyAnObservedDoubleManaCharge() {
        assertEquals(45, BotRunes.duplicateDebit(100, 10, 45));
        assertEquals(40, BotRunes.duplicateDebit(100, 20, 40));
        assertEquals(44, BotRunes.duplicateDebit(100, 11, 45));
        assertEquals(15, BotRunes.duplicateDebit(60, 0, 45));
        assertEquals(0, BotRunes.duplicateDebit(100, 55, 45));
        assertEquals(0, BotRunes.duplicateDebit(100, 42, 45));
        assertEquals(0, BotRunes.duplicateDebit(100, 100, 45));
        assertEquals(0, BotRunes.duplicateDebit(35, 0, 45));
    }

    @Test void runeSelectionRespectsCombatRangeAndRisk() {
        assertTrue(BotRunes.worthCasting(BotRunes.ENRAGE, .9, 100, true));
        assertFalse(BotRunes.worthCasting(BotRunes.ENRAGE, .25, 4, false));
        assertFalse(BotRunes.worthCasting(BotRunes.ENRAGE, 1, 100, false));
        assertTrue(BotRunes.worthCasting(BotRunes.POISON, .4, 25, false));
        assertFalse(BotRunes.worthCasting(BotRunes.POISON, 1, 25, true));
        assertFalse(BotRunes.worthCasting(BotRunes.POISON, 1, 49, false));
        assertFalse(BotRunes.worthCasting(BotRunes.SHARD, 1, 1, false));
    }

    @Test void focusNearbyWoundedRivalsAndCarriers() {
        double healthy = BotStrategy.focusBonus(1, 6, false);
        assertTrue(BotStrategy.focusBonus(.25, 6, false) > healthy);
        assertTrue(BotStrategy.focusBonus(1, 6, true) > healthy);
        assertEquals(0, BotStrategy.focusBonus(.25, 19, true));
    }

    @Test void defendersShareTheScoringZone() {
        var center = new Vector3d(14.5, 121, 16.5);
        for (int count = 1; count <= 16; count++) {
            var posts = new java.util.HashSet<Vector3d>();
            for (int slot = 0; slot < count; slot++) {
                var post = BotStrategy.guardPost(center, 12, slot, count);
                assertTrue(posts.add(post));
                assertTrue(post.distance(center) < 12);
                assertEquals(slot == 0, post.equals(center));
            }
        }
    }

    @Test void relayProtectsTheTeamsRemainingDeliveryTime() {
        var early = BotStrategy.objective(Kind.RELAY, 15, 5, false, false, 5, 12);
        assertTrue(early.allowsEscort("BEST"));
        assertFalse(early.allowsEscort("SUM"));
        assertFalse(early.allowsEscort("INDIVIDUAL"));
        assertFalse(early.allowsInterception(false));
        assertTrue(early.allowsInterception(true));
        var late = BotStrategy.objective(Kind.RELAY, 1, 5, false, false, 5, 12);
        assertFalse(late.allowsEscort("BEST"));
        assertFalse(late.allowsInterception(true));
        assertFalse(BotStrategy.Plan.FREE.allowsEscort("BEST"));
    }

    @Test void escortLeavesRoomForDelivery() {
        var center = new Vector3d(14.5, 121, 16.5);
        var carrier = new Vector3d(22.5, 121, 16.5);
        var post = BotStrategy.escortPost(carrier, center);
        assertTrue(post.distance(center) < carrier.distance(center));
        assertTrue(Math.abs(post.z - carrier.z) > 1.5);
        assertNull(BotStrategy.escortPost(center, center));
        assertNull(BotStrategy.escortPost(new Vector3d(center).add(1, 0, 0), center));
    }

    @Test void helpPrioritizesDangerAndKeepsSimilarAssignments() {
        double escort = BotStrategy.supportValue(true, false, 1, 3, true);
        double rescue = BotStrategy.supportValue(false, true, 1, 8, false);
        assertTrue(rescue > escort);
        assertTrue(BotStrategy.supportValue(false, true, .1, 12, false) > rescue);
        assertTrue(BotStrategy.supportValue(true, true, 1, 14, false) > rescue);
        assertTrue(BotStrategy.supportValue(false, true, 1, 9, true) > rescue);
        assertEquals(0, BotStrategy.supportValue(false, false, .1, 2, true));
    }

    @Test void configuration() {
        var extras = MatchExtras.CODEC.decode(new BsonDocument(), new ExtraInfo());
        assertFalse(extras.botCombatLog());
        for (int previous = 0; previous <= 2; previous++) {
            var saved = BsonDocument.parse("{BotStrategy:%d,HunterStrategy:%d,BotCombatLog:true}".formatted(previous, previous));
            var legacy = MatchExtras.CODEC.decode(saved, new ExtraInfo());
            assertTrue(legacy.botCombatLog());
            var current = MatchExtras.CODEC.encode(legacy, new ExtraInfo()).asDocument();
            assertFalse(current.containsKey("BotStrategy"));
            assertFalse(current.containsKey("HunterStrategy"));
            assertEquals(3, legacy.botDifficulty());
            assertEquals(0, legacy.botDamagePercent());
        }
        assertEquals(50, extras.botAttackBias());
        extras.botDifficulty(10);
        extras.guardians(false);
        extras.hunts(false);
        extras.validate();
        extras.botAttackBias(101);
        assertThrows(IllegalArgumentException.class, extras::validate);
        extras.botAttackBias(50);
        extras.botDifficulty(11);
        assertThrows(IllegalArgumentException.class, extras::validate);
    }

    @Test void attackBiasShiftsRiskWithoutChangingTheDefaultThreshold() {
        var own = new BotCombat.Profile(20, 1, 1);
        var rival = new BotCombat.Profile(32, 1, 1);
        assertTrue(own.outmatchedBy(rival, 50, 0, 100));
        assertTrue(own.outmatchedBy(rival, 50, 25, 0));
        assertFalse(own.outmatchedBy(rival, 50, 50, 0));
        assertTrue(own.outmatchedBy(rival, 0, 50, 0));
        assertFalse(own.outmatchedBy(rival, 0, 50, 10));
        assertFalse(own.outmatchedBy(rival, 0, 100, 0));
    }

    @Test void supplyBudget() {
        var budget = new BotEquipment.Detour(new Vector3d(30, 0, 0), 22);
        var start = new Vector3d();
        assertTrue(budget.allows(start, new Vector3d(10, 0, 0), 3));
        assertTrue(!budget.allows(start, new Vector3d(-5, 0, 0), 3));
        assertTrue(!budget.allows(start, new Vector3d(10, 0, 0), 5));
    }

    @Test void standings() {
        var tied = BotStrategy.standing(10, 10, 10, 1);
        assertTrue(!tied.winsWith(1) && tied.winsWith(2), "Margem sobre o segundo colocado");
        var mean = BotStrategy.standing(9, 8, 10, 3);
        assertTrue(!mean.winsWith(2) && mean.winsWith(3), "Média de três integrantes");
        assertTrue(!BotStrategy.standing(3, 1, 10, 1).winsWith(3), "Meta mínima de vitória");
    }

    @Test void arena() {
        assertTrue(!BotStrategy.objective(Kind.RACE, 35, 3, false, false, 20, 8).stayOnCourse(), "Coleta antes da corrida");
        assertTrue(BotStrategy.objective(Kind.RACE, 11, 3, true, false, 20, 8).stayOnCourse(), "Corrida decisiva");
        assertTrue(BotStrategy.objective(Kind.RACE, -20, 2, false, false, 180, 8).stayOnCourse(), "Corrida por proximidade");
        assertTrue(BotStrategy.objective(Kind.RELAY, 60, 2, false, true, 6, 8).stayOnCourse(), "Entregar artefato");
        assertTrue(BotStrategy.objective(Kind.RELAY, -20, 2, false, false, 180, 8) == BotStrategy.Plan.FREE,
            "Evitar viagem impossível");
        assertTrue(BotStrategy.objective(Kind.HOLD, 60, 2, false, false, 6, 8).stayOnCourse(), "Defender domínio");
    }

    @Test void rearmBeforePickup() {
        var pickup = new BotStrategy.Plan(3, true, false, 19);
        assertTrue(pickup.allowsRearm(true, false));
        assertFalse(pickup.allowsRearm(false, false), "Não atrasar uma entrega");
        assertFalse(pickup.allowsRearm(true, true), "Preservar uma entrega decisiva");
        assertFalse(new BotStrategy.Plan(3, true, false, 11).allowsRearm(true, false));
    }

    @Test void contracts() {
        assertTrue(BotStrategy.huntValue(0, 100, 3, 1, false) > BotStrategy.huntValue(0, 100, 3, 3, false),
            "Concluir contrato");
        assertTrue(BotStrategy.huntValue(1, 10, 0, 2, false) > BotStrategy.huntValue(1, 100, 0, 2, false),
            "Preferir criatura ferida de mesmo valor");
    }

    @Test void duels() {
        double normal = BotStrategy.duelValue(.6, true, 1, 10, false, false, false, false);
        assertTrue(BotStrategy.duelValue(.6, true, 1, 10, false, true, false, true) > normal, "Apoiar aliado contra líder");
        assertTrue(BotStrategy.duelValue(.6, true, .7, 10, true, false, false, false) < normal, "Evitar perder pontos");
    }

    @Test void scheduleCombatChecks() {
        assertEquals(5.1, BotCombat.nextCheck(5, 5.35, 5.1, 2), "Reavaliar quando puder atacar");
        assertEquals(5.35, BotCombat.nextCheck(5, 5.35, 6, 2), "Preservar decisões mais próximas");
        assertEquals(5.12, BotCombat.nextCheck(5, 5.35, 4, 3), 1e-8, "Antecipar entrada no alcance");
        assertEquals(5.35, BotCombat.nextCheck(5, 5.35, 4, 12), "Evitar trabalho extra à distância");
    }

    @Test void archeryMovement() {
        var start = new Vector3d();
        assertNull(BotCombat.strafeDirection(start, new Vector3d(5, 0, 0), 1), "Distância curta");
        assertNull(BotCombat.strafeDirection(start, new Vector3d(18, 0, 0), 1), "Fora do alcance de esquiva");
        var near = new Vector3d(8, 0, 0);
        assertEquals(0, BotCombat.strafeDirection(start, near, 1).dot(near), 1e-8);
        var far = new Vector3d(0, 2, 15);
        var left = BotCombat.strafeDirection(start, far, 1);
        var right = BotCombat.strafeDirection(start, far, -1);
        assertTrue(left.z > 0 && right.z > 0 && left.x * right.x < 0);
        assertEquals(1, left.length(), 1e-8);
        assertEquals(0, left.y);
    }

    @Test void incomingAndFleeing() {
        var actor = new Vector3d();
        var near = new Vector3d(3, 0, 0);
        var far = new Vector3d(5, 0, 0);
        assertTrue(BotCombat.closingFast(actor, far, near, .4));
        assertFalse(BotCombat.closingFast(actor, near, far, .4));
        assertTrue(BotCombat.movingAway(actor, near, far, .4));
        assertFalse(BotCombat.movingAway(actor, far, near, .4));
        assertFalse(BotCombat.closingFast(actor, far, near, 0));
        assertFalse(BotCombat.movingAway(actor, near, far, 1.2));
    }

    @Test void guardDoesNotReplaceReadyAttack() {
        assertFalse(BotCombat.guardWindow(0));
        assertFalse(BotCombat.guardWindow(.1));
        assertTrue(BotCombat.guardWindow(.43));
        assertFalse(BotCombat.guardWindow(.9));
    }

    @Test void upgradeConsidersBenefitAndMiningTime() {
        double copper = BotEquipment.upgradeValue(5, 10, 0);
        double iron = BotEquipment.upgradeValue(5, 20, 0);
        assertTrue(iron > copper);
        assertTrue(copper > BotEquipment.upgradeValue(5, 20, 120));
        assertTrue(BotEquipment.upgradeValue(-1, 10, 0) > copper);
    }

    @Test void hunters() {
        assertTrue(IslandHunters.targetCost(3, 1, false, false) < IslandHunters.targetCost(9, .2, true, true),
            "Caçador se defende de ameaça imediata");
        assertTrue(IslandHunters.targetCost(9, .2, false, false) < IslandHunters.targetCost(8, 1, false, true),
            "Caçador troca para alvo ferido");
    }
}
