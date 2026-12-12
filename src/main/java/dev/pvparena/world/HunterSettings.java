package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

public final class HunterSettings {
    public static final double COMBAT_SPEED_CHANCE = 1;
    public static final int HEALTH_MIN = 70, HEALTH_MAX = 100;
    public static final int MELEE_MIN = 16, MELEE_MAX = 23;
    public static final int RANGED_MIN = 12, RANGED_MAX = 18;
    public static final int ARMOR_MIN = 0, ARMOR_MAX = 2;
    public static final double DAGGER_CHANCE = .5, SHIELD_CHANCE = .35;
    public static final String SWORDS = "Weapon_Sword_Crude,Weapon_Sword_Copper,Weapon_Sword_Iron";
    public static final String DAGGERS = "Weapon_Daggers_Crude,Weapon_Daggers_Copper,Weapon_Daggers_Iron";
    public static final String BOWS = "Weapon_Shortbow_Crude,Weapon_Shortbow_Copper,Weapon_Shortbow_Iron";
    public static final String SHIELDS = "Weapon_Shield_Copper,Weapon_Shield_Iron";
    public static final String ARMOR = "Armor_Copper_Head,Armor_Copper_Chest,Armor_Copper_Hands,Armor_Copper_Legs,"
        + "Armor_Iron_Head,Armor_Iron_Chest,Armor_Iron_Hands,Armor_Iron_Legs";

    public static final BuilderCodec<HunterSettings> CODEC = BuilderCodec.builder(HunterSettings.class, HunterSettings::new)
        .append(new KeyedCodec<>("MinHealth", Codec.INTEGER), (s, v) -> s.minHealth = v, s -> s.minHealth).add()
        .append(new KeyedCodec<>("MaxHealth", Codec.INTEGER), (s, v) -> s.maxHealth = v, s -> s.maxHealth).add()
        .append(new KeyedCodec<>("MinMeleeDamage", Codec.INTEGER), (s, v) -> s.minMelee = v, s -> s.minMelee).add()
        .append(new KeyedCodec<>("MaxMeleeDamage", Codec.INTEGER), (s, v) -> s.maxMelee = v, s -> s.maxMelee).add()
        .append(new KeyedCodec<>("MinRangedDamage", Codec.INTEGER), (s, v) -> s.minRanged = v, s -> s.minRanged).add()
        .append(new KeyedCodec<>("MaxRangedDamage", Codec.INTEGER), (s, v) -> s.maxRanged = v, s -> s.maxRanged).add()
        .append(new KeyedCodec<>("MinArmorPieces", Codec.INTEGER), (s, v) -> s.minArmor = v, s -> s.minArmor).add()
        .append(new KeyedCodec<>("MaxArmorPieces", Codec.INTEGER), (s, v) -> s.maxArmor = v, s -> s.maxArmor).add()
        .append(new KeyedCodec<>("DaggerChance", Codec.DOUBLE), (s, v) -> s.daggerChance = v, s -> s.daggerChance).add()
        .append(new KeyedCodec<>("ShieldChance", Codec.DOUBLE), (s, v) -> s.shieldChance = v, s -> s.shieldChance).add()
        .append(new KeyedCodec<>("CombatSpeedChance", Codec.DOUBLE), (s, v) -> s.combatSpeedChance = v, s -> s.combatSpeedChance).add()
        .append(new KeyedCodec<>("MinCombatSpeedPercent", Codec.INTEGER), (s, v) -> s.minCombatSpeedPercent = v, s -> s.minCombatSpeedPercent).add()
        .append(new KeyedCodec<>("MaxCombatSpeedPercent", Codec.INTEGER), (s, v) -> s.maxCombatSpeedPercent = v, s -> s.maxCombatSpeedPercent).add()
        .append(new KeyedCodec<>("Swords", Codec.STRING), (s, v) -> s.swords = v, s -> s.swords).add()
        .append(new KeyedCodec<>("Daggers", Codec.STRING), (s, v) -> s.daggers = v, s -> s.daggers).add()
        .append(new KeyedCodec<>("Bows", Codec.STRING), (s, v) -> s.bows = v, s -> s.bows).add()
        .append(new KeyedCodec<>("Shields", Codec.STRING), (s, v) -> s.shields = v, s -> s.shields).add()
        .append(new KeyedCodec<>("Armor", Codec.STRING), (s, v) -> s.armor = v, s -> s.armor).add()
        .build();

    private int minHealth = HEALTH_MIN, maxHealth = HEALTH_MAX;
    private int minMelee = MELEE_MIN, maxMelee = MELEE_MAX;
    private int minRanged = RANGED_MIN, maxRanged = RANGED_MAX;
    private int minArmor = ARMOR_MIN, maxArmor = ARMOR_MAX;
    private double daggerChance = DAGGER_CHANCE, shieldChance = SHIELD_CHANCE;
    private double combatSpeedChance = COMBAT_SPEED_CHANCE;
    private int minCombatSpeedPercent, maxCombatSpeedPercent;
    private String swords = SWORDS, daggers = DAGGERS, bows = BOWS, shields = SHIELDS, armor = ARMOR;

    record Kit(int health, int meleeDamage, int rangedDamage, String melee, String bow, String shield,
               List<String> armor, int combatSpeedPercent) {}

    record Rules(int minHealth, int maxHealth, int minMelee, int maxMelee, int minRanged, int maxRanged,
                 int minArmor, int maxArmor, double daggerChance, double shieldChance, List<String> swords,
                 List<String> daggers, List<String> bows, List<String> shields, List<List<String>> armor,
                 double combatSpeedChance, int minCombatSpeedPercent, int maxCombatSpeedPercent) {
        Kit roll(RandomGenerator random) {
            var melee = random.nextDouble() < daggerChance ? daggers : swords;
            var shield = random.nextDouble() < shieldChance ? pick(random, shields) : "";
            var slots = new ArrayList<>(armor);
            var worn = new ArrayList<String>();
            int pieces = random.nextInt(minArmor, maxArmor + 1);
            for (int i = 0; i < pieces; i++) {
                worn.add(pick(random, slots.remove(random.nextInt(slots.size()))));
            }
            return new Kit(random.nextInt(minHealth, maxHealth + 1), random.nextInt(minMelee, maxMelee + 1),
                random.nextInt(minRanged, maxRanged + 1), pick(random, melee), pick(random, bows), shield, worn,
                random.nextDouble() < combatSpeedChance ? random.nextInt(minCombatSpeedPercent, maxCombatSpeedPercent + 1) : 0);
        }

        private static String pick(RandomGenerator random, List<String> choices) {
            return choices.get(random.nextInt(choices.size()));
        }
    }

    Rules resolve() throws WorldGenLoadException {
        range("vida base", minHealth, maxHealth, 1, 10000);
        range("dano corpo a corpo", minMelee, maxMelee, 0, 1000);
        range("dano de arco", minRanged, maxRanged, 0, 1000);
        range("peças de armadura", minArmor, maxArmor, 0, ItemArmorSlot.VALUES.length);
        if (!(daggerChance >= 0 && daggerChance <= 1 && shieldChance >= 0 && shieldChance <= 1)) {
            throw new WorldGenLoadException("Caçadores aceitam chances de adagas e escudo entre 0 e 1.");
        }

        range("cadência de combate (%)", minCombatSpeedPercent, maxCombatSpeedPercent,
            CombatCadence.MIN_PERCENT, CombatCadence.MAX_PERCENT);
        if (!(combatSpeedChance >= 0 && combatSpeedChance <= 1)) {
            throw new WorldGenLoadException("A chance de cadência alterada dos caçadores deve estar entre 0 e 1.");
        }

        var armorIds = ids(armor, "armadura", HunterSettings::armor, maxArmor > 0);
        var armorBySlot = new EnumMap<ItemArmorSlot, List<String>>(ItemArmorSlot.class);
        for (String id : armorIds) {
            var slot = Item.getAssetMap().getAsset(id).getArmor().getArmorSlot();
            armorBySlot.computeIfAbsent(slot, unused -> new ArrayList<>()).add(id);
        }
        if (maxArmor > armorBySlot.size()) {
            throw new WorldGenLoadException("A lista de armadura dos caçadores precisa cobrir as posições usadas pelo máximo de peças.");
        }
        return new Rules(minHealth, maxHealth, minMelee, maxMelee, minRanged, maxRanged, minArmor, maxArmor,
            daggerChance, shieldChance, ids(swords, "espadas", HunterSettings::sword, daggerChance < 1),
            ids(daggers, "adagas", HunterSettings::dagger, daggerChance > 0),
            ids(bows, "arcos curtos", HunterSettings::bow, true), ids(shields, "escudos", HunterSettings::shield, shieldChance > 0),
            armorBySlot.values().stream().map(List::copyOf).toList(), combatSpeedChance, minCombatSpeedPercent, maxCombatSpeedPercent);
    }

    private static void range(String label, int min, int max, int lower, int upper) throws WorldGenLoadException {
        if (min < lower || max < min || max > upper) {
            throw new WorldGenLoadException("Caçadores aceitam " + label + " de " + lower + " a " + upper + ", com mínimo até o máximo.");
        }
    }

    private static List<String> ids(String value, String label, Predicate<Item> accepts, boolean required) throws WorldGenLoadException {
        var ids = Arrays.stream(value.split(",")).map(String::strip).filter(id -> !id.isEmpty()).distinct().toList();
        if (ids.isEmpty() && required) throw new WorldGenLoadException("Informe pelo menos um item na lista de " + label + " dos caçadores.");
        for (String id : ids) {
            var item = Item.getAssetMap().getAsset(id);
            if (item == null || !accepts.test(item)) throw new WorldGenLoadException("Item inválido na lista de " + label + " dos caçadores: " + id);
        }
        return ids;
    }

    public static boolean sword(Item item) { return item.getId().startsWith("Weapon_Sword_"); }
    public static boolean dagger(Item item) { return item.getId().startsWith("Weapon_Daggers_"); }
    public static boolean bow(Item item) { return BotEquipment.isBow(item.getId()); }
    public static boolean shield(Item item) { return item.getId().startsWith("Weapon_Shield_"); }
    public static boolean armor(Item item) { return item.getArmor() != null && item.getArmor().getArmorSlot() != null; }
}
