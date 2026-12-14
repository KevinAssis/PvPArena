package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

public final class PotionLoot {
    public static final double DEFAULT_CHANCE = .22;

    public enum Potion {
        SPEED("Speed", "Velocidade", "PvP_Potion_Speed", 55),
        HEALING("Healing", "Cura", "Potion_Health_Lesser", 13),
        RESISTANCE("Resistance", "Resistência física", "PvP_Potion_Resistance", 11),
        ANTIDOTE("Antidote", "Antídoto", "Potion_Antidote", 7),
        STAMINA("Stamina", "Vigor", "Potion_Stamina_Lesser", 6),
        SIGNATURE("Signature", "Energia de habilidade", "Potion_Signature_Small", 3),
        GREATER_HEALING("GreaterHealing", "Cura reforçada", "Potion_Health_Small", 3),
        GREATER_STAMINA("GreaterStamina", "Vigor reforçado", "Potion_Stamina_Small", 2);

        private final String key;
        private final String label;
        private final String item;
        private final int defaultWeight;

        Potion(String key, String label, String item, int defaultWeight) {
            this.key = key;
            this.label = label;
            this.item = item;
            this.defaultWeight = defaultWeight;
        }

        public String key() { return key; }
        public String label() { return label; }
        public int defaultWeight() { return defaultWeight; }
    }

    private static final List<String> RUNES = List.of(
        "Rune_ChainHook", "Rune_ChargedShot", "Rune_Enrage", "Rune_Fireball", "Rune_GroundSlam",
        "Rune_PoisonImbue", "Rune_WindStrike", "Rune_Aoe_Up", "Rune_Duration_Up", "Rune_Fork",
        "Rune_Quickening", "Rune_Rend", "Rune_Ricochet", "Rune_Thrift", "Rune_Wither");

    static final String MEDIUM_LEATHER = "Ingredient_Leather_Medium";
    private static final List<String> ADVANCED_MATERIALS = List.of("Ingredient_Leather_Heavy", MEDIUM_LEATHER,
        "Ingredient_Fabric_Scrap_Linen", "Ingredient_Fabric_Scrap_Shadoweave", "Ingredient_Fabric_Scrap_Cindercloth",
        "Ingredient_Sac_Venom");
    private static final Potion[] POTIONS = Potion.values();
    public static final BuilderCodec<PotionLoot> CODEC = codec();

    private double chance = DEFAULT_CHANCE;
    private double mazeTorchChance;
    private double starterTorchChance;
    private int torchCount = 4;
    private double hookshotChance;
    private double runeChance;
    private double runeShardChance;
    private int runeShardCount = 2;
    private double advancedMaterialChance;
    private Double mediumLeatherChance;
    private double buildingMaterialChance;
    private final int[] weights = new int[POTIONS.length];

    public PotionLoot() {
        for (Potion potion : POTIONS) weights[potion.ordinal()] = potion.defaultWeight;
    }

    private static BuilderCodec<PotionLoot> codec() {
        var builder = BuilderCodec.builder(PotionLoot.class, PotionLoot::new)
            .append(new KeyedCodec<>("Chance", Codec.DOUBLE), (loot, value) -> loot.chance = value, loot -> loot.chance).add()
            .append(new KeyedCodec<>("MazeTorchChance", Codec.DOUBLE),
                (loot, value) -> loot.mazeTorchChance = value, loot -> loot.mazeTorchChance).add()
            .append(new KeyedCodec<>("StarterTorchChance", Codec.DOUBLE),
                (loot, value) -> loot.starterTorchChance = value, loot -> loot.starterTorchChance).add()
            .append(new KeyedCodec<>("TorchCount", Codec.INTEGER),
                (loot, value) -> loot.torchCount = value, loot -> loot.torchCount).add()
            .append(new KeyedCodec<>("HookshotChance", Codec.DOUBLE),
                (loot, value) -> loot.hookshotChance = value, loot -> loot.hookshotChance).add()
            .append(new KeyedCodec<>("RuneChance", Codec.DOUBLE),
                (loot, value) -> loot.runeChance = value, loot -> loot.runeChance).add()
            .append(new KeyedCodec<>("RuneShardChance", Codec.DOUBLE),
                (loot, value) -> loot.runeShardChance = value, loot -> loot.runeShardChance).add()
            .append(new KeyedCodec<>("RuneShardCount", Codec.INTEGER),
                (loot, value) -> loot.runeShardCount = value, loot -> loot.runeShardCount).add()
            .append(new KeyedCodec<>("AdvancedMaterialChance", Codec.DOUBLE),
                (loot, value) -> loot.advancedMaterialChance = value, loot -> loot.advancedMaterialChance).add()
            .append(new KeyedCodec<>("MediumLeatherChance", Codec.DOUBLE),
                (loot, value) -> loot.mediumLeatherChance = value, loot -> loot.mediumLeatherChance).add()
            .append(new KeyedCodec<>("BuildingMaterialChance", Codec.DOUBLE),
                (loot, value) -> loot.buildingMaterialChance = value, loot -> loot.buildingMaterialChance).add();
        for (Potion potion : POTIONS) {
            int index = potion.ordinal();
            builder.append(new KeyedCodec<>(potion.key(), Codec.INTEGER),
                (loot, value) -> loot.weights[index] = value, loot -> loot.weights[index]).add();
        }
        return builder.build();
    }

    boolean valid() {
        if (!(chance >= 0 && chance <= 1 && mazeTorchChance >= 0 && mazeTorchChance <= 1
            && starterTorchChance >= 0 && starterTorchChance <= 1) || torchCount < 1 || torchCount > 20) return false;
        if (!(hookshotChance >= 0 && hookshotChance <= 1 && runeChance >= 0 && runeChance <= 1
            && runeShardChance >= 0 && runeShardChance <= 1
            && (mediumLeatherChance == null || mediumLeatherChance >= 0 && mediumLeatherChance <= 1)
            && advancedMaterialChance >= 0 && advancedMaterialChance <= 1
            && buildingMaterialChance >= 0 && buildingMaterialChance <= 1) || runeShardCount < 1 || runeShardCount > 20) return false;
        for (int weight : weights) if (weight < 0) return false;
        return true;
    }

    ItemStack drawTorches(boolean starter, RandomGenerator random) {
        double torchChance = starter ? starterTorchChance : mazeTorchChance;
        return torchChance > 0 && random.nextDouble() < torchChance
            ? new ItemStack("Furniture_Crude_Torch", torchCount) : null;
    }

    public static double legacyLeatherChance(double advancedChance) {
        return advancedChance / ADVANCED_MATERIALS.size();
    }

    boolean maySupply(String item) {
        if (MEDIUM_LEATHER.equals(item) && mediumLeatherChance != null) return mediumLeatherChance > 0;
        // Both base drops are present even when the additional loot roll is disabled.
        return "Ingredient_Hide_Light".equals(item) || "Ingredient_Fabric_Scrap_Linen".equals(item)
            || (item != null && advancedMaterialChance > 0 && ADVANCED_MATERIALS.contains(item))
            || (runeShardChance > 0 && BotRunes.SHARD.equals(item));
    }

    boolean maySupplyCombatRune() { return runeChance > 0; }

    boolean maySupplyOtherAdvancedMaterials() { return advancedMaterialChance > 0; }

    static boolean isAdvancedMaterial(String item) { return ADVANCED_MATERIALS.contains(item); }

    List<ItemStack> drawMazeUpgrades(RandomGenerator random) {
        var loot = new ArrayList<ItemStack>(4);
        if (hookshotChance > 0 && random.nextDouble() < hookshotChance) loot.add(new ItemStack("Tool_Hookshot", 1));
        if (runeChance > 0 && random.nextDouble() < runeChance) {
            loot.add(new ItemStack(RUNES.get(random.nextInt(RUNES.size())), 1));
        }
        if (runeShardChance > 0 && random.nextDouble() < runeShardChance) {
            loot.add(new ItemStack("Ingredient_Rune_Shard", runeShardCount));
        }
        drawMaterials(random, id -> loot.add(new ItemStack(id, 3)));
        if (buildingMaterialChance > 0 && random.nextDouble() < buildingMaterialChance) {
            loot.add(new ItemStack("Rock_Stone_Cobble", 4));
        }
        return loot;
    }

    void drawMaterials(RandomGenerator random, Consumer<String> drop) {
        if (advancedMaterialChance > 0 && random.nextDouble() < advancedMaterialChance) {
            String material = ADVANCED_MATERIALS.get(random.nextInt(ADVANCED_MATERIALS.size()));
            // Replace only the leather outcome. Redistributing it would inflate every other drop.
            if (mediumLeatherChance == null || !MEDIUM_LEATHER.equals(material)) drop.accept(material);
        }
        if (mediumLeatherChance != null && random.nextDouble() < mediumLeatherChance) {
            drop.accept(MEDIUM_LEATHER);
        }
    }

    String draw(RandomGenerator random) {
        if (chance <= 0 || random.nextDouble() >= chance) return null;
        long total = 0;
        for (int weight : weights) total += weight;
        if (total == 0) return null;
        long roll = random.nextLong(total);
        for (Potion potion : POTIONS) {
            roll -= weights[potion.ordinal()];
            if (roll < 0) return potion.item;
        }
        return null;
    }

    public static final class Drop extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        public Drop() { super(BreakBlockEvent.class); }

        @Override
        public Query<EntityStore> getQuery() { return Query.or(Player.getComponentType(), dev.pvparena.PvPArenaPlugin.instance.botBodyType); }

        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, ArenaProtection.Break.class));
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, BreakBlockEvent event) {
            var player = chunk.getComponent(index, Player.getComponentType());
            if (event.isCancelled() || (player != null && player.getGameMode() == GameMode.Creative)) return;
            String block = event.getBlockType().getId();
            boolean starter = block.equals("PvP_Starter_Cache");
            if (!starter && !block.equals("PvP_Maze_Loot") && !block.equals("PvP_Maze_Glider_Loot")) return;
            var world = store.getExternalData().getWorld();
            var chunks = world.getChunkStore();
            if (!(chunks.getGenerator() instanceof IslandWorldGenerator islands)) return;
            var target = new Vector3i(event.getTargetBlock());
            if (blockAt(chunks, target) != BlockType.getAssetMap().getIndex(block)) return;
            var random = ThreadLocalRandom.current();
            String item = starter ? null : islands.potions().draw(random);
            ItemStack torches = islands.potions().drawTorches(starter, random);
            var upgrades = starter ? List.<ItemStack>of() : islands.potions().drawMazeUpgrades(random);
            if (item == null && torches == null && upgrades.isEmpty()) return;

            // BreakBlockEvent runs before the engine breaks the block. Recheck protection and the actual result.
            world.execute(() -> {
                if (event.isCancelled() || !target.equals(event.getTargetBlock()) || blockAt(chunks, target) != 0) return;
                var position = new Vector3d(target.x + .5, target.y + .35, target.z + .5);
                if (item != null) drop(store, position, new ItemStack(item));
                if (torches != null) drop(store, position, torches);
                for (var upgrade : upgrades) drop(store, position, upgrade);
            });
        }

        private static void drop(Store<EntityStore> store, Vector3d position, ItemStack stack) {
            var drop = ItemComponent.generateItemDrop(store, stack, position, new Rotation3f(), 0, .2f, 0);
            if (drop != null) store.addEntity(drop, AddReason.SPAWN);
        }

        private static int blockAt(ChunkStore chunks, Vector3i target) {
            var section = chunks.getChunkSectionReferenceAtBlock(target.x, target.y, target.z);
            if (section == null || !section.isValid()) return -1;
            var blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
            return blocks == null ? -1 : blocks.get(target.x, target.y, target.z);
        }
    }

    public static final class Resistance extends DamageEventSystem {
        @Override
        public Query<EntityStore> getQuery() { return EffectControllerComponent.getComponentType(); }

        @Override
        public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            var cause = damage.getCause();
            if (damage.isCancelled() || damage.getAmount() <= 0 || cause == null
                || !cause.isOrInherits(DamageCause.PHYSICAL)) return;
            var effects = chunk.getComponent(index, EffectControllerComponent.getComponentType());
            int resistance = EntityEffect.getAssetMap().getIndex(Potion.RESISTANCE.item);
            if (effects.getActiveEffects().containsKey(resistance)) damage.setAmount(damage.getAmount() * .8f);
        }
    }
}
