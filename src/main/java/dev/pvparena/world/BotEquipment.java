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
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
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
    private static volatile CraftingRecipe instantSword;
    private static volatile CraftingRecipe basicPick;
    private static volatile Map<String, CraftingRecipe> processing = Map.of();
    static final double WORK_INTERVAL = .18;
    private static final String BASIC_WEAPON = "Weapon_Sword_Crude";
    private static final String BASIC_PICKAXE = "Tool_Pickaxe_Crude";
    private static final String BASIC_HATCHET = "Tool_Hatchet_Crude";

    private BotEquipment() {}

    static void refreshRecipes() {
        var recipes = CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r -> !r.isKnowledgeRequired() && r.getRequiredMemoriesLevel() <= 1 && r.getPrimaryOutput() != null
                && r.getPrimaryOutput().getItemId() != null).toList();
        gear = recipes.stream().filter(r -> isGear(output(r)) || CRUDE_ARROW.equals(output(r)) || BotRunes.core(output(r)))
            .sorted(Comparator.comparingInt((CraftingRecipe r) -> rank(new ItemStack(r.getPrimaryOutput().getItemId()))).reversed()
                .thenComparing(CraftingRecipe::getId)).toList();
        instantSword = gear.stream().filter(r -> output(r).equals(BASIC_WEAPON) && fieldcraft(r)
            && r.getTimeSeconds() == 0 && !CraftingManager.getInputMaterials(r).isEmpty()).findFirst().orElse(null);
        basicPick = gear.stream().filter(r -> output(r).equals(BASIC_PICKAXE) && fieldcraft(r)).findFirst().orElse(null);
        hatchetRecipe = recipes.stream().filter(r -> output(r).equals(BASIC_HATCHET) && fieldcraft(r)).findFirst().orElse(null);
        var processors = new HashMap<String, CraftingRecipe>();
        recipes.stream().filter(r -> r.getPrimaryOutput().getItemId().contains("_Bar")
                && r.getBenchRequirement() != null && Arrays.stream(r.getBenchRequirement()).anyMatch(b -> b.type == BenchType.Processing)
                && CraftingManager.getInputMaterials(r).size() == 1 && CraftingManager.getInputMaterials(r).getFirst().getItemId() != null
                && CraftingManager.getInputMaterials(r).getFirst().getQuantity() > 0)
            .sorted(Comparator.comparingDouble(CraftingRecipe::getTimeSeconds).thenComparing(CraftingRecipe::getId))
            .forEach(r -> processors.putIfAbsent(r.getPrimaryOutput().getItemId(), r));
        processing = Map.copyOf(processors);
    }

    record Detour(Vector3dc arena, double seconds) {
        static final Detour REARM = new Detour(null, 0);

        boolean allows(Vector3dc from, Vector3dc via, double actionSeconds) {
            if (arena == null) return true;
            // The straight-line estimate leaves room for routing, attack interruptions and the last approach.
            double extra = Math.max(0, from.distance(via) + via.distance(arena) - from.distance(arena));
            return from.distance(arena) / 3 + extra / 2.5 + actionSeconds + 8 <= seconds;
        }
    }

    record Plan(CraftingRecipe recipe, Arena bench, CraftingRecipe prerequisite) {
        Plan(CraftingRecipe recipe, Arena bench) { this(recipe, bench, null); }
    }

    static final class Task {
        BotMemory memory;
        boolean efficient;
        boolean working;
        int expectedQuantity;
        double harvestAt;
        double pickupUntil;
        double upgradeScanAt;
        Plan plan;
        String deferred;
        double retryAt;
        int missingCount;
        double progressAt;
        double reconsiderAt;
        List<Arena> workshops = List.of();
        CraftingRecipe recipe;
        Arena workshop;
        double finishes;
        double craftRemaining = -1;
        Ref<ChunkStore> furnace;
        String expectedOutput;
        ItemStack loadedFuel;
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

    static boolean canShoot(Store<EntityStore> store, Ref<EntityStore> actor, boolean ranged) {
        if (!ranged) return false;
        var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        return best(bag, BotEquipment::isBow) >= 0 && best(bag, CRUDE_ARROW::equals) >= 0;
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
        boolean unarmed = !hasMelee(store, actor);
        if (unarmed) {
            if (task.plan != null && !isMelee(output(task.plan.recipe()))) {
                task.plan = null;
                task.clearCraft();
                task.furnace = null;
                task.expectedOutput = null;
                task.reconsiderAt = now;
            }
        }
        if (task.furnace != null) {
            var target = visitProcessor(world, actor, inventory, position, task, detour, now);
            if (target != null || task.furnace != null) return target;
        }
        if (task.recipe != null) {
            var target = craft(world, actor, inventory, position, task, now, detour);
            if (target != null || task.recipe != null) return target;
            equip(store, actor);
        }
        if (task.plan != null && !needsItem(store, actor, inventory, output(task.plan.recipe()), mining, ranged)) {
            task.plan = null;
            task.reconsiderAt = now;
        }
        if (task.plan != null) {
            int missing = shortage(inventory, CraftingManager.getInputMaterials(task.plan.recipe()));
            if (task.plan.prerequisite() != null) missing += shortage(inventory, CraftingManager.getInputMaterials(task.plan.prerequisite()));
            if (missing < task.missingCount) {
                task.progressAt = now;
                task.missingCount = missing;
                task.reconsiderAt = now + 20;
            } else if (missing > 0 && now - task.progressAt >= 20) {
                task.deferred = output(task.plan.recipe());
                task.retryAt = now + 30;
                task.plan = null;
                task.reconsiderAt = now;
            }
        }
        if (now >= task.reconsiderAt) {
            task.workshops = armed(store, actor) ? nearbyWorkshops(world, position, 40) : List.of();
            if (!unarmed) task.workshops = task.memory.workshops(position, task.workshops);
            if (now >= task.retryAt) task.deferred = null;
            task.plan = choosePlan(world, store, actor, inventory, position, task, mining, ranged, detour, now);
            task.progressAt = now;
            task.missingCount = Integer.MAX_VALUE;
            task.reconsiderAt = now + (task.plan == null ? 3 : 20);
            task.exploration = null;
            if (task.plan != null) BotCombatLog.gear(actor, "plan", output(task.plan.recipe()));
        }

        var plan = task.plan;
        if (plan == null) return dropTarget(store, actor, inventory, position, 18, List.of(), false, mining, ranged, detour);
        // A tool is a subgoal. Keep the final recipe and bench across harvesting/combat.
        if (plan.prerequisite() != null && (!mining || best(inventory, BotEquipment::isPickaxe) >= 0)) {
            plan = new Plan(plan.recipe(), plan.bench());
            task.plan = plan;
            task.progressAt = now;
            task.missingCount = Integer.MAX_VALUE;
        }
        var next = plan.prerequisite() == null ? plan.recipe() : plan.prerequisite();
        var inputs = CraftingManager.getInputMaterials(next);
        if (inventory.canRemoveMaterials(inputs)) {
            task.recipe = next;
            task.workshop = plan.prerequisite() == null ? plan.bench() : null;
            var destination = craft(world, actor, inventory, position, task, now, detour);
            if (task.recipe == null) equip(store, actor);
            return destination;
        }

        var missing = new ArrayList<MaterialQuantity>();
        CraftingRecipe smelt = null;
        for (var material : inputs) {
            if (inventory.canRemoveMaterial(material)) continue;
            missing.add(material);
            var process = material.getItemId() == null ? null : processing.get(material.getItemId());
            if (process != null && mining) {
                var ores = CraftingManager.getInputMaterials(process);
                boolean loaded = inventory.canRemoveMaterials(ores);
                if (!loaded) missing.addAll(ores);
                if (smelt == null && loaded) smelt = process;
            }
        }
        boolean fuel = smelt != null && enoughFuel(smelt, inventory, null, inputs, 1) == null;
        short hatchet = mining ? best(inventory, id -> id.startsWith("Tool_Hatchet_")) : -1;
        if (mining && hatchet < 0 && (fuel || missing.stream().anyMatch(m -> "Wood_Trunk".equals(m.getResourceTypeId())))
            && hatchetRecipe != null) {
            var prerequisite = CraftingManager.getInputMaterials(hatchetRecipe);
            if (inventory.canRemoveMaterials(prerequisite)) {
                task.recipe = hatchetRecipe;
                task.workshop = null;
                return craft(world, actor, inventory, position, task, now, detour);
            }
            prerequisite.stream().filter(m -> !inventory.canRemoveMaterial(m)).forEach(missing::add);
        }
        if (smelt != null && !fuel) {
            for (var furnace : task.workshops) {
                if (!matchesBench(world, furnace, smelt, true)) continue;
                var target = adjacent(world, furnace, position);
                if (target == null || !detour.allows(position, target, smelt.getTimeSeconds() + plan.recipe().getTimeSeconds())) continue;
                if (position.distanceSquared(target) > 5) return target;
                if (loadProcessor(world, inventory, furnace, smelt, task, inputs, detour, position, target)) {
                    BotCombatLog.gear(actor, "fuel", task.loadedFuel.getItemId());
                    return target;
                }
            }
        }
        // Prefer one visible cache over a detour for a single ingredient. Still take
        // anything within reach, and prefer a usable weapon if it is closer.
        if (unarmed && missing.size() > 1) {
            var supply = task.memory.supplies(position, now, s -> (s.kind() == BotMemory.Kind.CACHE || s.kind() == BotMemory.Kind.WEAPON));
            if (supply != null && supply.kind() == BotMemory.Kind.CACHE && detour.allows(position, supply.point(), 2)
                && position.distanceSquared(supply.point()) > 5 && position.distanceSquared(supply.point()) <= 16 * 16
                && task.memory.risk(supply.point(), now) < 4) {
                var point = supply.point();
                var approach = approachBlock(world, position, (int) Math.floor(point.x()), (int) Math.floor(point.y()),
                    (int) Math.floor(point.z()));
                if (approach != null && detour.allows(position, approach, 2) && BotCombat.canApproach(world, position, approach)) {
                    return approach;
                }
            }
        }
        var dropped = dropTarget(store, actor, inventory, position, 24, missing, fuel, mining, ranged, detour);
        if (dropped != null) return dropped;
        // Seek fuel first when a full load of ore is already in the bag.
        short pickaxe = mining && !fuel ? best(inventory, BotEquipment::isPickaxe) : -1;
        boolean basic = (BASIC_WEAPON.equals(output(plan.recipe())) || BASIC_PICKAXE.equals(output(next)));
        var supplies = gather(world, store, actor, position, inventory, pickaxe, hatchet, missing, fuel, detour, basic, false);
        if (supplies != null) {
            task.working = supplies == position;
            return supplies;
        }
        var budget = detour;
        if (hatchet >= 0
            && (fuel || missing.stream().anyMatch(m -> "Wood_Trunk".equals(m.getResourceTypeId())))) {
            var tree = task.memory.supplies(position, now, spot -> spot.kind() == BotMemory.Kind.WOOD
                && position.distanceSquared(spot.point()) > 5 && budget.allows(position, spot.point(), 3));
            if (tree != null) {
                var p = tree.point();
                var approach = approachBlock(world, position, (int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()));
                if (approach != null) return approach;
            }
        }
        if (unarmed || basic) {
            var spot = task.memory.supplies(position, now, s -> (s.kind() == BotMemory.Kind.CACHE
                || (unarmed && s.kind() == BotMemory.Kind.WEAPON)) && position.distanceSquared(s.point()) > 5
                && budget.allows(position, s.point(), 2));
            if (spot != null) return spot.point();
        }
        boolean prospect = pickaxe >= 0 && missing.stream().anyMatch(m -> m.getItemId() != null && processing.containsKey(m.getItemId()));
        if (prospect) {
            var pick = inventory.getItemStack(pickaxe);
            var ore = task.memory.supplies(position, now, s -> {
                if (s.kind() != BotMemory.Kind.ORE || position.distanceSquared(s.point()) <= 5
                    || !budget.allows(position, s.point(), 5)) return false;
                var block = BlockType.getAssetMap().getAsset(s.block());
                if (block == null || !canMine(pick, block)) return false;
                var drop = block.getGathering().getBreaking();
                return usefulDrop(drop.getItemId(), drop.getDropListId(), missing, false);
            });
            if (ore != null) return ore.point();
        }
        if (prospect) return prospect(world, position, task, now, detour);
        if (detour.arena() == null) {
            if (task.exploration == null || now >= task.exploreUntil || position.distanceSquared(task.exploration) < 3) {
                task.exploration = IslandSpawns.patrolPoint(world, position);
                task.memory.remember(BotMemory.Kind.EMPTY, position, 0, now);
                for (int attempt = 0; attempt < 3; attempt++) {
                    if (task.exploration != null && task.memory.risk(task.exploration, now) <= 0) break;
                    var candidate = IslandSpawns.patrolPoint(world, position);
                    if (candidate != null && (task.exploration == null
                        || task.memory.risk(candidate, now) < task.memory.risk(task.exploration, now))) task.exploration = candidate;
                }
                task.exploreUntil = now + 6;
            }
            return task.exploration;
        }
        return null;
    }

    private static int shortage(ItemContainer inventory, List<MaterialQuantity> inputs) {
        return inputs.stream().mapToInt(m -> Math.max(0, m.getQuantity() - inventory.countRemovableMaterial(m))).sum();
    }

    private static Plan choosePlan(World world, Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                                   Vector3dc position, Task task, boolean mining, boolean ranged, Detour detour, double now) {
        var workshops = task.workshops;
        boolean unarmed = best(inventory, BotEquipment::isMelee) < 0;
        boolean needsPickaxe = mining && best(inventory, BotEquipment::isPickaxe) < 0;
        String essential = unarmed ? BASIC_WEAPON : null;
        if (essential != null) {
            for (var recipe : gear) {
                if (output(recipe).equals(essential) && fieldcraft(recipe)) return new Plan(recipe, null);
            }
        }
        var oreAccess = new HashMap<CraftingRecipe, Double>();
        var supplies = visibleMaterials(store, position, inventory, detour);
        short pickaxe = mining ? best(inventory, BotEquipment::isPickaxe) : -1;
        ItemStack tool = pickaxe < 0 ? null : inventory.getItemStack(pickaxe);
        var pickRecipe = needsPickaxe ? basicPick : null;
        var plannedPick = pickRecipe == null ? tool : new ItemStack(BASIC_PICKAXE);
        var armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType());
        Plan bestPlan = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (var recipe : gear) {
            String output = output(recipe);
            if (!needsItem(store, actor, inventory, output, mining, ranged)) continue;
            var item = Item.getAssetMap().getAsset(output);
            if (item == null) continue;
            var inputs = CraftingManager.getInputMaterials(recipe);
            int shortage = shortage(inventory, inputs);
            if (shortage > 0 && output.equals(task.deferred)) continue;
            var missing = inputs.stream().filter(input -> !inventory.canRemoveMaterial(input)).toList();
            double miningSeconds = 0;
            boolean knownSource = false;
            boolean needsTool = false;
            boolean impossible = false;
            int onGround = 0;
            int barsNeeded = 0;
            int stocked = 0;
            for (var material : missing) {
                String id = material.getItemId();
                int deficit = material.getQuantity() - inventory.countRemovableMaterial(material);
                if (id != null) {
                    int nearby = Math.min(deficit, supplies.getOrDefault(id, 0));
                    onGround += nearby;
                    deficit -= nearby;
                }
                if (deficit <= 0 || gatherable(material, mining)) continue;
                var process = id == null || !mining ? null : processing.get(id);
                double seconds = process == null ? Double.POSITIVE_INFINITY : oreAccess.computeIfAbsent(process, candidate ->
                    workshops.stream().anyMatch(site -> matchesBench(world, site, candidate, true))
                        ? oreSeconds(world, inventory, plannedPick, candidate, task.efficient) : Double.POSITIVE_INFINITY);
                if (Double.isFinite(seconds)) {
                    barsNeeded += deficit;
                    var ores = CraftingManager.getInputMaterials(process);
                    int available = smeltable(inventory, process);
                    stocked += Math.min(deficit, available);
                    boolean ready = available > 0;
                    boolean visible = task.memory.supplies(position, now, spot -> {
                        if (spot.kind() != BotMemory.Kind.ORE) return false;
                        var block = BlockType.getAssetMap().getAsset(spot.block());
                        if (block == null || !canMine(plannedPick, block)) return false;
                        var drop = block.getGathering().getBreaking();
                        return usefulDrop(drop.getItemId(), drop.getDropListId(), ores, false);
                    }) != null;
                    knownSource |= ready || visible;
                    needsTool |= pickRecipe != null && available < deficit;
                    if (task.efficient) {
                        int stored = Math.min(available, deficit);
                        miningSeconds += stored * process.getTimeSeconds() + (deficit - stored) * seconds;
                    } else {
                        miningSeconds += seconds * deficit;
                    }
                } else {
                    impossible = true;
                    break;
                }
            }
            if (impossible) continue;
            if (needsTool) {
                if (!knownSource) continue;
                miningSeconds += pickRecipe.getTimeSeconds() + 1 + 1.5 * shortage(inventory, CraftingManager.getInputMaterials(pickRecipe));
            }
            Arena bench = null;
            if (!fieldcraft(recipe)) {
                for (var site : workshops) {
                    if (!matchesBench(world, site, recipe, false) || adjacent(world, site, position) == null) continue;
                    bench = site;
                    break;
                }
                if (bench == null) continue;
            }
            int priority = isMelee(output) ? 16 : item.getArmor() != null ? 18 : isBow(output) ? 12 : 8;
            if (isPickaxe(output) && shortage > 0) priority -= 5;
            if (item.getArmor() != null && armor != null && ItemStack.isEmpty(armor.getInventory()
                .getItemStack((short) item.getArmor().getArmorSlot().ordinal()))) priority += 6;
            double trip = bench == null ? 0 : position.distance(bench.x() + .5, bench.y() + 1, bench.z() + .5);
            double metalProgress = 0;
            for (var input : inputs) {
                if (input.getItemId() == null || !processing.containsKey(input.getItemId())) continue;
                int owned = inventory.countRemovableMaterial(input);
                if (stocked > 0) owned += smeltable(inventory, processing.get(input.getItemId()));
                double fraction = Math.min(1, (double) owned / input.getQuantity());
                metalProgress = Math.max(metalProgress, fraction);
            }
            // Completing an investment in metal is often cheaper than replacing its wood or fibre afterwards.
            double score = priority + Math.min(15, item.getItemLevel()) * .25 + metalProgress * 15 - shortage * .8 - trip * .1;
            var via = bench == null ? position : new Vector3d(bench.x() + .5, bench.y() + 1, bench.z() + .5);
            if (!detour.allows(position, via, recipe.getTimeSeconds() + 1 + (shortage - stocked) * 1.5 + miningSeconds)) continue;
            if (BotRunes.core(output)) {
                String preferred = canShoot(store, actor, ranged) ? BotRunes.ENRAGE : BotRunes.POISON;
                if (preferred.equals(output)) score += 3;
            }
            if (shortage == 0) score += 14;
            else if (onGround == shortage) score += 11;
            if (task.efficient) {
                // Price the time to an actual upgrade, including repeat trips for scarce inputs.
                score -= Math.min(35, miningSeconds * .55 + (shortage - onGround - stocked) * 1.25);
                if (shortage == 0 && (item.getArmor() != null || isMelee(output))) score += 12;
            }
            if (isMelee(output) || item.getArmor() != null) {
                var current = item.getArmor() == null ? InventoryComponent.getItemInHand(store, actor)
                    : armor.getInventory().getItemStack((short) item.getArmor().getArmorSlot().ordinal());
                score += upgradeValue(rank(current), item.getItemLevel(), miningSeconds);
            }
            // A vein with a furnace is useful, but already having all the bars is even better.
            boolean metalReady = barsNeeded == 0 && metalProgress == 1;
            if ((knownSource || metalReady) && (isMelee(output) || item.getArmor() != null)) {
                score += 22 + 12 * metalProgress;
                // Invest in a first metal weapon before spending its wood/fibre on makeshift armor.
                if (isMelee(output) && rank(InventoryComponent.getItemInHand(store, actor)) <= 6
                    && item.getItemLevel() >= 10 && miningSeconds <= 70 && barsNeeded <= 4) {
                    score += (1 - metalProgress) * 29;
                }
            }
            if (needsPickaxe && BASIC_PICKAXE.equals(output)) score += 18;
            // Reserve the intermediate metal for a tool if it opens a known route to better gear.
            if (isPickaxe(output) && tool != null && (shortage == 0 || knownSource || onGround == shortage)
                && unlocksUpgrade(world, store, actor, inventory, position, task, now, tool, recipe, detour, miningSeconds)) {
                score += toolPriority(miningSeconds);
            }
            if (isBow(output) && best(inventory, BotEquipment::isBow) < 0) {
                score += best(inventory, CRUDE_ARROW::equals) >= 0 ? 17 : 6;
            }
            if (CRUDE_ARROW.equals(output)) score += 25;
            // Smelting time is priced above. Ore already in the bag needs no gathering trip.
            score += stocked * .8;
            score -= Math.min(10, recipe.getTimeSeconds()) + (shortage - stocked) * .65;
            if (score > bestScore) {
                bestScore = score;
                bestPlan = new Plan(recipe, bench, needsTool ? pickRecipe : null);
            }
        }
        return bestPlan;
    }

    // Prefer a tool we can finish soon over one that ties up the furnace and scarce supplies.
    static double toolPriority(double preparationSeconds) {
        return 65 - Math.min(25, preparationSeconds * .2);
    }

    private static boolean unlocksUpgrade(World world, Store<EntityStore> store, Ref<EntityStore> actor,
            ItemContainer inventory, Vector3dc position, Task task, double now, ItemStack current,
            CraftingRecipe pickRecipe, Detour detour, double miningSeconds) {
        var next = new ItemStack(output(pickRecipe));
        var cost = CraftingManager.getInputMaterials(pickRecipe);
        var seen = new HashSet<Integer>();
        return task.memory.supplies(position, now, spot -> {
            if (spot.kind() != BotMemory.Kind.ORE || !seen.add(spot.block())) return false;
            var block = BlockType.getAssetMap().getAsset(spot.block());
            if (block == null || canMine(current, block) || !canMine(next, block)) return false;
            var drop = block.getGathering().getBreaking();
            for (var entry : processing.entrySet()) {
                var smelt = entry.getValue();
                var ores = CraftingManager.getInputMaterials(smelt);
                if (!usefulDrop(drop.getItemId(), drop.getDropListId(), ores, false)
                    || task.workshops.stream().noneMatch(site -> matchesBench(world, site, smelt, true))) continue;
                // Count one upgrade per slot, not every alternative recipe for that slot.
                // A stockpile can cover each item separately but still fall short of the set.
                var demand = new HashMap<Integer, Integer>();
                int stock = smeltable(inventory, smelt);
                int bars = 0;
                for (var upgrade : gear) {
                    String id = output(upgrade);
                    if (!isMelee(id) && !id.startsWith("Armor_")) continue;
                    var inputs = CraftingManager.getInputMaterials(upgrade);
                    var metal = inputs.stream().filter(m -> entry.getKey().equals(m.getItemId())).findFirst().orElse(null);
                    if (metal == null || !needsItem(store, actor, inventory, id, true, false)
                        || !canReserve(inputs, metal, cost, inventory)) continue;
                    if (!fieldcraft(upgrade) && task.workshops.stream().noneMatch(site -> matchesBench(world, site, upgrade, false))) continue;
                    var armor = Item.getAssetMap().getAsset(id).getArmor();
                    demand.merge(armor == null ? -1 : armor.getArmorSlot().ordinal(), metal.getQuantity(), Math::min);
                    bars = inventory.countRemovableMaterial(metal);
                }
                int total = demand.values().stream().mapToInt(Integer::intValue).sum();
                int toolBars = cost.stream().filter(input -> entry.getKey().equals(input.getItemId()))
                    .mapToInt(MaterialQuantity::getQuantity).sum();
                if (total == 0 || bars + stock >= total) continue;
                int deficit = total + toolBars - bars - stock;
                double seconds = miningSeconds + pickRecipe.getTimeSeconds()
                    + (total - Math.max(0, bars - toolBars)) * smelt.getTimeSeconds() + deficit * Math.ceil(1 / miningPower(next, block)) * .7;
                if (detour.allows(position, spot.point(), seconds)) return true;
            }
            return false;
        }) != null;
    }

    private static boolean canReserve(List<MaterialQuantity> inputs, MaterialQuantity metal,
                                      List<MaterialQuantity> toolCost, ItemContainer inventory) {
        for (var input : inputs) {
            if (input == metal || gatherable(input, true)) continue;
            int reserved = toolCost.stream().filter(m -> m.getItemId() != null && m.getItemId().equals(input.getItemId()))
                .mapToInt(MaterialQuantity::getQuantity).sum();
            if (inventory.countRemovableMaterial(input) < input.getQuantity() + reserved) return false;
        }
        return true;
    }

    private static boolean gatherable(MaterialQuantity material, boolean chopWood) {
        return "Ingredient_Stick".equals(material.getItemId()) || "Ingredient_Fibre".equals(material.getItemId())
            || "Rubble".equals(material.getResourceTypeId())
            || (chopWood && "Wood_Trunk".equals(material.getResourceTypeId()));
    }

    static double upgradeValue(int current, int candidate, double miningSeconds) {
        return Math.min(24, Math.max(0, candidate - Math.max(0, current)) * 1.2)
            - Math.min(16, miningSeconds * .2);
    }

    private static int smeltable(ItemContainer inventory, CraftingRecipe process) {
        var ore = CraftingManager.getInputMaterials(process).getFirst();
        return inventory.countRemovableMaterial(ore) / ore.getQuantity();
    }

    private static double oreSeconds(World world, ItemContainer inventory, ItemStack tool, CraftingRecipe recipe,
                                     boolean efficient) {
        var inputs = CraftingManager.getInputMaterials(recipe);
        boolean oreInBag = inventory.canRemoveMaterials(inputs);
        if (!efficient && oreInBag) return recipe.getTimeSeconds();
        double fallback = oreInBag ? recipe.getTimeSeconds() + 12 : Double.POSITIVE_INFINITY;
        if (ItemStack.isEmpty(tool)) return fallback;
        var terrain = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        double power = 0;
        for (var vein : terrain.interiors().ores()) {
            var block = BlockType.getAssetMap().getAsset(vein.block());
            if (block == null) continue;
            double candidate = miningPower(tool, block);
            if (candidate <= power) continue;
            var breaking = block.getGathering().getBreaking();
            if (usefulDrop(breaking.getItemId(), breaking.getDropListId(), inputs, false)) {
                power = candidate;
            }
        }
        // One mining action per decision, then the furnace runs at the native recipe speed.
        double interval = efficient ? WORK_INTERVAL : .7;
        return power > 0 ? recipe.getTimeSeconds() + Math.ceil(1 / power) * interval : fallback;
    }

    private static List<Ref<EntityStore>> nearbyItems(Store<EntityStore> store, Vector3dc position, int range) {
        var nearby = new ArrayList<Ref<EntityStore>>();
        store.getResource(EntityModule.get().getItemSpatialResourceType()).getSpatialStructure().collect(position, range, nearby);
        return nearby;
    }

    private static Map<String, Integer> visibleMaterials(Store<EntityStore> store, Vector3dc position,
                                                          ItemContainer inventory, Detour detour) {
        var items = new HashMap<String, Integer>();
        var eye = new Vector3d(position).add(0, 1.4, 0);
        for (var ref : nearbyItems(store, position, 24)) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null || ItemStack.isEmpty(item.getItemStack())) continue;
            var point = transform.getPosition();
            var stack = item.getItemStack();
            if (Math.abs(point.y - position.y()) <= 3 && detour.allows(position, point, 0)
                && inventory.canAddItemStack(stack) && BotHookshot.clear(store.getExternalData().getWorld(), eye, point, .35)) {
                items.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
        return items;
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
        if (BotRunes.core(id)) return !BotRunes.owns(store, actor, inventory, id);
        if (BotRunes.SHARD.equals(id)) return (!BotRunes.owns(store, actor, inventory, BotRunes.ENRAGE)
            || !BotRunes.owns(store, actor, inventory, BotRunes.POISON))
            && inventory.countItemStacks(stack -> BotRunes.SHARD.equals(stack.getItemId())) < 2;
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
        boolean rearm = !hasMelee(store, actor);
        Ref<EntityStore> nearest = null;
        double best = 0;
        for (var ref : nearbyItems(store, position, range)) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null || ItemStack.isEmpty(item.getItemStack())
                || !inventory.canAddItemStack(item.getItemStack())) continue;
            var stack = item.getItemStack();
            if (isGear(stack.getItemId()) && !usable(stack)) continue;
            int value = rearm && isMelee(stack.getItemId()) ? 48 : useful(stack.getItem(), materials, fuel) ? 12
                : (isGear(stack.getItemId()) || CRUDE_ARROW.equals(stack.getItemId())
                    || BotRunes.core(stack.getItemId()) || BotRunes.SHARD.equals(stack.getItemId()))
                    && needsItem(store, actor, inventory, stack.getItemId(), mining, ranged) ? 8 : 0;
            var point = transform.getPosition();
            double distance = point.distanceSquared(position);
            if (value == 0 && (!materials.isEmpty() || distance > 4)) continue;
            if (Math.abs(point.y - position.y) > 3 || !detour.allows(position, point, 0)) continue;
            double score = (value + 1) / (1 + Math.sqrt(distance));
            if (score > best && BotHookshot.clear(store.getExternalData().getWorld(),
                    new Vector3d(position).add(0, 1.4, 0), point, .35)) {
                best = score;
                nearest = ref;
            }
        }
        if (nearest == null) return null;
        var point = store.getComponent(nearest, TransformComponent.getComponentType()).getPosition();
        if (point.distanceSquared(position) > 4) return point;
        pickup(store, actor, inventory, nearest);
        return position;
    }

    // Recovery must also work while fleeing or carrying an objective, without leaving the route.
    static boolean recoverInReach(World world, Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                 Task task, double now) {
        boolean rearm = !hasMelee(store, actor);
        if (!rearm) {
            if (now < task.upgradeScanAt) return false;
            task.upgradeScanAt = now + .45;
        }
        Ref<EntityStore> choice = null;
        int value = 0;
        var bag = inventory(store, actor);
        if (gear.isEmpty()) refreshRecipes();
        var recipe = rearm ? instantSword : null;
        var inputs = recipe == null ? List.<MaterialQuantity>of() : CraftingManager.getInputMaterials(recipe);
        for (var ref : nearbyItems(store, position, 2)) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null) continue;
            var stack = item.getItemStack();
            if (!usable(stack) || !bag.canAddItemStack(stack)) continue;
            int score = 0;
            if (isMelee(stack.getItemId())) {
                short best = best(bag, BotEquipment::isMelee);
                if (best < 0 || rank(stack) > rank(bag.getItemStack(best))) score = 2 + rank(stack);
            } else if (!rearm && stack.getItem().getArmor() != null) {
                store.ensureComponent(actor, InventoryComponent.Armor.getComponentType());
                if (improves(store, actor, stack)) score = 2 + rank(stack);
            }
            if (!rearm && (BotRunes.core(stack.getItemId()) || BotRunes.SHARD.equals(stack.getItemId()))
                && needsItem(store, actor, bag, stack.getItemId(), false, false)) score = 2;
            if (score == 0 && inputs.stream().anyMatch(m -> !bag.canRemoveMaterial(m)
                && useful(stack.getItem(), List.of(m), false))) score = 1;
            if (score <= value) continue;
            var point = transform.getPosition();
            if (position.distanceSquared(point) > 4 || !BotHookshot.clear(world, new Vector3d(position).add(0, 1.4, 0), point, .35)) continue;
            choice = ref;
            value = score;
        }
        if (choice != null) {
            pickup(store, actor, bag, choice);
            task.pickupUntil = now + .4;
            if (hasMelee(store, actor)) return true;
        }
        // Only instant fieldcraft may complete in motion. Timed recipes still go through craft().
        if (recipe == null || !bag.canRemoveMaterials(inputs) || !assemble(recipe, bag)) return false;
        equip(store, actor);
        BotCombatLog.gear(actor, "craft", BASIC_WEAPON);
        return hasMelee(store, actor);
    }

    private static void pickup(Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                               Ref<EntityStore> nearest) {
        var item = store.getComponent(nearest, ItemComponent.getComponentType());
        var stack = item.getItemStack();
        var remaining = inventory.addItemStack(stack).getRemainder();
        if (ItemStack.isEmpty(remaining)) store.removeEntity(nearest, RemoveReason.REMOVE);
        else item.setItemStack(remaining);
        if (isGear(stack.getItemId())) equip(store, actor);
        BotCombatLog.gear(actor, "pickup", stack.getItemId());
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
                                    boolean fuel, Detour detour, boolean preferCache, boolean reachOnly) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        var chunks = world.getChunkStore();
        var chunkStore = chunks.getStore();
        int bx = (int) Math.floor(position.x), by = (int) Math.floor(position.y), bz = (int) Math.floor(position.z);
        int seed = (int) world.getWorldConfig().getSeed();
        var pick = pickaxe >= 0 ? inventory.getItemStack(pickaxe) : null;
        var axe = hatchet >= 0 ? inventory.getItemStack(hatchet) : null;
        var eye = new Vector3d(position).add(0, 1.4, 0);
        var checked = new HashMap<Integer, Boolean>();
        // A starter cache can supply the whole field recipe in one stop.
        Vector3d fallback = null;
        for (int distance = 0; distance <= (reachOnly ? 2 : 7); distance++) {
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
                        if (reachOnly) continue;
                        var approach = approachBlock(world, position, x, y, z);
                        if (approach != null && detour.allows(position, approach, 2)) {
                            if (!preferCache || "PvP_Starter_Cache".equals(block.getId())) return approach;
                            if (fallback == null) fallback = approach;
                        }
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
                            if (BotHookshot.blockAt(world, x, y, z) != index) {
                                BotCombatLog.gear(actor, ore ? "mine" : "chop", block.getId());
                            }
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
        return fallback;
    }

    // Scan infrequently. A memory is a destination, never permission to take an item remotely.
    static void observe(World world, Store<EntityStore> store, Vector3d position, BotMemory memory,
                        boolean unarmed, boolean mining, double now) {
        if (now < memory.scanAt) return;
        memory.scanAt = now + (unarmed ? 1.6 : 4);
        var eye = new Vector3d(position).add(0, 1.4, 0);
        if (now >= memory.workshopAt) {
            memory.workshopAt = now + 6;
            for (var bench : nearbyWorkshops(world, position, 22)) {
                var point = new Vector3d(bench.x() + .5, bench.y() + 1.5, bench.z() + .5);
                if (BotHookshot.clear(world, eye, point, .8)) memory.rememberBench(bench);
            }
        }
        memory.forget(s -> {
            if (s.until() <= now) return true;
            var p = s.point();
            if (s.kind() == BotMemory.Kind.WEAPON) return position.distanceSquared(p) < 9;
            return s.block() > 0 && position.distanceSquared(p) < 100 && BotHookshot.clear(world, eye, p, .7)
                && BotHookshot.blockAt(world, (int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z())) != s.block();
        });
        for (var ref : nearbyItems(store, position, 18)) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null || !usable(item.getItemStack()) || !isMelee(item.getItemStack().getItemId())) continue;
            var point = transform.getPosition();
            if (Math.abs(point.y - position.y) <= 3 && BotHookshot.clear(world, eye, point, .35)) {
                memory.remember(BotMemory.Kind.WEAPON, point, 0, now);
            }
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int cache = BlockType.getAssetMap().getIndex("PvP_Starter_Cache");
        int seed = (int) world.getWorldConfig().getSeed();
        int bx = (int) Math.floor(position.x), by = (int) Math.floor(position.y), bz = (int) Math.floor(position.z);
        int radius = unarmed ? 16 : 8;
        for (int x = bx - radius; x <= bx + radius; x++) for (int z = bz - radius; z <= bz + radius; z++) {
            for (int y = by - 1; y <= by + 1; y++) {
                int block = BotHookshot.blockAt(world, x, y, z);
                if (block <= 0) continue;
                BotMemory.Kind kind = BotMemory.Kind.CACHE;
                if (block != cache) {
                    if (!mining || unarmed) continue;
                    if (generator.interiors().ores().stream().anyMatch(v -> v.block() == block)) kind = BotMemory.Kind.ORE;
                    else {
                        if (y != by) continue;
                        var type = BlockType.getAssetMap().getAsset(block);
                        var gathering = type == null ? null : type.getGathering();
                        if (gathering == null || gathering.getBreaking() == null
                            || !"Woods".equals(gathering.getBreaking().getGatherType())) continue;
                        var resources = type.getItem() == null ? null : type.getItem().getResourceTypes();
                        if (resources == null || Arrays.stream(resources).noneMatch(r -> "Wood_Trunk".equals(r.id))) continue;
                        kind = BotMemory.Kind.WOOD;
                    }
                }
                var point = new Vector3d(x + .5, y + .5, z + .5);
                if (generator.isProtected(seed, x, y, z) || !BotHookshot.clear(world, eye, point, .7)) continue;
                memory.remember(kind, point, block, now);
            }
        }
    }

    static Vector3dc escapeSupplies(World world, Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                    Task task, double now, List<Vector3d> threats) {
        var bag = inventory(store, actor);
        if (instantSword != null && now >= task.harvestAt) {
            task.harvestAt = now + .7;
            var missing = CraftingManager.getInputMaterials(instantSword).stream().filter(m -> !bag.canRemoveMaterial(m)).toList();
            if (!missing.isEmpty() && gather(world, store, actor, position, bag, (short) -1, (short) -1, missing,
                    false, Detour.REARM, true, true) != null) return position;
        }
        var spot = task.memory.supplies(position, now, s -> (s.kind() == BotMemory.Kind.CACHE || s.kind() == BotMemory.Kind.WEAPON)
            && BotCombat.safePickup(position, s.point(), threats));
        if (spot == null) return null;
        var p = spot.point();
        if (spot.kind() == BotMemory.Kind.WEAPON) return p;
        return approachBlock(world, position, (int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()));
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
        return miningPower(tool, block) > 0;
    }

    private static double miningPower(ItemStack tool, BlockType block) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        var specs = ItemStack.isEmpty(tool) || tool.getItem().getTool() == null ? null : tool.getItem().getTool().getSpecs();
        if (breaking == null || specs == null) return 0;
        return Arrays.stream(specs).filter(spec -> breaking.getGatherType().equals(spec.getGatherType())
            && spec.getQuality() >= breaking.getQuality()).mapToDouble(spec -> spec.getPower()).max().orElse(0);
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
        if (bench != null && Arrays.stream(recipe.getBenchRequirement()).anyMatch(r -> r.id.equals(bench.getId())
                && r.requiredAugmentTags != null && r.requiredAugmentTags.length > 0)) {
            // Bots do not open the crafting UI, which normally refreshes nearby generators.
            BenchBlock.refreshGrantedAugmentTags(chunks, at, new Vector3i(site.x(), site.y() + 1, site.z()));
        }
        return bench != null && Arrays.stream(recipe.getBenchRequirement()).anyMatch(requirement ->
            (requirement.type == BenchType.Processing) == processing && requirement.id.equals(bench.getId())
                && requirement.requiredTierLevel <= state.getTierLevel()
                && (requirement.requiredAugmentTags == null || state.getGrantedAugmentTags().containsAll(List.of(requirement.requiredAugmentTags))));
    }

    private static Vector3dc craft(World world, Ref<EntityStore> actor, ItemContainer inventory, Vector3d position,
                                    Task task, double now, Detour detour) {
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
        if (now < task.finishes) {
            task.working = task.finishes - now <= .45;
            return position;
        }
        if (assemble(recipe, inventory)) {
            BotCombatLog.gear(actor, "craft", output(recipe));
            // A newly crafted tool can immediately unlock the previously stalled recipe.
            if (isPickaxe(output(recipe)) || recipe == hatchetRecipe) task.deferred = null;
            if (task.plan != null && task.plan.recipe() == recipe) {
                task.plan = null;
                task.reconsiderAt = now;
            }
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
                                         List<MaterialQuantity> reserved, Detour detour, Vector3dc from, Vector3dc approach) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return false;
        var chunks = at.getStore();
        var bench = chunks.getComponent(at, BenchBlock.getComponentType());
        var processor = chunks.getComponent(at, ProcessingBenchBlock.getComponentType());
        var state = chunks.getComponent(at, BlockModule.BlockStateInfo.getComponentType());
        if (bench == null || processor == null || state == null || processor.isActive() || !bench.getWindows().isEmpty()
            || processor.getItemContainer() == null || !processor.getItemContainer().isEmpty()) return false;
        var input = CraftingManager.getInputMaterials(recipe).getFirst();
        var product = recipe.getPrimaryOutput();
        int missing = reserved.stream().filter(m -> product.getItemId().equals(m.getItemId()))
            .mapToInt(m -> m.getQuantity() - inventory.countRemovableMaterial(m)).max().orElse(1);
        int runs = task.efficient ? Math.clamp((missing + product.getQuantity() - 1) / product.getQuantity(), 1, 4) : 1;
        ItemStack ore;
        ItemStack fuel;
        while (true) {
            ore = new ItemStack(input.getItemId(), input.getQuantity() * runs);
            fuel = enoughFuel(recipe, inventory, processor.getFuelContainer(), reserved, runs);
            if (fuel != null && inventory.canRemoveItemStack(ore) && processor.getInputContainer().canAddItemStack(ore)
                && (runs == 1 || detour.allows(from, approach, runs * recipe.getTimeSeconds()))) break;
            if (--runs == 0) return false;
        }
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
        task.expectedOutput = product.getItemId();
        task.expectedQuantity = product.getQuantity() * runs;
        task.loadedFuel = fuel;
        return true;
    }

    private static ItemStack enoughFuel(CraftingRecipe recipe, ItemContainer inventory, ItemContainer furnace,
                                        List<MaterialQuantity> reserved, int runs) {
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            var item = inventory.getItemStack(slot);
            if (ItemStack.isEmpty(item) || item.getItem().getFuelQuality() <= 0) continue;
            int amount = (int) Math.ceil((runs * recipe.getTimeSeconds() + .5) / item.getItem().getFuelQuality());
            if (amount < 1 || amount > item.getItem().getMaxStack()) continue;
            boolean spendsInputs = reserved.stream().filter(m -> useful(item.getItem(), List.of(m), false))
                .anyMatch(m -> inventory.countRemovableMaterial(m) - amount < m.getQuantity());
            if (spendsInputs) continue;
            var fuel = item.withQuantity(amount);
            if (inventory.canRemoveItemStack(fuel) && (furnace == null || furnace.canAddItemStack(fuel))) return fuel;
        }
        return null;
    }

    private static Vector3dc visitProcessor(World world, Ref<EntityStore> actor, ItemContainer inventory, Vector3d position, Task task, Detour detour, double now) {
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
                        if (processor.isActive() && stack.getQuantity() < task.expectedQuantity) return approach;
                        if (!inventory.canAddItemStack(stack)) return null;
                        outputs.moveItemStackFromSlot(slot, inventory);
                        // The furnace was empty when we loaded it. Two pieces of wood can also
                        // yield charcoal, which would prevent the next load of this same project.
                        // Residual heat can leave one or more of our fuel items unused.
                        var fuel = processor.getFuelContainer();
                        for (short index = 0; index < fuel.getCapacity(); index++) {
                            var rest = fuel.getItemStack(index);
                            if (!ItemStack.isEmpty(rest) && task.loadedFuel != null && rest.isStackableWith(task.loadedFuel)
                                && rest.getQuantity() <= task.loadedFuel.getQuantity() && inventory.canAddItemStack(rest)) {
                                fuel.moveItemStackFromSlot(index, inventory);
                                break;
                            }
                        }
                        for (short extra = 0; extra < outputs.getCapacity(); extra++) {
                            var residue = outputs.getItemStack(extra);
                            if (!ItemStack.isEmpty(residue) && "Ingredient_Charcoal".equals(residue.getItemId())
                                && inventory.canAddItemStack(residue)) outputs.moveItemStackFromSlot(extra, inventory);
                        }
                        task.progressAt = now;
                        BotCombatLog.gear(actor, "smelt", task.expectedOutput);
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
