package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3i;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

final class BotEquipment {
    private static final String CRUDE_ARROW = "Weapon_Arrow_Crude";
    private static final Set<String> SUPPLIES = Set.of("Plant_Bush", "Rubble_Stone", "PvP_Starter_Cache",
        "PvP_Maze_Loot", "PvP_Maze_Glider_Loot");
    private static volatile List<CraftingRecipe> gear = List.of();
    private static volatile CraftingRecipe hatchetRecipe;
    private static volatile Map<String, CraftingRecipe> processing = Map.of();
    private static final String BASIC_WEAPON = "Weapon_Sword_Crude";
    private static final String BASIC_PICKAXE = "Tool_Pickaxe_Crude";
    private static final String BASIC_HATCHET = "Tool_Hatchet_Crude";

    private BotEquipment() {}

    static void refreshRecipes() {
        var recipes = CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r -> !r.isKnowledgeRequired() && r.getRequiredMemoriesLevel() <= 1 && r.getPrimaryOutput() != null
                && r.getPrimaryOutput().getItemId() != null).toList();
        gear = recipes.stream().filter(r -> isGear(r.getPrimaryOutput().getItemId()) || r.getPrimaryOutput().getItemId().equals(CRUDE_ARROW))
            .sorted(Comparator.comparingInt((CraftingRecipe r) -> rank(new ItemStack(r.getPrimaryOutput().getItemId()))).reversed()
                .thenComparing(CraftingRecipe::getId)).toList();
        hatchetRecipe = recipes.stream().filter(r -> output(r).equals(BASIC_HATCHET) && fieldcraft(r)).findFirst().orElse(null);
        var processors = new HashMap<String, CraftingRecipe>();
        recipes.stream().filter(r -> r.getPrimaryOutput().getItemId().contains("_Bar")
                && r.getBenchRequirement() != null && Arrays.stream(r.getBenchRequirement()).anyMatch(b -> b.type == BenchType.Processing)
                && CraftingManager.getInputMaterials(r).size() == 1 && CraftingManager.getInputMaterials(r).getFirst().getItemId() != null)
            .sorted(Comparator.comparingDouble(CraftingRecipe::getTimeSeconds).thenComparing(CraftingRecipe::getId))
            .forEach(r -> processors.putIfAbsent(r.getPrimaryOutput().getItemId(), r));
        processing = Map.copyOf(processors);
    }

    record Detour(Vector3dc arena, double seconds, boolean urgent) {
        static final Detour REARM = new Detour(null, 0, false);

        boolean allows(Vector3dc from, Vector3dc via, double actionSeconds) {
            if (arena == null) return true;
            // The straight-line estimate leaves room for routing, attack interruptions and the last approach.
            if (urgent && (from.distanceSquared(via) > 9 || actionSeconds > 0)) return false;
            double extra = Math.max(0, from.distance(via) + via.distance(arena) - from.distance(arena));
            return from.distance(arena) / 3 + extra / 2.5 + actionSeconds + 8 <= seconds;
        }
    }

    record Plan(CraftingRecipe recipe, Arena bench) {}

    static final class Task {
        Plan plan;
        double reconsiderAt;
        List<Arena> workshops = List.of();
        CraftingRecipe recipe;
        Arena workshop;
        double finishes;
        double craftRemaining = -1;
        Ref<ChunkStore> furnace;
        String expectedOutput;
        Vector3dc exploration;
        Vector3dc previousExploration;
        double exploreUntil;

        void interrupt(double now) {
            if (recipe != null && finishes > 0) {
                craftRemaining = Math.max(0, finishes - now);
                finishes = 0;
            }
        }

        void clearCraft() {
            recipe = null;
            workshop = null;
            finishes = 0;
            craftRemaining = -1;
        }
    }

    static boolean armed(Store<EntityStore> store, Ref<EntityStore> actor) {
        var held = InventoryComponent.getItemInHand(store, actor);
        return usable(held) && isMelee(held.getItemId());
    }

    static boolean hasMelee(Store<EntityStore> store, Ref<EntityStore> actor) {
        return armed(store, actor) || best(InventoryComponent.getCombined(store, actor,
            InventoryComponent.HOTBAR_STORAGE_BACKPACK), BotEquipment::isMelee) >= 0;
    }

    static float attackDamage(Store<EntityStore> store, Ref<EntityStore> actor, int difficulty) {
        var held = InventoryComponent.getItemInHand(store, actor);
        return 4 + difficulty + (!usable(held) || !isMelee(held.getItemId()) ? 0 : 7 + rank(held) * .65f);
    }

    static Vector3dc lookForSupplies(World world, Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                     Task task, double now, boolean mining, boolean ranged, Detour detour) {
        var inventory = inventory(store, actor);
        store.ensureComponent(actor, InventoryComponent.Armor.getComponentType());
        if (gear.isEmpty()) refreshRecipes();
        equip(store, actor);
        if (!hasMelee(store, actor)) {
            detour = Detour.REARM;
            if (task.plan != null && !isMelee(output(task.plan.recipe()))) {
                task.plan = null;
                task.clearCraft();
                task.furnace = null;
                task.expectedOutput = null;
                task.reconsiderAt = now;
            }
        }
        if (task.furnace != null) {
            var target = visitProcessor(world, inventory, position, task, detour);
            if (target != null) return target;
        }
        if (task.recipe != null) {
            var target = craft(world, inventory, position, task, now, detour);
            if (target != null) return target;
        }
        if (task.plan != null && !needsItem(store, actor, inventory, output(task.plan.recipe()), mining, ranged)) {
            task.plan = null;
            task.reconsiderAt = now;
        }
        if (now >= task.reconsiderAt && !detour.urgent()) {
            task.workshops = armed(store, actor) ? nearbyWorkshops(world, position, 40) : List.of();
            task.plan = choosePlan(world, store, actor, inventory, position, task.workshops, mining, ranged);
            task.reconsiderAt = now + (task.plan == null ? 3 : 20);
            task.exploration = null;
        }

        var plan = task.plan;
        if (plan == null) return dropTarget(store, actor, inventory, position, 18, List.of(), false, mining, ranged, detour);
        var inputs = CraftingManager.getInputMaterials(plan.recipe());
        if (inventory.canRemoveMaterials(inputs)) {
            task.recipe = plan.recipe();
            task.workshop = plan.bench();
            return craft(world, inventory, position, task, now, detour);
        }

        var missing = new ArrayList<MaterialQuantity>();
        CraftingRecipe smelt = null;
        for (var material : inputs) {
            if (inventory.canRemoveMaterial(material)) continue;
            missing.add(material);
            var process = material.getItemId() == null ? null : processing.get(material.getItemId());
            if (process != null && mining) {
                missing.addAll(CraftingManager.getInputMaterials(process));
                if (smelt == null && inventory.canRemoveMaterials(CraftingManager.getInputMaterials(process))) smelt = process;
            }
        }
        boolean fuel = smelt != null && enoughFuel(smelt, inventory, null, inputs) == null;
        short hatchet = mining ? best(inventory, id -> id.startsWith("Tool_Hatchet_")) : -1;
        if (mining && hatchet < 0 && (fuel || missing.stream().anyMatch(m -> "Wood_Trunk".equals(m.getResourceTypeId())))
            && hatchetRecipe != null && !detour.urgent()) {
            var prerequisite = CraftingManager.getInputMaterials(hatchetRecipe);
            if (inventory.canRemoveMaterials(prerequisite)) {
                task.recipe = hatchetRecipe;
                task.workshop = null;
                return craft(world, inventory, position, task, now, detour);
            }
            prerequisite.stream().filter(m -> !inventory.canRemoveMaterial(m)).forEach(missing::add);
        }
        if (smelt != null && !fuel && !detour.urgent()) {
            for (var furnace : task.workshops) {
                if (!matchesBench(world, furnace, smelt, true)) continue;
                var target = adjacent(world, furnace, position);
                if (target == null || !detour.allows(position, target, smelt.getTimeSeconds() + plan.recipe().getTimeSeconds())) continue;
                if (position.distanceSquared(target) > 5 || loadProcessor(world, inventory, furnace, smelt, task, inputs)) return target;
            }
        }
        var dropped = dropTarget(store, actor, inventory, position, 24, missing, fuel, mining, ranged, detour);
        if (dropped != null) return dropped;
        if (detour.urgent()) return null;
        short pickaxe = mining ? best(inventory, BotEquipment::isPickaxe) : -1;
        var supplies = gather(world, store, actor, position, inventory, pickaxe, hatchet, missing, fuel, detour);
        if (supplies != null) return supplies;
        boolean prospect = pickaxe >= 0 && missing.stream().anyMatch(m -> m.getItemId() != null && processing.containsKey(m.getItemId()));
        return prospect ? prospect(world, position, task, now, detour) : null;
    }

    private static Plan choosePlan(World world, Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                                   Vector3dc position, List<Arena> workshops, boolean mining, boolean ranged) {
        boolean unarmed = best(inventory, BotEquipment::isMelee) < 0;
        boolean needsPickaxe = mining && best(inventory, BotEquipment::isPickaxe) < 0;
        String essential = unarmed ? BASIC_WEAPON : needsPickaxe ? BASIC_PICKAXE : null;
        if (essential != null) {
            for (var recipe : gear) {
                if (output(recipe).equals(essential) && fieldcraft(recipe)) return new Plan(recipe, null);
            }
        }
        var oreAccess = new HashMap<CraftingRecipe, Boolean>();
        short pickaxe = mining ? best(inventory, BotEquipment::isPickaxe) : -1;
        ItemStack tool = pickaxe < 0 ? null : inventory.getItemStack(pickaxe);
        var armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType());
        Plan bestPlan = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (var recipe : gear) {
            String output = output(recipe);
            if (!needsItem(store, actor, inventory, output, mining, ranged)) continue;
            var item = Item.getAssetMap().getAsset(output);
            if (item == null) continue;
            var inputs = CraftingManager.getInputMaterials(recipe);
            int shortage = inputs.stream().mapToInt(m -> Math.max(0, m.getQuantity() - inventory.countRemovableMaterial(m))).sum();
            var missing = inputs.stream().filter(input -> !inventory.canRemoveMaterial(input)).toList();
            boolean looseSupplies = missing.stream().allMatch(material ->
                "Ingredient_Stick".equals(material.getItemId()) || "Ingredient_Fibre".equals(material.getItemId())
                    || "Rubble".equals(material.getResourceTypeId()));
            if (shortage > 0 && !looseSupplies && inputs.stream().noneMatch(m ->
                m.getItemId() != null && processing.containsKey(m.getItemId()))) continue;
            Arena bench = null;
            if (!fieldcraft(recipe)) {
                for (var site : workshops) {
                    if (!matchesBench(world, site, recipe, false) || adjacent(world, site, position) == null) continue;
                    bench = site;
                    break;
                }
                if (bench == null) continue;
            }
            if (shortage > 0 && !looseSupplies && (!mining || inputs.stream().noneMatch(m -> {
                var process = m.getItemId() == null ? null : processing.get(m.getItemId());
                return process != null && !inventory.canRemoveMaterial(m) && oreAccess.computeIfAbsent(process,
                    candidate -> workshops.stream().anyMatch(site -> matchesBench(world, site, candidate, true))
                        && canObtainOre(world, inventory, tool, candidate));
            }))) continue;
            int priority = isMelee(output) ? 16 : item.getArmor() != null ? 18 : isBow(output) ? 12 : 8;
            if (isPickaxe(output) && shortage > 0) priority -= 5;
            if (item.getArmor() != null && armor != null && ItemStack.isEmpty(armor.getInventory()
                .getItemStack((short) item.getArmor().getArmorSlot().ordinal()))) priority += 6;
            double trip = bench == null ? 0 : position.distance(bench.x() + .5, bench.y() + 1, bench.z() + .5);
            double metalProgress = 0;
            for (var input : inputs) {
                if (input.getItemId() == null || !processing.containsKey(input.getItemId())) continue;
                double fraction = Math.min(1, (double) inventory.countRemovableMaterial(input) / input.getQuantity());
                metalProgress = Math.max(metalProgress, fraction);
            }
            // Completing an investment in metal is often cheaper than replacing its wood or fibre afterwards.
            double score = priority + Math.min(15, item.getItemLevel()) * .25 + metalProgress * 15 - shortage * .8 - trip * .1;
            if (score > bestScore) {
                bestScore = score;
                bestPlan = new Plan(recipe, bench);
            }
        }
        return bestPlan;
    }

    private static boolean canObtainOre(World world, ItemContainer inventory, ItemStack tool, CraftingRecipe recipe) {
        var inputs = CraftingManager.getInputMaterials(recipe);
        if (inventory.canRemoveMaterials(inputs)) return true;
        if (ItemStack.isEmpty(tool)) return false;
        var terrain = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        for (var vein : terrain.interiors().ores()) {
            var block = BlockType.getAssetMap().getAsset(vein.block());
            if (block == null || !canMine(tool, block)) continue;
            var breaking = block.getGathering().getBreaking();
            if (usefulDrop(breaking.getItemId(), breaking.getDropListId(), inputs, false)) return true;
        }
        return false;
    }

    private static String output(CraftingRecipe recipe) {
        return recipe.getPrimaryOutput().getItemId();
    }

    private static boolean fieldcraft(CraftingRecipe recipe) {
        var requirements = recipe.getBenchRequirement();
        return requirements == null || requirements.length == 0 || Arrays.stream(requirements)
            .anyMatch(r -> CraftingRecipe.FIELDCRAFT_REQUIREMENT.equals(r.id) && r.requiredTierLevel <= 1
                && (r.requiredAugmentTags == null || r.requiredAugmentTags.length == 0));
    }

    static ItemContainer inventory(Store<EntityStore> store, Ref<EntityStore> actor) {
        var storage = store.ensureAndGetComponent(actor, InventoryComponent.Storage.getComponentType());
        if (storage.getInventory().getCapacity() < InventoryComponent.DEFAULT_STORAGE_CAPACITY) {
            storage.ensureCapacity(InventoryComponent.DEFAULT_STORAGE_CAPACITY, new java.util.ArrayList<>());
        }
        return InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
    }

    private static boolean needsItem(Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                                     String id, boolean mining, boolean ranged) {
        if (CRUDE_ARROW.equals(id)) {
            return ranged && best(inventory, BotEquipment::isBow) >= 0
                && inventory.countItemStacks(stack -> id.equals(stack.getItemId())) < 4;
        }
        if (isBow(id) || isPickaxe(id)) {
            boolean bow = isBow(id);
            if (bow ? !ranged : !mining) return false;
            short existing = best(inventory, bow ? BotEquipment::isBow : BotEquipment::isPickaxe);
            var candidate = Item.getAssetMap().getAsset(id);
            return candidate != null && (existing < 0
                || candidate.getItemLevel() > inventory.getItemStack(existing).getItem().getItemLevel());
        }
        return improves(store, actor, new ItemStack(id));
    }

    private static Vector3dc dropTarget(Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                                       Vector3d position, int range, List<MaterialQuantity> materials, boolean fuel,
                                       boolean mining, boolean ranged, Detour detour) {
        var spatial = store.getResource(com.hypixel.hytale.server.core.modules.entity.EntityModule.get().getItemSpatialResourceType());
        var nearby = new ArrayList<Ref<EntityStore>>();
        spatial.getSpatialStructure().collect(position, range, nearby);
        Ref<EntityStore> nearest = null;
        double best = 0;
        for (var ref : nearby) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null || ItemStack.isEmpty(item.getItemStack())
                || !inventory.canAddItemStack(item.getItemStack())) continue;
            var stack = item.getItemStack();
            int value = useful(stack.getItem(), materials, fuel) ? 12
                : (isGear(stack.getItemId()) || CRUDE_ARROW.equals(stack.getItemId()))
                    && needsItem(store, actor, inventory, stack.getItemId(), mining, ranged) ? 8 : 0;
            var point = transform.getPosition();
            double distance = point.distanceSquared(position);
            if (value == 0 && (!materials.isEmpty() || distance > 4)) continue;
            if (Math.abs(point.y - position.y) > 3 || !detour.allows(position, point, 0)) continue;
            double score = (value + 1) / (1 + Math.sqrt(distance));
            if (score > best) {
                best = score;
                nearest = ref;
            }
        }
        if (nearest == null) return null;
        var point = store.getComponent(nearest, TransformComponent.getComponentType()).getPosition();
        if (point.distanceSquared(position) > 4) return point;
        var item = store.getComponent(nearest, ItemComponent.getComponentType());
        var remaining = inventory.addItemStack(item.getItemStack()).getRemainder();
        if (ItemStack.isEmpty(remaining)) store.removeEntity(nearest, RemoveReason.REMOVE);
        else item.setItemStack(remaining);
        return position;
    }

    private static boolean useful(Item item, List<MaterialQuantity> materials, boolean fuel) {
        if (item == null) return false;
        if (fuel && item.getFuelQuality() > 0) return true;
        for (var material : materials) {
            if (material.isItemExcluded(item.getId())) continue;
            if (item.getId().equals(material.getItemId())) return true;
            if (material.getResourceTypeId() != null && item.getResourceTypes() != null
                && Arrays.stream(item.getResourceTypes()).anyMatch(r -> material.getResourceTypeId().equals(r.id))) return true;
        }
        return false;
    }

    private static boolean usefulDrop(String id, String list, List<MaterialQuantity> materials, boolean fuel) {
        if (id != null && !id.isBlank() && useful(Item.getAssetMap().getAsset(id), materials, fuel)) return true;
        var table = list == null || list.isBlank() ? null : ItemDropList.getAssetMap().getAsset(list);
        return table != null && table.getContainer().getAllDrops(new ArrayList<>()).stream()
            .anyMatch(drop -> useful(Item.getAssetMap().getAsset(drop.getItemId()), materials, fuel));
    }

    private static Vector3dc gather(World world, Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                    ItemContainer inventory, short pickaxe, short hatchet, List<MaterialQuantity> materials,
                                    boolean fuel, Detour detour) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var chunks = world.getChunkStore();
        var chunkStore = chunks.getStore();
        int bx = (int) Math.floor(position.x), by = (int) Math.floor(position.y), bz = (int) Math.floor(position.z);
        int seed = (int) world.getWorldConfig().getSeed();
        var pick = pickaxe >= 0 ? inventory.getItemStack(pickaxe) : null;
        var axe = hatchet >= 0 ? inventory.getItemStack(hatchet) : null;
        var eye = new Vector3d(position).add(0, 1.4, 0);
        var checked = new HashMap<Integer, Boolean>();
        for (int distance = 0; distance <= 7; distance++) {
            for (int x = bx - distance; x <= bx + distance; x++) for (int z = bz - distance; z <= bz + distance; z++) {
                if (Math.max(Math.abs(x - bx), Math.abs(z - bz)) != distance) continue;
                for (int y = by - 2; y <= by + 2; y++) {
                    int index = BotHookshot.blockAt(world, x, y, z);
                    if (index <= 0) continue;
                    var block = BlockType.getAssetMap().getAsset(index);
                    if (block == null) continue;
                    boolean ore = pick != null && generator.interiors().ores().stream().anyMatch(vein -> vein.block() == index);
                    boolean loose = SUPPLIES.contains(block.getId());
                    var breaking = block.getGathering() == null ? null : block.getGathering().getBreaking();
                    boolean wood = axe != null && breaking != null && "Woods".equals(breaking.getGatherType()) && canMine(axe, block);
                    if (!ore && !loose && !wood) continue;
                    boolean useful = checked.computeIfAbsent(index, ignored -> {
                        var gathering = block.getGathering();
                        if (gathering == null) return false;
                        var soft = gathering.getSoft();
                        var harvest = gathering.getHarvest();
                        return (breaking != null && usefulDrop(breaking.getItemId(), breaking.getDropListId(), materials, fuel))
                            || (soft != null && usefulDrop(soft.getItemId(), soft.getDropListId(), materials, fuel))
                            || (harvest != null && usefulDrop(harvest.getItemId(), harvest.getDropListId(), materials, fuel))
                            || useful(block.getItem(), materials, fuel);
                    });
                    if (!useful || (ore && !canMine(pick, block)) || generator.isProtected(seed, x, y, z)) continue;
                    var center = new Vector3d(x + .5, y + .5, z + .5);
                    if (!BotHookshot.clear(world, eye, center, .7)) continue;
                    if (position.distanceSquared(center) > 5) {
                        var approach = approachBlock(world, position, x, y, z);
                        if (approach != null && detour.allows(position, approach, 2)) return approach;
                        continue;
                    }
                    if (!detour.allows(position, position, 2)) continue;
                    var section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
                    if (section == null || !section.isValid()) continue;
                    var hit = new Vector3i(x, y, z);
                    if (ore || wood) {
                        var tool = ore ? pick : axe;
                        short slot = ore ? pickaxe : hatchet;
                        if (BlockHarvestUtils.performBlockDamage(actor, null, hit, tool, tool.getItem().getTool(),
                            tool.getItemId(), false, 1.0f, 0, false, section, store, chunkStore)) {
                            inventory.replaceItemStackInSlot(slot, tool, tool.withDurability(Math.max(0, tool.getDurability() - 1)));
                        }
                    } else {
                        // Use the native harvest path so caches and shrubs roll their configured drops.
                        BlockHarvestUtils.performBlockDamage(actor, null, hit, null, null, null,
                            false, 1.0f, 0, false, section, store, chunkStore);
                    }
                    return position;
                }
            }
        }
        return null;
    }

    private static Vector3d approachBlock(World world, Vector3d position, int x, int y, int z) {
        int feet = (int) Math.floor(position.y);
        Vector3d best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (Math.abs(dx) + Math.abs(dz) != 1) continue;
            for (int by = Math.max(y - 1, feet - 1); by <= Math.min(y + 1, feet + 1); by++) {
                var site = new IslandWorldGenerator.Site(x + dx, by, z + dz, IslandWorldGenerator.SiteKind.PLAIN);
                var point = new Vector3d(site.x() + .5, by, site.z() + .5);
                double distance = position.distanceSquared(point);
                if (distance >= nearest || !IslandSpawns.safe(world, site)
                    || !BotHookshot.clear(world, new Vector3d(point).add(0, 1.4, 0), new Vector3d(x + .5, y + .5, z + .5), .7)) continue;
                best = point;
                nearest = distance;
            }
        }
        return best;
    }

    private static Vector3dc prospect(World world, Vector3d position, Task task, double now, Detour detour) {
        if (task.exploration != null && now < task.exploreUntil && position.distanceSquared(task.exploration) > 3) {
            return detour.allows(position, task.exploration, 5) ? task.exploration : null;
        }
        if (task.exploration != null) task.previousExploration = task.exploration;
        task.exploration = null;
        if (now < task.exploreUntil) {
            var local = IslandSpawns.patrolPoint(world, position);
            return local != null && detour.allows(position, local, 5) ? local : null;
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var sites = generator.prospectingSites((int) world.getWorldConfig().getSeed(), position);
        for (var site : sites) {
            var point = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
            if (position.distanceSquared(point) < 4 || !IslandSpawns.safe(world, site)
                || (task.previousExploration != null && task.previousExploration.distanceSquared(point) < 9)
                || !detour.allows(position, point, 5)) continue;
            if (Math.abs(position.y - point.y) >= 2 && !reachableSlope(world, position, site)) continue;
            task.exploration = point;
            break;
        }
        task.exploreUntil = now + 10;
        return task.exploration;
    }

    private record Step(IslandWorldGenerator.Site site, int steps, double cost) {}

    private static boolean reachableSlope(World world, Vector3d position, IslandWorldGenerator.Site goal) {
        var start = BotHookshot.site(position);
        if (IslandSpawns.distanceSquared(goal, position) > 20 * 20) return false;
        var seen = new HashSet<IslandWorldGenerator.Site>();
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::cost));
        queue.add(new Step(start, 0, 0));
        for (int visited = 0; visited < 72 && !queue.isEmpty(); visited++) {
            var step = queue.remove();
            var here = step.site();
            if (here.x() == goal.x() && here.y() == goal.y() && here.z() == goal.z()) return true;
            if (step.steps() >= 24) continue;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) != 1) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    var next = new IslandWorldGenerator.Site(here.x() + dx, here.y() + dy, here.z() + dz, goal.kind());
                    if (!seen.add(next) || !IslandSpawns.safe(world, next)) continue;
                    double estimate = Math.hypot(goal.x() - next.x(), goal.z() - next.z()) + Math.abs(goal.y() - next.y());
                    queue.add(new Step(next, step.steps() + 1, step.steps() + estimate));
                }
            }
        }
        return false;
    }

    private static boolean canMine(ItemStack tool, BlockType block) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        var specs = ItemStack.isEmpty(tool) || tool.getItem().getTool() == null ? null : tool.getItem().getTool().getSpecs();
        return breaking != null && specs != null && Arrays.stream(specs).anyMatch(spec ->
            breaking.getGatherType().equals(spec.getGatherType()) && spec.getQuality() >= breaking.getQuality() && spec.getPower() > 0);
    }

    private static List<Arena> nearbyWorkshops(World world, Vector3d position, int range) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        int px = (int) Math.floor(position.x), pz = (int) Math.floor(position.z);
        var result = new ArrayList<Arena>();
        for (int x = (px - range) >> ChunkUtil.BITS; x <= (px + range) >> ChunkUtil.BITS; x++)
            for (int z = (pz - range) >> ChunkUtil.BITS; z <= (pz + range) >> ChunkUtil.BITS; z++) {
            for (var shop : generator.workshopsCenteredInChunk(seed, x, z)) {
                if (position.distanceSquared(shop.x(), shop.y(), shop.z()) <= (double) range * range) result.add(shop);
            }
        }
        result.sort(Comparator.comparingDouble(shop -> position.distanceSquared(shop.x(), shop.y(), shop.z())));
        return result;
    }

    private static Ref<ChunkStore> benchRef(World world, Arena site) {
        int x = site.x(), y = site.y() + 1, z = site.z();
        var existing = BlockModule.getBlockEntity(world, x, y, z);
        if (existing != null) return existing;
        var grid = world.getChunkStore();
        var section = grid.getChunkSectionReferenceAtBlock(x, y, z);
        if (section == null || !section.isValid()) return null;
        var chunks = grid.getStore();
        var blocks = chunks.getComponent(section, BlockSection.getComponentType());
        if (blocks == null || blocks.getFiller(x, y, z) != 0) return null;
        var block = BlockType.getAssetMap().getAsset(blocks.get(x, y, z));
        if (block == null || block.getBench() == null || block.getBlockEntity() == null) return null;
        int index = ChunkUtil.indexBlock(x, y, z);
        var states = chunks.ensureAndGetComponent(section, BlockComponentSection.getComponentType());
        if (states.getBlockHolder(index) != null) return null;
        var holder = block.getBlockEntity().clone();
        holder.putComponent(BlockModule.BlockStateInfo.getComponentType(), new BlockModule.BlockStateInfo(index, section));
        return chunks.addEntity(holder, AddReason.SPAWN);
    }

    private static boolean matchesBench(World world, Arena site, CraftingRecipe recipe, boolean processing) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return false;
        var chunks = at.getStore();
        var state = chunks.getComponent(at, BenchBlock.getComponentType());
        if (state == null) return false;
        var section = world.getChunkStore().getChunkSectionReferenceAtBlock(site.x(), site.y() + 1, site.z());
        if (section == null || !section.isValid()) return false;
        var blocks = chunks.getComponent(section, BlockSection.getComponentType());
        if (blocks == null) return false;
        var block = BlockType.getAssetMap().getAsset(blocks.get(site.x(), site.y() + 1, site.z()));
        var bench = block == null ? null : BenchBlock.getBaseBlockType(block).getBench();
        return bench != null && Arrays.stream(recipe.getBenchRequirement()).anyMatch(requirement ->
            (requirement.type == BenchType.Processing) == processing && requirement.id.equals(bench.getId())
                && requirement.requiredTierLevel <= state.getTierLevel()
                && (requirement.requiredAugmentTags == null || state.getGrantedAugmentTags().containsAll(List.of(requirement.requiredAugmentTags))));
    }

    private static Vector3dc craft(World world, ItemContainer inventory, Vector3d position, Task task, double now, Detour detour) {
        var recipe = task.recipe;
        var approach = task.workshop == null ? position : adjacent(world, task.workshop, position);
        if (approach == null) {
            task.clearCraft();
            task.reconsiderAt = now;
            return null;
        }
        if (!detour.allows(position, approach, recipe.getTimeSeconds() + 1)) {
            task.interrupt(now);
            return null;
        }
        if (task.workshop != null) {
            if (position.distanceSquared(approach) > 5) {
                task.interrupt(now);
                return approach;
            }
            if (!matchesBench(world, task.workshop, recipe, false)) {
                task.clearCraft();
                return null;
            }
        }
        if (task.finishes == 0) {
            task.finishes = now + (task.craftRemaining >= 0 ? task.craftRemaining : recipe.getTimeSeconds());
            task.craftRemaining = -1;
        }
        if (now < task.finishes) return position;
        if (assemble(recipe, inventory) && task.plan != null && task.plan.recipe() == recipe) {
            task.plan = null;
            task.reconsiderAt = now;
        }
        task.clearCraft();
        return null;
    }

    static boolean assemble(CraftingRecipe recipe, ItemContainer inventory) {
        var input = CraftingManager.getInputMaterials(recipe);
        var output = CraftingManager.getOutputItemStacks(recipe);
        if (output.isEmpty() || !inventory.canAddItemStacks(output) || !inventory.canRemoveMaterials(input)) return false;
        if (!inventory.removeMaterials(input).succeeded()) return false;
        inventory.addItemStacks(output);
        return true;
    }

    private static Vector3d adjacent(World world, Arena workshop, Vector3dc position) {
        Vector3d best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            int radius = dx * dx + dz * dz;
            if (radius < 2 || radius > 10) continue;
            var site = new IslandWorldGenerator.Site(workshop.x() + dx, workshop.y() + 1, workshop.z() + dz,
                IslandWorldGenerator.SiteKind.WORKSHOP);
            double distance = IslandSpawns.distanceSquared(site, position);
            if (distance >= nearest || !IslandSpawns.safe(world, site)) continue;
            nearest = distance;
            best = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
        }
        return best;
    }

    private static boolean loadProcessor(World world, ItemContainer inventory, Arena site, CraftingRecipe recipe, Task task,
                                         List<MaterialQuantity> reserved) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return false;
        var chunks = at.getStore();
        var bench = chunks.getComponent(at, BenchBlock.getComponentType());
        var processor = chunks.getComponent(at, ProcessingBenchBlock.getComponentType());
        var state = chunks.getComponent(at, BlockModule.BlockStateInfo.getComponentType());
        if (bench == null || processor == null || state == null || processor.isActive() || !bench.getWindows().isEmpty()
            || processor.getItemContainer() == null || !processor.getItemContainer().isEmpty()) return false;
        var input = CraftingManager.getInputMaterials(recipe).getFirst();
        var ore = new ItemStack(input.getItemId(), input.getQuantity());
        var fuel = enoughFuel(recipe, inventory, processor.getFuelContainer(), reserved);
        if (fuel == null || !inventory.canRemoveItemStack(ore) || !processor.getInputContainer().canAddItemStack(ore)) return false;
        inventory.removeItemStack(ore);
        inventory.removeItemStack(fuel);
        processor.getInputContainer().addItemStack(ore);
        processor.getFuelContainer().addItemStack(fuel);
        if (!processor.setActive(true, bench, state)) {
            processor.getInputContainer().removeItemStack(ore);
            processor.getFuelContainer().removeItemStack(fuel);
            inventory.addItemStack(ore);
            inventory.addItemStack(fuel);
            return false;
        }
        state.markNeedsSaving(chunks);
        task.furnace = at;
        task.workshop = site;
        task.expectedOutput = recipe.getPrimaryOutput().getItemId();
        return true;
    }

    private static ItemStack enoughFuel(CraftingRecipe recipe, ItemContainer inventory, ItemContainer furnace,
                                        List<MaterialQuantity> reserved) {
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            var item = inventory.getItemStack(slot);
            if (ItemStack.isEmpty(item) || item.getItem().getFuelQuality() <= 0) continue;
            int amount = (int) Math.ceil((recipe.getTimeSeconds() + .5) / item.getItem().getFuelQuality());
            if (amount < 1 || amount > item.getItem().getMaxStack()) continue;
            boolean spendsInputs = reserved.stream().filter(m -> useful(item.getItem(), List.of(m), false))
                .anyMatch(m -> inventory.countRemovableMaterial(m) - amount < m.getQuantity());
            if (spendsInputs) continue;
            var fuel = item.withQuantity(amount);
            if (inventory.canRemoveItemStack(fuel) && (furnace == null || furnace.canAddItemStack(fuel))) return fuel;
        }
        return null;
    }

    private static Vector3dc visitProcessor(World world, ItemContainer inventory, Vector3d position, Task task, Detour detour) {
        var at = task.furnace;
        if (at != null && at.isValid() && at.getStore() == world.getChunkStore().getStore()) {
            var processor = at.getStore().getComponent(at, ProcessingBenchBlock.getComponentType());
            var bench = at.getStore().getComponent(at, BenchBlock.getComponentType());
            var approach = adjacent(world, task.workshop, position);
            if (processor != null && bench != null && approach != null && bench.getWindows().isEmpty()) {
                if (!detour.allows(position, approach, processor.isActive() ? 6 : 1)) return null;
                if (position.distanceSquared(approach) > 5) return approach;
                var outputs = processor.getOutputContainer();
                for (short slot = 0; slot < outputs.getCapacity(); slot++) {
                    var stack = outputs.getItemStack(slot);
                    if (!ItemStack.isEmpty(stack) && stack.getItemId().equals(task.expectedOutput)) {
                        outputs.moveItemStackFromSlot(slot, inventory);
                        task.furnace = null;
                        task.workshop = null;
                        return null;
                    }
                }
                if (processor.isActive()) return approach;
            }
        }
        task.furnace = null;
        task.workshop = null;
        return null;
    }

    static void equip(Store<EntityStore> store, Ref<EntityStore> ref) {
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getInventory().getCapacity() == 0) return;
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        var backpack = store.getComponent(ref, InventoryComponent.Backpack.getComponentType());
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        var bar = hotbar.getInventory();
        var sources = new ArrayList<ItemContainer>(3);
        sources.add(bar);
        if (storage != null) sources.add(storage.getInventory());
        if (backpack != null) sources.add(backpack.getInventory());
        ItemContainer weaponSource = bar;
        short activeSlot = hotbar.getActiveSlot();
        short weaponSlot = activeSlot;
        int level = armed(store, ref) ? rank(InventoryComponent.getItemInHand(store, ref)) : -1;
        for (var source : sources) {
            short slot = best(source, BotEquipment::isMelee);
            if (slot < 0 || rank(source.getItemStack(slot)) <= level) continue;
            weaponSource = source;
            weaponSlot = slot;
            level = rank(source.getItemStack(slot));
        }
        if (weaponSource != bar) {
            short destination = activeSlot >= 0 ? activeSlot : 0;
            for (short slot = 0; slot < bar.getCapacity(); slot++) {
                if (ItemStack.isEmpty(bar.getItemStack(slot))) {
                    destination = slot;
                    break;
                }
            }
            if (weaponSource.swapItems(weaponSlot, bar, destination, (short) 1).succeeded()) weaponSlot = destination;
            else weaponSlot = activeSlot;
        }
        if (weaponSlot >= 0 && weaponSlot != activeSlot) hotbar.setActiveSlot((byte) weaponSlot, ref, store);
        if (armor == null) return;
        for (var source : sources) {
            for (short slot = 0; slot < source.getCapacity(); slot++) {
                var stack = source.getItemStack(slot);
                if (!usable(stack) || stack.getItem().getArmor() == null || !improves(store, ref, stack)) continue;
                short armorSlot = (short) stack.getItem().getArmor().getArmorSlot().ordinal();
                source.swapItems(slot, armor.getInventory(), armorSlot, (short) 1);
            }
        }
    }

    private static boolean improves(Store<EntityStore> store, Ref<EntityStore> ref, ItemStack stack) {
        var armor = stack.getItem().getArmor();
        if (armor != null) {
            var worn = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            return worn != null && rank(stack) > rank(worn.getInventory().getItemStack((short) armor.getArmorSlot().ordinal()));
        }
        var held = InventoryComponent.getItemInHand(store, ref);
        return isMelee(stack.getItemId()) && (!usable(held) || !isMelee(held.getItemId()) || rank(stack) > rank(held));
    }

    private static int rank(ItemStack stack) {
        if (!usable(stack) || !isGear(stack.getItemId())) return -1;
        return Math.max(0, stack.getItem().getItemLevel());
    }

    private static boolean isGear(String id) { return isMelee(id) || id.startsWith("Armor_") || isPickaxe(id) || isBow(id); }

    private static boolean isPickaxe(String id) { return id.startsWith("Tool_Pickaxe_"); }

    static boolean isBow(String id) { return id.startsWith("Weapon_Shortbow_"); }

    private static boolean usable(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (stack.getMaxDurability() == 0 || stack.getDurability() > 0);
    }

    static short best(ItemContainer container, java.util.function.Predicate<String> filter) {
        short best = -1;
        int level = -1;
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            var stack = container.getItemStack(slot);
            if (usable(stack) && filter.test(stack.getItemId()) && stack.getItem().getItemLevel() > level) {
                best = slot;
                level = stack.getItem().getItemLevel();
            }
        }
        return best;
    }

    static boolean isMelee(String id) {
        return id.startsWith("Weapon_Sword_") || id.startsWith("Weapon_Mace_") || id.startsWith("Weapon_Daggers_");
    }
}
