package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;

class PotionLootTest {
    private static PotionLoot loot(String json) {
        return PotionLoot.CODEC.decode(BsonDocument.parse(json), new ExtraInfo());
    }

    @Test void oldWorldKeepsItsSharedRollAcrossSaveAndReload() {
        var original = loot("{AdvancedMaterialChance:0.12}");
        var saved = PotionLoot.CODEC.encode(original, new ExtraInfo()).asDocument();
        assertFalse(saved.containsKey("MediumLeatherChance"));
        var restored = PotionLoot.CODEC.decode(saved, new ExtraInfo());
        assertTrue(restored.valid());
        assertTrue(restored.maySupply(PotionLoot.MEDIUM_LEATHER));
        assertEquals(.02, PotionLoot.legacyLeatherChance(.12), 1e-10);
        assertFalse(loot("{}").maySupply(PotionLoot.MEDIUM_LEATHER));
    }

    @Test void independentRollIsValidatedAndVisibleToBotPlanning() {
        assertFalse(loot("{MediumLeatherChance:-0.1}").valid());
        assertFalse(loot("{MediumLeatherChance:1.1}").valid());
        var disabled = loot("{AdvancedMaterialChance:1.0, MediumLeatherChance:0.0}");
        assertFalse(disabled.maySupply(PotionLoot.MEDIUM_LEATHER));
        var always = loot("{MediumLeatherChance:1.0}");
        assertFalse(always.maySupplyOtherAdvancedMaterials());
        assertTrue(always.maySupply(PotionLoot.MEDIUM_LEATHER));
        assertFalse(always.maySupply("Ingredient_Leather_Heavy"));
    }

    @Test void changingLeatherPreservesOtherDropRatesAndAwardsAtMostOneStack() {
        var config = loot("{AdvancedMaterialChance:0.12, MediumLeatherChance:0.15}");
        var random = new Random(437);
        var counts = new HashMap<String, Integer>();
        var drops = new ArrayList<String>();
        for (int i = 0; i < 100_000; i++) {
            drops.clear();
            config.drawMaterials(random, drops::add);
            boolean leather = false;
            for (var id : drops) {
                if (id.equals(PotionLoot.MEDIUM_LEATHER)) {
                    assertFalse(leather);
                    leather = true;
                }
                counts.merge(id, 1, Integer::sum);
            }
        }
        assertEquals(6, counts.size());
        assertEquals(15_000, counts.remove(PotionLoot.MEDIUM_LEATHER), 500);
        for (int count : counts.values()) assertEquals(2_000, count, 200);
    }

    @Test void lateWeaponLootDependsOnEachIngredientInsteadOfTheTotalStock() {
        var config = loot("{AdvancedMaterialChance:0.12, MediumLeatherChance:0.15}");
        String cloth = "Ingredient_Fabric_Scrap_Cindercloth";
        assertTrue(BotEquipment.needsLateWeaponLoot(30, config, id -> id.equals(cloth) ? 0 : 30));
        assertFalse(BotEquipment.needsLateWeaponLoot(20, config, id -> 0));
        assertFalse(BotEquipment.needsLateWeaponLoot(40, config, id -> 0));
        assertFalse(BotEquipment.needsLateWeaponLoot(30, loot("{MediumLeatherChance:0.15}"), id -> 0));
        assertFalse(BotEquipment.needsLateWeaponLoot(30, config, id -> 3));
        assertFalse(BotEquipment.needsLateWeaponLoot(35, config, id -> id.endsWith("Shadoweave") ? 0 : 3));
    }
}
