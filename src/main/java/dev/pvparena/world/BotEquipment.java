package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.ItemResourceType;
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
            // CraftingManager requires a matching bench, including explicit Fieldcraft for hand crafting.
            .filter(r -> r.getBenchRequirement() != null && r.getBenchRequirement().length > 0)
            .filter(r -> !r.isKnowledgeRequired() && r.getRequiredMemoriesLevel() <= 1 && r.getPrimaryOutput() != null
                && r.getPrimaryOutput().getItemId() != null).toList();
        gear = recipes.stream().filter(r -> isGear(output(r)) || CRUDE_ARROW.equals(output(r)) || BotRunes.core(output(r)))
            .sorted(Comparator.comparingInt((CraftingRecipe r) -> rank(new ItemStack(r.getPrimaryOutput().getItemId()))).reversed()
                .thenComparing(CraftingRecipe::getId)).toList();
        instantSword = gear.stream().filter(r -> output(r).equals(BASIC_WEAPON) && fieldcraft(r)
            && r.getTimeSeconds() == 0 && !CraftingManager.getInputMaterials(r).isEmpty()).findFirst().orElse(null);
        basicPick = gear.stream().filter(r -> output(r).equals(BASIC_PICKAXE) && fieldcraft(r)).findFirst().orElse(null);
        hatchetRecipe = recipes.stream().filter(r -> output(r).equals(BASIC_HATCHET) && fieldcraft(r)).findFirst().orElse(null);
        // The furnace also accepts metals with no use in any recipe these bots can make.
        // Derive demand from loaded assets so a new recipe can make a material useful again.
        var ingredients = new HashSet<String>();
        for (var recipe : gear) {
            for (var input : CraftingManager.getInputMaterials(recipe)) {
                if (input.getItemId() != null) ingredients.add(input.getItemId());
            }
        }
        var processors = new HashMap<String, CraftingRecipe>();
        recipes.stream().filter(r -> ingredients.contains(output(r)))
            .filter(r -> (r.getPrimaryOutput().getItemId().startsWith("Ingredient_Bar_")
                || r.getPrimaryOutput().getItemId().startsWith("Ingredient_Leather_"))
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

    private static final int MAX_RUNS = 4;
    private static final Map<String, Integer> LATE_WEAPON_SUPPLIES = Map.of(
        "Ingredient_Leather_Heavy", 3,
        "Ingredient_Fabric_Scrap_Cindercloth", 3,
        "Ingredient_Fabric_Scrap_Shadoweave", 3);

    static final class Task {
        BotMemory memory;
        boolean efficient;
        boolean working;
        boolean preparing;
        boolean metalTrip;
        double stockCheckAt;
        int lastMetalStock;
        double hintsAt;
        Vector3dc hintsOrigin;
        List<IslandWorldGenerator.WorkshopHint> hints = List.of();
        double expeditionUntil;
        double expeditionAgain;
        double surveyAt;
        double workshopSurveyAt;
        Arena surveyWorkshop;
        double surveyWorkshopUntil;
        final Map<Arena, Double> triedWorkshops = new HashMap<>();
        List<Arena> distantWorkshops = List.of();
        Vector3dc surveyGoal;
        Vector3dc potGoal;
        double potUntil;
        BotMemory.Spot vein;
        MaterialQuantity finishMetal;
        double surveyUntil;
        double harvestAt;
        double pickupUntil;
        double upgradeScanAt;
        Plan plan;
        String deferred;
        double retryAt;
        final Map<String, Double> scarceUntil = new HashMap<>();

        int missingCount;
        double progressAt;
        final Map<Arena, Double> closestApproach = new HashMap<>();

        double reconsiderAt;
        List<Arena> workshops = List.of();
        CraftingRecipe recipe;
        Arena workshop;
        double finishes;
        double craftRemaining = -1;
        double workshopDeadline;
        private double bestWorkshopDistance;
        private final Map<Arena, Integer> workshopTimeouts = new HashMap<>();

        boolean refreshHints(Vector3dc position, double now) {
            // Recheck after a long walk or a crystal trip, but never on every decision.
            if (now < hintsAt && (now < hintsAt - 35 || hintsOrigin == null
                || position.distanceSquared(hintsOrigin) < 64 * 64)) return false;
            hintsAt = now + 45;
            hintsOrigin = new Vector3d(position);
            return true;
        }

        boolean workshopTimedOut(Vector3dc position, double now) {
            double distance = position.distance(workshop.x() + .5, workshop.y() + 1, workshop.z() + .5);
            if (workshopDeadline == 0) {
                bestWorkshopDistance = distance;
                workshopDeadline = now + Math.clamp(30 + distance / 2, 45, 155);
            } else if (distance <= bestWorkshopDistance - 8) {
                // Only new ground counts. Walking back and forth cannot keep the trip alive.
                bestWorkshopDistance = distance;
                workshopDeadline = Math.max(workshopDeadline, now + 20);
            }
            if (now < workshopDeadline || finishes > 0) return false;
            int failures = workshopTimeouts.merge(workshop, 1, (n, one) -> Math.min(3, n + one));
            triedWorkshops.put(workshop, now + 90 * (1 << (failures - 1)));
            return true;
        }

        void reachedWorkshop(Arena site) {
            workshopTimeouts.remove(site);
            triedWorkshops.remove(site);
        }

        Arena processorGoal;
        Arena busyFurnace;
        double retryFurnaceUntil;
        double queueLimit;
        float observedProgress;

        void missedLoot(String id, double now) {
            // Linen is guaranteed in ordinary maze pots. Other advanced drops are random.
            if (id != null && PotionLoot.isAdvancedMaterial(id) && !"Ingredient_Fabric_Scrap_Linen".equals(id)) {
                // The ingredient replaces the generic recipe timeout so finding it can unlock the plan immediately.
                deferred = null;
                scarceUntil.put(id, now + 120);
            }
        }

        boolean waitingForLoot(String id, int deficit, double now) {
            return deficit > 0 && now < scarceUntil.getOrDefault(id, 0.0);
        }

        void watchProcessor(Arena site, double now, float progress) {
            if (!site.equals(busyFurnace)) {
                busyFurnace = site;
                retryFurnaceUntil = now + 42;
                queueLimit = now + 68;
            } else if (Float.isFinite(progress) && Float.isFinite(observedProgress) && progress != observedProgress) {
                // Leave time for the last item and collection, without waiting through a second batch.
                retryFurnaceUntil = Math.min(queueLimit, Math.max(retryFurnaceUntil, now + 10));
            }
            observedProgress = progress;
        }

        Ref<ChunkStore> furnace;
        Arena furnaceSite;
        String expectedOutput;
        int expectedQuantity;
        ItemStack loadedFuel;
        double gatherWoodUntil;
        private float lastBatchProgress = Float.NaN;
        private int lastBatchOutput = -1;
        private double batchIdleSince;
        private double lastObservation;
        Vector3dc exploration;
        Vector3dc previousExploration;
        double exploreUntil;

        boolean canTopUp(int runs, int wanted, double now) {
            if (runs <= 0 || runs >= Math.min(MAX_RUNS, wanted)) return false;
            if (gatherWoodUntil == 0) gatherWoodUntil = now + 8;
            return now < gatherWoodUntil;
        }

        // Compare consecutive local observations. A return from combat is a new observation.
        boolean stalledBatch(float progress, int output, double now) {
            if (now - lastObservation > 5 || lastBatchOutput != output || Float.compare(progress, lastBatchProgress) != 0) {
                lastBatchOutput = output;
                lastBatchProgress = progress;
                batchIdleSince = now;
            }
            lastObservation = now;
            return now - batchIdleSince >= 45;
        }

        void clearBatch() {
            furnace = null;
            furnaceSite = null;
            expectedOutput = null;
            expectedQuantity = 0;
            loadedFuel = null;
            lastBatchOutput = -1;
        }

        Arena workshopGoal(Vector3dc goal) {
            if (!metalTrip && furnaceSite == null) return null;
            var site = furnaceSite != null ? furnaceSite : recipe != null ? workshop : processorGoal;
            return site != null && goal.distanceSquared(site.x() + .5, site.y() + 1, site.z() + .5) <= 36
                ? site : null;
        }

        void approachProcessor(Arena site, Vector3dc from, double now) {
            if (!metalTrip) return;
            double distance = from.distance(site.x() + .5, site.y() + 1, site.z() + .5);
            var previous = closestApproach.putIfAbsent(site, distance);
            if (previous != null && previous - distance >= 8) {
                closestApproach.put(site, distance);
                progressAt = now;
            }
        }

        void resumeFurnace(Task previous) {
            if (previous.furnace == null || !previous.furnace.isValid()) return;
            furnace = previous.furnace;
            furnaceSite = previous.furnaceSite;
            expectedOutput = previous.expectedOutput;
            expectedQuantity = previous.expectedQuantity;
            loadedFuel = previous.loadedFuel;
        }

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
            workshopDeadline = 0;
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
        reachedPot(task, position);
        var inventory = inventory(store, actor);
        store.ensureComponent(actor, InventoryComponent.Armor.getComponentType());
        if (gear.isEmpty()) refreshRecipes();
        equip(store, actor);
        boolean unarmed = !hasMelee(store, actor);
        if (unarmed) {
            if (task.plan != null && !isMelee(output(task.plan.recipe()))) {
                task.plan = null;
                task.clearCraft();
                task.reconsiderAt = now;
            }
        }
        if (!unarmed && task.furnace != null) {
            var target = visitProcessor(world, actor, inventory, position, task, detour, now);
            if (target != null || task.furnace != null) return target;
        }
        if (task.recipe != null) {
            var target = craft(world, actor, inventory, position, task, now, detour);
            if (target != null || task.recipe != null) return target;
            equip(store, actor);
        }
        // A nearby bench can suggest an expensive recipe before we have mined anything.
        // Reassess that guess as the first batch comes in, before committing to a trip.
        if (mining && !unarmed && now >= task.stockCheckAt
            && (task.plan == null || output(task.plan.recipe()).startsWith("Armor_Wood_")
                || (!task.metalTrip && usesMetal(task.plan.recipe())
                    && !inventory.canRemoveMaterials(CraftingManager.getInputMaterials(task.plan.recipe()))))) {
            task.stockCheckAt = now + 2;
            int stock = 0;
            for (var process : processing.values()) {
                if (tanning(process)) continue;
                int units = smeltable(inventory, process) + inventory.countRemovableMaterial(process.getPrimaryOutput());
                if (units >= 3) stock += units;
            }
            boolean changed = stock != task.lastMetalStock;
            task.lastMetalStock = stock;
            if (stock > 0) {
                boolean refresh = task.refreshHints(position, now);
                if (refresh) {
                    var gen = (IslandWorldGenerator) world.getChunkStore().getGenerator();
                    task.hints = gen.workshopHints((int) world.getWorldConfig().getSeed(), position, 360);
                }
                if (changed || refresh) {
                    task.plan = null;
                    task.reconsiderAt = now;
                }
            }
        }
        if (task.plan != null && !needsItem(store, actor, inventory, output(task.plan.recipe()), mining, ranged)) {
            task.plan = null;
            task.reconsiderAt = now;
        }
        if (task.plan != null) {
            int missing = remainingWork(inventory, CraftingManager.getInputMaterials(task.plan.recipe()), mining);
            if (task.plan.prerequisite() != null) missing += shortage(inventory, CraftingManager.getInputMaterials(task.plan.prerequisite()));
            if (missing < task.missingCount) {
                task.progressAt = now;
                task.missingCount = missing;
                task.reconsiderAt = now + 20;
            } else if (missing > 0 && now >= task.expeditionUntil && now - task.progressAt >= (task.metalTrip ? 100 : task.surveyGoal == null ? 28 : 50)) {
                deferPlan(actor, inventory, task, mining, now);
                abandonSurvey(task, now);
                task.plan = null;
                task.reconsiderAt = now;
            }
        }
        if (task.plan == null && now >= task.reconsiderAt) {
            task.workshops = armed(store, actor) ? nearbyWorkshops(world, position, 40) : List.of();
            if (!unarmed) task.workshops = task.memory.workshops(position, task.workshops);
            if (now >= task.retryAt) task.deferred = null;
            task.triedWorkshops.values().removeIf(until -> until <= now);
            task.closestApproach.clear();
            task.gatherWoodUntil = 0;
            task.processorGoal = null;
            task.busyFurnace = null;
            task.plan = choosePlan(world, store, actor, inventory, position, task, mining, ranged, detour, now);
            task.progressAt = now;
            task.missingCount = Integer.MAX_VALUE;
            task.metalTrip = task.plan != null && !task.hints.isEmpty() && usesMetal(task.plan.recipe());
            if (task.metalTrip) {
                task.expeditionUntil = now;
                clearSurvey(task);
            }
            task.reconsiderAt = now + (task.plan == null ? 3 : 20);
            task.exploration = null;
            if (task.plan != null) BotCombatLog.gear(actor, "plan", output(task.plan.recipe()));
        }

        var plan = task.plan;
        // A wooden upgrade must not keep a miner on the surface until every slot is full.
        if (mining && !unarmed && (plan == null || output(plan.recipe()).startsWith("Armor_Wood_"))
            && best(inventory, BotEquipment::isPickaxe) >= 0 && detour.allows(position, position, 10)) {
            if (now >= task.expeditionAgain && world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands
                && !islands.interiors().ores().isEmpty()) {
                task.expeditionUntil = now + 55;
                task.expeditionAgain = now + 80;
                clearSurvey(task);
                task.surveyAt = now;
            }
            if (now < task.expeditionUntil) {
                var goal = survey(world, store, actor, position, task, inventory, now, detour);
                if (goal != null) return goal;
            }
        }
        if (plan == null) {
            var drop = dropTarget(store, actor, inventory, position, 18, List.of(), false, mining, ranged, detour);
            if (drop != null && drop != position) return drop;
            if (unarmed || !mining || now < task.expeditionUntil) return drop;
            return survey(world, store, actor, position, task, inventory, now, detour);
        }
        // A tool is a subgoal. Keep the final recipe and bench across harvesting/combat.
        if (plan.prerequisite() != null && (!mining || best(inventory, BotEquipment::isPickaxe) >= 0)) {
            plan = new Plan(plan.recipe(), plan.bench());
            task.plan = plan;
            task.progressAt = now;
            task.missingCount = Integer.MAX_VALUE;
        }
        var next = plan.prerequisite() == null ? plan.recipe() : plan.prerequisite();
        var inputs = CraftingManager.getInputMaterials(next);
        if (!inventory.canRemoveMaterials(inputs) && mining && !unarmed && task.preparing
            && now - task.progressAt >= 9 && !isPickaxe(output(next))
            && inputs.stream().noneMatch(input -> input.getItemId() != null && processing.containsKey(input.getItemId()))) {
            var expedition = survey(world, store, actor, position, task, inventory, now, detour);
            if (expedition != null) return expedition;
        }
        if (inventory.canRemoveMaterials(inputs)) {
            task.recipe = next;
            task.workshop = plan.prerequisite() == null ? plan.bench() : null;
            if (task.workshop != null && task.metalTrip && detour.arena() == null) {
                var closer = finishingBench(world, position, task, now);
                if (!closer.equals(task.workshop)) {
                    task.workshop = closer;
                    task.plan = new Plan(next, closer);
                    BotCombatLog.gear(actor, "redirect", output(next));
                }
            }
            var destination = craft(world, actor, inventory, position, task, now, detour);
            if (task.recipe == null) equip(store, actor);
            return destination;
        }

        var missing = new ArrayList<MaterialQuantity>();
        CraftingRecipe smelt = null;
        boolean seekLoot = false;
        for (var material : inputs) {
            if (inventory.canRemoveMaterial(material)) continue;
            missing.add(material);
            var process = material.getItemId() == null ? null : processing.get(material.getItemId());
            if (process != null && mining) {
                var ores = CraftingManager.getInputMaterials(process);
                int available = smeltable(inventory, process);
                int needed = material.getQuantity() - inventory.countRemovableMaterial(material);
                if (available * process.getPrimaryOutput().getQuantity() < needed) {
                    missing.addAll(ores);
                    seekLoot |= mayFindInPot(world, material) || mayFindInPot(world, ores.getFirst());
                }
                if (smelt == null && available > 0) smelt = process;
            } else seekLoot |= mayFindInPot(world, material);
        }
        // Finish gathering a batch within reach before leaving the vein for a processor.
        if (mining && smelt != null && missing.stream().anyMatch(m -> m.getItemId() != null
                && (m.getItemId().startsWith("Ore_") || mayFindInPot(world, m)))) {
            var nearby = dropTarget(store, actor, inventory, position, 8, missing, false, true, ranged, detour);
            if (nearby != null) return nearby;
            var local = gather(world, store, actor, position, inventory, best(inventory, BotEquipment::isPickaxe),
                (short) -1, missing, false, detour, false, false);
            if (local != null) {
                task.working = local == position;
                return local;
            }
        }
        short hatchet = mining ? best(inventory, id -> id.startsWith("Tool_Hatchet_")) : -1;
        int batch = 0;
        if (smelt != null) {
            var process = smelt;
            var product = process.getPrimaryOutput();
            int deficit = inputs.stream().filter(m -> product.getItemId().equals(m.getItemId()))
                .mapToInt(m -> m.getQuantity() - inventory.countRemovableMaterial(m)).max().orElse(1);
            int stock = smeltable(inventory, process);
            batch = processingRuns(deficit, product.getQuantity(), stock,
                runs -> tanning(process) || enoughFuel(process, inventory, null, inputs, runs) != null);
            // A nearby trunk can cover both the final recipe and a larger batch. Even a
            // recipe that needs no wood can save multiple stops at the furnace this way.
            if (hatchet >= 0 && !seekLoot && !tanning(process)
                && task.canTopUp(batch, Math.min(stock, Math.ceilDiv(deficit, product.getQuantity())), now)) {
                var wood = missing.stream().filter(m -> "Wood_Trunk".equals(m.getResourceTypeId())).toList();
                var nearby = dropTarget(store, actor, inventory, position, 8, wood, wood.isEmpty(), mining, ranged, detour);
                if (nearby != null) return nearby;
                var tree = gather(world, store, actor, position, inventory, (short) -1, hatchet, wood, wood.isEmpty(), detour, false, false);
                if (tree != null) {
                    task.working = tree == position;
                    return tree;
                }
            }
        }
        boolean fuel = smelt != null && batch == 0;
        // Pack fuel locally before going to a maze that may have no trees.
        if (task.metalTrip && seekLoot) smelt = null;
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
        if (smelt == null || fuel) task.processorGoal = null;
        if (smelt != null && !fuel) {
            var furnaces = new LinkedHashSet<Arena>();
            for (var site : task.workshops) if (matchesBench(world, site, smelt, true)) furnaces.add(site);
            if (task.metalTrip) {
                for (var hint : task.hints) {
                    if (accepts(hint, smelt)) furnaces.add(hint.site());
                }
            }
            var stops = new ArrayList<>(furnaces);
            var previous = task.processorGoal;
            if (task.metalTrip && stops.size() > 1) {
                // Order the first leg by the current position and the next ingredient's workshop.
                // Keep a viable destination even after another processor's retry delay expires.
                var nextStop = nextWorkshop(task, inventory, inputs, smelt, now);
                stops.sort(Comparator.comparingDouble(site -> processorCost(position, site, nextStop, previous)));
            }
            task.processorGoal = null;
            for (var furnace : stops) {
                if (task.triedWorkshops.getOrDefault(furnace, 0.) > now) continue;
                var point = new Vector3d(furnace.x() + .5, furnace.y() + 1, furnace.z() + .5);
                if (task.metalTrip && BotHookshot.blockAt(world, furnace.x(), furnace.y() + 1, furnace.z()) < 0) {
                    if (detour.allows(position, point, smelt.getTimeSeconds() * batch)) {
                        task.processorGoal = furnace;
                        task.approachProcessor(furnace, position, now);
                        return point;
                    }
                    continue;
                }
                if (!matchesBench(world, furnace, smelt, true)) continue;
                var target = adjacent(world, furnace, position);
                if (target == null || !detour.allows(position, target, smelt.getTimeSeconds() + plan.recipe().getTimeSeconds())) continue;
                task.approachProcessor(furnace, position, now);
                if (!availableProcessor(world, furnace)) {
                    if (task.metalTrip) {
                        // One batch often finishes before a round trip to a different island.
                        float progress = position.distanceSquared(point) <= 64 ? processorProgress(world, furnace) : Float.NaN;
                        task.watchProcessor(furnace, now, progress);
                        if (now < task.retryFurnaceUntil && detour.allows(position, target, task.retryFurnaceUntil - now
                            + smelt.getTimeSeconds() * batch)) {
                            task.processorGoal = furnace;
                            return target;
                        }
                        task.triedWorkshops.put(furnace, now + 35);
                        task.busyFurnace = null;
                    }
                    continue;
                }
                if (position.distanceSquared(target) > 5) {
                    task.processorGoal = furnace;
                    return target;
                }
                if (loadProcessor(world, inventory, furnace, smelt, task, inputs, detour, position, target, batch)) {
                    task.busyFurnace = null;
                    if (task.loadedFuel != null) BotCombatLog.gear(actor, "fuel", task.loadedFuel.getItemId());
                    else BotCombatLog.gear(actor, "tan_start", output(smelt));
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
        if (task.metalTrip && (fuel || (smelt == null && !seekLoot))) {
            var gen = (IslandWorldGenerator) world.getChunkStore().getGenerator();
            for (var shaft : gen.botShafts((int) world.getWorldConfig().getSeed(), position)) {
                if (Math.hypot(shaft.x() - position.x, shaft.z() - position.z) > 26 || !shaft.needsExit(position.y)) continue;
                var exit = new Vector3d(shaft.x() - .5, shaft.outside(), shaft.z() + .5);
                if (detour.allows(position, exit, 5)) return exit;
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
                && !task.memory.blocked(s.point(), now) && budget.allows(position, s.point(), 2));
            if (spot != null) return spot.point();
        } else if (seekLoot) {
            var loot = ((IslandWorldGenerator) world.getChunkStore().getGenerator()).loot();
            var known = rememberedPot(task, position, now, loot, detour);
            if (known != null) return known;
        }
        if (basic || (task.metalTrip && (fuel || missing.stream().anyMatch(m -> "Ingredient_Fibre".equals(m.getItemId()))))) {
            var cache = starterSurvey(world, position, task, now, detour);
            if (cache != null) return cache;
        }
        boolean prospect = pickaxe >= 0 && missing.stream().anyMatch(m -> m.getItemId() != null && processing.containsKey(m.getItemId()));
        if (prospect || seekLoot) {
            var expedition = prospect(world, actor, position, task, now, detour, seekLoot,
                prospect ? inventory.getItemStack(pickaxe) : null, missing);
            if (expedition != null) return expedition;
        }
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

    private static void deferPlan(Ref<EntityStore> actor, ItemContainer inventory, Task task, boolean mining, double now) {
        task.deferred = output(task.plan.recipe());
        task.retryAt = now + 40;
        BotCombatLog.gear(actor, "defer", task.deferred);
        for (var input : CraftingManager.getInputMaterials(task.plan.recipe())) {
            String id = input.getItemId();
            int deficit = input.getQuantity() - inventory.countRemovableMaterial(input);
            if (deficit <= 0) continue;
            var process = id == null || !mining ? null : processing.get(id);
            if (processableUnits(inventory, process) >= deficit) continue;
            BotCombatLog.gear(actor, "missing", id == null ? input.getResourceTypeId() : id);
            if (mining) task.missedLoot(id, now);
        }
    }

    private static int processableUnits(ItemContainer inventory, CraftingRecipe process) {
        return process == null ? 0 : smeltable(inventory, process) * process.getPrimaryOutput().getQuantity();
    }

    private static int remainingWork(ItemContainer inventory, List<MaterialQuantity> inputs, boolean mining) {
        int remaining = 0;
        for (var input : inputs) {
            int missing = Math.max(0, input.getQuantity() - inventory.countRemovableMaterial(input));
            var process = !mining || input.getItemId() == null ? null : processing.get(input.getItemId());
            remaining += missing * 2;
            remaining -= Math.min(missing, processableUnits(inventory, process));
        }
        return remaining;
    }

    private static int shortage(ItemContainer inventory, List<MaterialQuantity> inputs) {
        return inputs.stream().mapToInt(m -> Math.max(0, m.getQuantity() - inventory.countRemovableMaterial(m))).sum();
    }

    private static boolean accepts(IslandWorldGenerator.WorkshopHint hint, CraftingRecipe recipe) {
        return recipe.getBenchRequirement() != null && Arrays.stream(recipe.getBenchRequirement())
            .anyMatch(r -> r.id.equals(hint.bench()) && r.requiredTierLevel <= hint.tier());
    }

    private static Plan choosePlan(World world, Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory,
                                   Vector3dc position, Task task, boolean mining, boolean ranged, Detour detour, double now) {
        task.finishMetal = null;
        var workshops = task.workshops;
        boolean unarmed = best(inventory, BotEquipment::isMelee) < 0;
        boolean needsPickaxe = mining && best(inventory, BotEquipment::isPickaxe) < 0;
        String essential = unarmed ? BASIC_WEAPON : null;
        if (essential != null) {
            for (var recipe : gear) {
                if (output(recipe).equals(essential) && fieldcraft(recipe)) return new Plan(recipe, null);
            }
        }
        if (needsPickaxe && basicPick != null && !BASIC_PICKAXE.equals(task.deferred)
            && detour.allows(position, position, 12)) return new Plan(basicPick, null);
        var oreAccess = new HashMap<CraftingRecipe, Double>();
        var supplies = visibleMaterials(store, position, inventory, detour);
        short pickaxe = mining ? best(inventory, BotEquipment::isPickaxe) : -1;
        ItemStack tool = pickaxe < 0 ? null : inventory.getItemStack(pickaxe);
        var pickRecipe = needsPickaxe ? basicPick : null;
        var plannedPick = pickRecipe == null ? tool : new ItemStack(BASIC_PICKAXE);
        var armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType());
        Plan bestPlan = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        Plan miningUpgrade = null;
        double upgradeCost = Double.POSITIVE_INFINITY;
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
            int unmined = 0;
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
                // A different recipe needing the same rare drop would restart the same fruitless trip.
                if (task.waitingForLoot(id, deficit, now) && processableUnits(inventory, process) < deficit) {
                    impossible = true;
                    break;
                }
                double seconds = process == null ? Double.POSITIVE_INFINITY : oreAccess.computeIfAbsent(process, candidate -> {
                    var ingredient = CraftingManager.getInputMaterials(candidate).getFirst();
                    boolean hideInPot = tanning(candidate) && mayFindInPot(world, ingredient);
                    if (workshops.stream().noneMatch(site -> matchesBench(world, site, candidate, true))
                        && ((!hideInPot && smeltable(inventory, candidate) == 0) || task.hints.stream().noneMatch(h -> accepts(h, candidate)
                            && !task.triedWorkshops.containsKey(h.site())))) return Double.POSITIVE_INFINITY;
                    if (tanning(candidate)) {
                        return hideInPot || inventory.countRemovableMaterial(ingredient) + supplies.getOrDefault(ingredient.getItemId(), 0) > 0
                            ? candidate.getTimeSeconds() + 6 : Double.POSITIVE_INFINITY;
                    }
                    return oreSeconds(world, inventory, plannedPick, candidate, task.efficient);
                });
                if (Double.isFinite(seconds)) {
                    if (!tanning(process)) barsNeeded += deficit;
                    var ores = CraftingManager.getInputMaterials(process);
                    int available = smeltable(inventory, process);
                    if (!tanning(process)) unmined += Math.max(0, deficit - available);
                    stocked += Math.min(deficit, available);
                    boolean ready = available > 0;
                    boolean visible = !tanning(process) && task.memory.supplies(position, now, spot -> {
                        if (spot.kind() != BotMemory.Kind.ORE) return false;
                        var block = BlockType.getAssetMap().getAsset(spot.block());
                        if (block == null || !canMine(plannedPick, block)) return false;
                        var drop = block.getGathering().getBreaking();
                        return usefulDrop(drop.getItemId(), drop.getDropListId(), ores, false);
                    }) != null;
                    knownSource |= ready || visible;
                    needsTool |= !tanning(process) && pickRecipe != null && available < deficit;
                    if (task.efficient) {
                        int stored = Math.min(available, deficit);
                        miningSeconds += stored * process.getTimeSeconds() + (deficit - stored) * seconds;
                    } else {
                        miningSeconds += seconds * deficit;
                    }
                } else if (!mayFindInPot(world, material)) {
                    impossible = true;
                    break;
                }
            }
            if (impossible) continue;
            // A workshop hint requires enough metal for the entire trip. Until then,
            // keep looking for the last one or two units of the best eligible weapon.
            if (task.finishMetal == null && tool != null && isMelee(output) && missing.size() == 1
                && nearBatch(barsNeeded, stocked, detour) && knownWorkshop(world, task, recipe, false)) {
                task.finishMetal = missing.getFirst();
            }
            if (needsTool) {
                if (!knownSource) continue;
                miningSeconds += pickRecipe.getTimeSeconds() + 1 + 1.5 * shortage(inventory, CraftingManager.getInputMaterials(pickRecipe));
            }
            Arena bench = null;
            if (!fieldcraft(recipe)) {
                for (var site : workshops) {
                    if (task.triedWorkshops.containsKey(site) || !matchesBench(world, site, recipe, false)
                        || adjacent(world, site, position) == null) continue;
                    bench = site;
                    break;
                }
                if (bench == null && mining && !task.hints.isEmpty()
                    && usesMetal(recipe)
                    && inputs.stream().allMatch(m -> canSupplyTrip(world, inventory, m))) {
                    for (var hint : task.hints) {
                        if (!accepts(hint, recipe) || task.triedWorkshops.containsKey(hint.site())) continue;
                        var a = hint.site();
                        if (BotHookshot.blockAt(world, a.x(), a.y() + 1, a.z()) >= 0 && !matchesBench(world, a, recipe, false)) continue;
                        bench = a;
                        break;
                    }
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
                if (input.getItemId() == null || !input.getItemId().startsWith("Ingredient_Bar_")
                    || !processing.containsKey(input.getItemId())) continue;
                int owned = inventory.countRemovableMaterial(input);
                if (stocked > 0) owned += smeltable(inventory, processing.get(input.getItemId()));
                double fraction = Math.min(1, (double) owned / input.getQuantity());
                metalProgress = Math.max(metalProgress, fraction);
            }
            // Completing an investment in metal is often cheaper than replacing its wood or fibre afterwards.
            double score = priority + Math.min(15, item.getItemLevel()) * .25 + metalProgress * 15 - shortage * .8 - trip * .1;
            score += batchValue(metalProgress, unmined);
            var via = bench == null ? position : new Vector3d(bench.x() + .5, bench.y() + 1, bench.z() + .5);
            if (!detour.allows(position, via, recipe.getTimeSeconds() + 1 + (shortage - stocked) * 1.5 + miningSeconds)) continue;
            if (BotRunes.core(output)) {
                String preferred = canShoot(store, actor, ranged) ? BotRunes.ENRAGE : BotRunes.POISON;
                if (preferred.equals(output)) score += 5;
                if (shortage == 0) score += 35;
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
            if (!task.hints.isEmpty() && metalProgress == 1 && (isMelee(output) || item.getArmor() != null)) score += 45;
            if (needsPickaxe && BASIC_PICKAXE.equals(output)) score += 25;
            // Reserve the intermediate metal for a tool if it opens a known route to better gear.
            if (isPickaxe(output) && tool != null && (shortage == 0 || knownSource || onGround == shortage)) {
                if (unlocksUpgrade(world, store, actor, inventory, position, task, now, tool, recipe, detour, miningSeconds)) {
                    score += toolPriority(miningSeconds);
                }
                // Once armed, reserve a complete kit for a pick that can mine a new metal.
                // Requiring the final weapon's rare cloth up front can otherwise strand us
                // with spare armor but no way to mine its upgrade.
                double cost = miningSeconds + recipe.getTimeSeconds() + trip / 3;
                if (cost < upgradeCost && canInvestInPick(rank(InventoryComponent.getItemInHand(store, actor)),
                        shortage, stocked, detour) && opensOre(world, task, tool, new ItemStack(output))) {
                    upgradeCost = cost;
                    miningUpgrade = new Plan(recipe, bench);
                }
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
        return miningUpgrade != null ? miningUpgrade : bestPlan;
    }

    static boolean canInvestInPick(int weaponLevel, int shortage, int processable, Detour detour) {
        return weaponLevel >= 10 && shortage == processable && detour.arena() == null;
    }

    static boolean nearBatch(int barsNeeded, int stocked, Detour detour) {
        return detour.arena() == null && stocked > 0 && barsNeeded > stocked && barsNeeded - stocked <= 2;
    }

    private static boolean opensOre(World world, Task task, ItemStack current, ItemStack next) {
        var terrain = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        for (var ore : terrain.interiors().ores()) {
            var block = BlockType.getAssetMap().getAsset(ore.block());
            if (block == null || canMine(current, block) || !canMine(next, block)) continue;
            var drop = block.getGathering().getBreaking();
            for (var process : processing.values()) {
                if (!tanning(process) && usefulDrop(drop.getItemId(), drop.getDropListId(),
                    CraftingManager.getInputMaterials(process), false) && knownWorkshop(world, task, process, true)) return true;
            }
        }
        return false;
    }

    static double finishingCost(Vector3dc from, Arena site) {
        // A vertical gap often requires stairs, a bridge, or another crystal trip.
        return from.distance(site.x() + .5, site.y() + 1, site.z() + .5)
            + 3 * Math.abs(from.y() - site.y() - 1);
    }

    private static Arena finishingBench(World world, Vector3d position, Task task, double now) {
        var chosen = task.workshop;
        if (position.distanceSquared(chosen.x() + .5, chosen.y() + 1, chosen.z() + .5) <= 32 * 32) return chosen;
        // The furnace or tannery can be several islands from where the recipe was selected.
        // Compare once, before any crafting time has been spent at the original bench.
        var terrain = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        if (task.refreshHints(position, now)) task.hints = terrain.workshopHints(seed, position, 360);
        var candidates = new LinkedHashSet<Arena>();
        for (var site : task.memory.workshops(position, nearbyWorkshops(world, position, 40))) {
            if (matchesBench(world, site, task.recipe, false)) candidates.add(site);
        }
        for (var hint : task.hints) if (accepts(hint, task.recipe)) candidates.add(hint.site());
        candidates.remove(chosen);
        var start = BotHookshot.site(position);
        double best = finishingCost(position, chosen) - 12;
        for (var candidate : candidates.stream().filter(c -> task.triedWorkshops.getOrDefault(c, 0.) <= now)
                .sorted(Comparator.comparingDouble(c -> finishingCost(position, c))).limit(4).toList()) {
            double cost = finishingCost(position, candidate);
            if (cost >= best) break;
            if (BotHookshot.blockAt(world, candidate.x(), candidate.y() + 1, candidate.z()) >= 0
                && (!matchesBench(world, candidate, task.recipe, false) || adjacent(world, candidate, position) == null)) continue;
            var destination = new Vector3d(candidate.x() + .5, candidate.y() + 1, candidate.z() + .5);
            cost += IslandWorldGenerator.bridgeDetour(terrain.scatter(), seed, terrain.connectIslands(), start, destination);
            if (cost < best) {
                best = cost;
                chosen = candidate;
            }
        }
        return chosen;
    }

    static double processorCost(Vector3dc position, Arena site, Arena next, Arena previous) {
        if (site.equals(previous)) return -1;
        double cost = position.distance(site.x() + .5, site.y() + 1, site.z() + .5);
        if (next != null) {
            double onward = Math.hypot(next.x() - site.x(), next.z() - site.z());
            cost += .35 * Math.hypot(onward, next.y() - site.y());
        }
        return cost;
    }

    private static Arena nextWorkshop(Task task, ItemContainer inventory, List<MaterialQuantity> inputs,
                                      CraftingRecipe current, double now) {
        for (var input : inputs) {
            if (input.getItemId() == null || inventory.canRemoveMaterial(input)) continue;
            var process = processing.get(input.getItemId());
            if (process == null || process == current || smeltable(inventory, process) == 0) continue;
            for (var hint : task.hints) {
                if (accepts(hint, process) && task.triedWorkshops.getOrDefault(hint.site(), 0.) <= now) return hint.site();
            }
        }
        return task.plan.bench();
    }

    private static boolean usesMetal(CraftingRecipe recipe) {
        return CraftingManager.getInputMaterials(recipe).stream()
            .anyMatch(m -> m.getItemId() != null && m.getItemId().startsWith("Ingredient_Bar_"));
    }

    private static boolean canSupplyTrip(World world, ItemContainer inventory, MaterialQuantity material) {
        if (inventory.canRemoveMaterial(material) || gatherable(material, true) || mayFindInPot(world, material)) return true;
        var process = material.getItemId() == null ? null : processing.get(material.getItemId());
        if (process == null) return false;
        if (tanning(process) && mayFindInPot(world, CraftingManager.getInputMaterials(process).getFirst())) return true;
        return inventory.countRemovableMaterial(material) + smeltable(inventory, process) * process.getPrimaryOutput().getQuantity()
            >= material.getQuantity();
    }

    // Prefer a tool we can finish soon over one that ties up the furnace and scarce supplies.
    static double toolPriority(double preparationSeconds) {
        return 65 - Math.min(25, preparationSeconds * .2);
    }

    static double batchValue(double metalProgress, int unmined) {
        if (unmined > 0) return -Math.min(36, unmined * 7);
        return metalProgress > 0 ? 12 : 0;
    }

    private static boolean knownWorkshop(World world, Task task, CraftingRecipe recipe, boolean processor) {
        return task.workshops.stream().anyMatch(site -> !task.triedWorkshops.containsKey(site)
            && matchesBench(world, site, recipe, processor))
            || task.hints.stream().anyMatch(h -> !task.triedWorkshops.containsKey(h.site()) && accepts(h, recipe));
    }

    private static boolean unlocksUpgrade(World world, Store<EntityStore> store, Ref<EntityStore> actor,
            ItemContainer inventory, Vector3dc position, Task task, double now, ItemStack current,
            CraftingRecipe pickRecipe, Detour detour, double miningSeconds) {
        var next = new ItemStack(output(pickRecipe));
        var cost = CraftingManager.getInputMaterials(pickRecipe);
        var seen = new HashSet<Integer>();
        // A deposit within reach also counts when deciding whether to make a better tool.
        return task.memory.vein(position, now, 0, spot -> {
            if (!seen.add(spot.block())) return false;
            var block = BlockType.getAssetMap().getAsset(spot.block());
            if (block == null || canMine(current, block) || !canMine(next, block)) return false;
            var drop = block.getGathering().getBreaking();
            for (var entry : processing.entrySet()) {
                var smelt = entry.getValue();
                var ores = CraftingManager.getInputMaterials(smelt);
                if (!usefulDrop(drop.getItemId(), drop.getDropListId(), ores, false)
                    || !knownWorkshop(world, task, smelt, true)) continue;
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
                    if (!fieldcraft(upgrade) && !knownWorkshop(world, task, upgrade, false)) continue;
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

    private static boolean tanning(CraftingRecipe process) {
        return output(process).startsWith("Ingredient_Leather_");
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
        return allowsFieldcraft(recipe.getBenchRequirement());
    }

    static boolean allowsFieldcraft(BenchRequirement[] requirements) {
        return requirements != null && Arrays.stream(requirements)
            .anyMatch(r -> r.type == BenchType.Crafting && CraftingRecipe.FIELDCRAFT_REQUIREMENT.equals(r.id)
                && r.requiredTierLevel <= 1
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
            if (value == 0 && mining && distance <= 8 * 8 && PotionLoot.isAdvancedMaterial(stack.getItemId())
                && inventory.countItemStacks(itemStack -> stack.getItemId().equals(itemStack.getItemId())) < 8) value = 5;
            if (value == 0 && mining && distance <= 4 && "Ingredient_Hide_Light".equals(stack.getItemId())
                && needsLightHide(inventory)) value = 5;
            if (value == 0 && (!materials.isEmpty() || distance > 4)) continue;
            // An item two blocks down in a drilled hole has no reachable pickup position on this floor.
            if (Math.abs(point.y - position.y) > 3 || (mining && stack.getItemId().startsWith("Ore_")
                && point.y < position.y - 1.8 && distance > 4) || !detour.allows(position, point, 0)) continue;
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

    // Item defaults FuelQuality to 1 even for rubble. The native furnace accepts
    // the Fuel resource, and only then uses the quality to determine burn time.
    static boolean furnaceFuel(double quality, ItemResourceType[] resources) {
        if (!(quality > 0) || !Double.isFinite(quality) || resources == null) return false;
        for (var resource : resources) if ("Fuel".equals(resource.id)) return true;
        return false;
    }

    private static boolean useful(Item item, List<MaterialQuantity> materials, boolean fuel) {
        if (item == null) return false;
        if (fuel && furnaceFuel(item.getFuelQuality(), item.getResourceTypes())) return true;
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

    // "Woods" is also the harvest type of ladders, signs and bridge planks.
    private static boolean isTrunk(BlockType block) {
        var gathering = block == null ? null : block.getGathering();
        if (gathering == null || gathering.getBreaking() == null
            || !"Woods".equals(gathering.getBreaking().getGatherType())) return false;
        var resources = block.getItem() == null ? null : block.getItem().getResourceTypes();
        return resources != null && Arrays.stream(resources).anyMatch(r -> "Wood_Trunk".equals(r.id));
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
                    boolean loose = SUPPLIES.contains(block.getId())
                        && (!fuel || axe == null || "PvP_Starter_Cache".equals(block.getId()));
                    var breaking = block.getGathering() == null ? null : block.getGathering().getBreaking();
                    boolean wood = axe != null && isTrunk(block) && canMine(axe, block);
                    if (!ore && !loose && !wood) continue;
                    boolean useful = checked.computeIfAbsent(index, ignored -> {
                        var gathering = block.getGathering();
                        if (gathering == null) return false;
                        var soft = gathering.getSoft();
                        var harvest = gathering.getHarvest();
                        return (breaking != null && usefulDrop(breaking.getItemId(), breaking.getDropListId(), materials, fuel))
                            || (soft != null && usefulDrop(soft.getItemId(), soft.getDropListId(), materials, fuel))
                            || (harvest != null && usefulDrop(harvest.getItemId(), harvest.getDropListId(), materials, fuel))
                            || useful(block.getItem(), materials, fuel)
                            || (mazePot(block) && (materials.stream().anyMatch(m -> mayFindInPot(world, m))
                                || (materials.isEmpty() && !fuel && wantsMazeLoot(world, store, actor, inventory))));
                    });
                    if (!useful || (ore && !canMine(pick, block)) || generator.isProtected(seed, x, y, z)) continue;
                    var center = new Vector3d(x + .5, y + .5, z + .5);
                    if (!BotHookshot.clear(world, eye, center, .7)) continue;
                    // A solid block under the vein does not guarantee a way back up.
                    if (ore && y < by && (BotHookshot.blockAt(world, x, y - 1, z) <= 0
                        || !BotSearch.miningExit(x, y, z, by, site -> IslandSpawns.safe(world, site)))) continue;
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
                        if (BlockHarvestUtils.performBlockDamage(actor, null, hit, null, null, null,
                            false, 1.0f, 0, false, section, store, chunkStore)
                            && mazePot(block) && BotHookshot.blockAt(world, x, y, z) == 0) {
                            BotCombatLog.gear(actor, "pot", block.getId());
                        }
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
        int mazeCache = BlockType.getAssetMap().getIndex("PvP_Maze_Loot");
        int gliderCache = BlockType.getAssetMap().getIndex("PvP_Maze_Glider_Loot");
        int seed = (int) world.getWorldConfig().getSeed();
        int bx = (int) Math.floor(position.x), by = (int) Math.floor(position.y), bz = (int) Math.floor(position.z);
        boolean lookout = memory.lookout;
        memory.lookout = false;
        int radius = unarmed ? 16 : lookout ? 12 : 8;
        for (int x = bx - radius; x <= bx + radius; x++) for (int z = bz - radius; z <= bz + radius; z++) {
            for (int y = by - (lookout ? 6 : 1); y <= by + 1; y++) {
                int block = BotHookshot.blockAt(world, x, y, z);
                if (block <= 0) continue;
                BotMemory.Kind kind = BotMemory.Kind.CACHE;
                if (block != cache && block != mazeCache && block != gliderCache) {
                    if (!mining || unarmed) continue;
                    if (generator.interiors().ores().stream().anyMatch(v -> v.block() == block)) {
                        if (y < by && !BotSearch.candidateOre(y, by, BotHookshot.blockAt(world, x, y - 1, z))) continue;
                        kind = BotMemory.Kind.ORE;
                    }
                    else {
                        if (y != by) continue;
                        if (!isTrunk(BlockType.getAssetMap().getAsset(block))) continue;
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

    private static boolean mazePot(BlockType block) {
        return "PvP_Maze_Loot".equals(block.getId()) || "PvP_Maze_Glider_Loot".equals(block.getId());
    }

    private static boolean mayFindInPot(World world, MaterialQuantity material) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        return generator.loot() != null && generator.potions().maySupply(material.getItemId());
    }

    private static boolean needsLightHide(ItemContainer inventory) {
        return inventory.countItemStacks(s -> "Ingredient_Hide_Light".equals(s.getItemId())
            || "Ingredient_Leather_Light".equals(s.getItemId())) < 6;
    }

    private static boolean wantsMazeLoot(World world, Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer inventory) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        if (generator.loot() == null) return false;
        var loot = generator.potions();
        boolean needsRunes = (loot.maySupplyCombatRune()
            || (loot.maySupply(BotRunes.SHARD) && inventory.countItemStacks(s -> BotRunes.SHARD.equals(s.getItemId())) < 2))
            && (!BotRunes.owns(store, actor, inventory, BotRunes.ENRAGE) || !BotRunes.owns(store, actor, inventory, BotRunes.POISON));
        return needsRunes || inventory.countItemStacks(s -> "Ingredient_Fabric_Scrap_Linen".equals(s.getItemId())) < 6
            || needsLightHide(inventory)
            // Linen can fill the general reserve before a single piece of medium leather drops.
            || (loot.maySupply(PotionLoot.MEDIUM_LEATHER)
                && inventory.countItemStacks(s -> PotionLoot.MEDIUM_LEATHER.equals(s.getItemId())) < 3)
            || needsLateWeaponLoot(store, actor, inventory, loot)
            || (loot.maySupplyOtherAdvancedMaterials()
                && inventory.countItemStacks(s -> PotionLoot.isAdvancedMaterial(s.getItemId())) < 20);
    }

    private static boolean needsLateWeaponLoot(Store<EntityStore> store, Ref<EntityStore> actor,
                                               ItemContainer inventory, PotionLoot loot) {
        return needsLateWeaponLoot(rank(InventoryComponent.getItemInHand(store, actor)), loot,
            id -> inventory.countItemStacks(s -> id.equals(s.getItemId())));
    }

    static boolean needsLateWeaponLoot(int weaponLevel, PotionLoot loot, java.util.function.ToIntFunction<String> stock) {
        if (weaponLevel < 30 || weaponLevel >= 40) return false;
        return LATE_WEAPON_SUPPLIES.entrySet().stream()
            .filter(e -> weaponLevel < 35 || !"Ingredient_Fabric_Scrap_Shadoweave".equals(e.getKey()))
            .anyMatch(e -> loot.maySupply(e.getKey()) && stock.applyAsInt(e.getKey()) < e.getValue());
    }

    static void reachedPot(Task task, Vector3dc position) {
        // Local gathering can return before the next search through remembered pots.
        if (task.potGoal != null && position.distanceSquared(task.potGoal) <= 5) task.potGoal = null;
    }

    static Vector3dc rememberedPot(Task task, Vector3dc position, double now,
                                   IslandWorldGenerator.Loot loot, Detour detour) {
        var memory = task.memory;
        java.util.function.Predicate<BotMemory.Spot> eligible = s -> s.kind() == BotMemory.Kind.CACHE
            && (s.block() == loot.pot() || s.block() == loot.gliderPot())
            && position.distanceSquared(s.point()) > 5 && !memory.blocked(s.point(), now)
            && detour.allows(position, s.point(), 2);
        var spot = memory.supplies(position, now, eligible);
        // Only penalize an approach still being attempted, never a vanished or collected pot.
        if (spot != null && spot.point().equals(task.potGoal) && now >= task.potUntil) {
            memory.survey(task.potGoal, now, false);
            spot = memory.supplies(position, now, eligible);
        }
        var target = spot == null ? null : spot.point();
        if (target != null && !target.equals(task.potGoal)) {
            task.potUntil = now + 10 + position.distance(target) / 2;
        }
        task.potGoal = target;
        return target;
    }

    static void abandonSurvey(Task task, double now) {
        if (task.potGoal != null && now <= task.potUntil) task.memory.survey(task.potGoal, now, false);
        else if (task.surveyGoal != null) task.memory.survey(task.surveyGoal, now, false);
        if (task.surveyWorkshop != null) {
            task.triedWorkshops.put(task.surveyWorkshop, now + 90);
        }
        clearSurvey(task);
    }

    private static void clearSurvey(Task task) {
        task.surveyWorkshop = null;
        task.surveyGoal = null;
        task.potGoal = null;
        task.vein = null;
    }

    private static void finishSurvey(Task task, Vector3dc position, double now) {
        if (position.distanceSquared(task.surveyGoal) <= 5) task.memory.survey(position, now, true);
        else if (now >= task.surveyUntil) task.memory.survey(task.surveyGoal, now, false);
        clearSurvey(task);
    }

    private static Vector3dc starterSurvey(World world, Vector3d position, Task task, double now, Detour detour) {
        if (task.surveyGoal != null && now < task.surveyUntil && position.distanceSquared(task.surveyGoal) > 5
            && detour.allows(position, task.surveyGoal, 3)) return task.surveyGoal;
        if (task.surveyGoal != null) finishSurvey(task, position, now);
        if (now < task.surveyAt) return null;
        task.surveyAt = now + 5;
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        for (var site : generator.starterSites(seed, position)) {
            var point = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
            if (position.distanceSquared(point) <= 5 || task.memory.explored(point, now) || task.memory.blocked(point, now)
                || !detour.allows(position, point, 3)) continue;
            int block = BotHookshot.blockAt(world, site.x(), site.y(), site.z());
            if (block >= 0 && block != generator.starter().cache()) continue;
            var approach = block < 0 ? point : approachBlock(world, position, site.x(), site.y(), site.z());
            if (approach == null) continue;
            task.surveyGoal = approach;
            task.surveyUntil = now + Math.clamp(position.distance(approach) / 2 + 10, 15, 40);
            return approach;
        }
        return null;
    }

    private static Vector3dc prospect(World world, Ref<EntityStore> actor, Vector3d position, Task task, double now,
                                     Detour detour, boolean seekLoot, ItemStack pick, List<MaterialQuantity> materials) {
        if (task.vein != null && position.distanceSquared(task.vein.point()) < 64) {
            var p = task.vein.point();
            var site = BotHookshot.site(p);
            int block = BotHookshot.blockAt(world, site.x(), site.y(), site.z());
            if (block >= 0 && block != task.vein.block()) {
                task.memory.forget(s -> s.kind() == BotMemory.Kind.ORE && s.point().equals(p));
                clearSurvey(task);
            }
        }
        if (task.surveyGoal != null) {
            if (now < task.surveyUntil && position.distanceSquared(task.surveyGoal) > 5
                && detour.allows(position, task.surveyGoal, 10)) return task.surveyGoal;
            finishSurvey(task, position, now);
        }
        if (now < task.surveyAt) return null;
        task.surveyAt = now + 1;
        if (pick != null && !seekLoot) {
            var vein = task.memory.vein(position, now, s -> {
                if (!detour.allows(position, s.point(), 5)) return false;
                var block = BlockType.getAssetMap().getAsset(s.block());
                if (block == null || !canMine(pick, block) || !currentVein(world, position, s)) return false;
                var drop = block.getGathering().getBreaking();
                return usefulDrop(drop.getItemId(), drop.getDropListId(), materials, false);
            });
            if (vein != null) {
                task.vein = vein;
                task.surveyGoal = vein.point();
                task.surveyUntil = now + Math.clamp(position.distance(vein.point()) / 2 + 8, 10, 60);
                BotCombatLog.gear(actor, "revisit", BlockType.getAssetMap().getAsset(vein.block()).getId());
                return task.surveyGoal;
            }
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        // We exhausted local options here. Passing through a corridor alone is not a search.
        task.memory.survey(position, now, true);
        var sites = generator.prospectingSites((int) world.getWorldConfig().getSeed(), position, seekLoot,
            seekLoot && (task.metalTrip || pick == null));
        for (var site : sites) {
            var point = new Vector3d(site.x() + .5, site.y(), site.z() + .5);
            if (position.distanceSquared(point) < 5 || task.memory.explored(point, now) || task.memory.blocked(point, now)
                || task.memory.risk(point, now) > 5 || !detour.allows(position, point, 10)) continue;
            int block = BotHookshot.blockAt(world, site.x(), site.y(), site.z());
            if (block >= 0 && !IslandSpawns.safe(world, site)) continue;
            if (position.distanceSquared(point) <= 400 && Math.abs(position.y - point.y) >= 2 && block >= 0
                && generator.botShafts((int) world.getWorldConfig().getSeed(), position).isEmpty()
                && !reachableSlope(world, position, site)) continue;
            task.surveyAt = now;
            task.surveyGoal = point;
            task.surveyUntil = now + Math.clamp(position.distance(point) / 2 + 12, 18, 55);
            return point;
        }
        return null;
    }

    private static boolean currentVein(World world, Vector3dc position, BotMemory.Spot spot) {
        if (position.distanceSquared(spot.point()) > 8 * 8) return true;
        var site = BotHookshot.site(spot.point());
        int actual = BotHookshot.blockAt(world, site.x(), site.y(), site.z());
        if (actual < 0) return true;
        int feet = (int) Math.floor(position.y());
        return actual == spot.block() && (site.y() >= feet || BotSearch.candidateOre(site.y(), feet,
            BotHookshot.blockAt(world, site.x(), site.y() - 1, site.z())));
    }

    private static Vector3dc finishVein(World world, Ref<EntityStore> actor, Vector3d position, Task task,
                                       ItemStack pick, List<MaterialQuantity> ores, double now) {
        var vein = task.memory.nearbyVein(position, now, spot -> {
            var block = BlockType.getAssetMap().getAsset(spot.block());
            if (block == null || !canMine(pick, block) || !currentVein(world, position, spot)) return false;
            var drop = block.getGathering().getBreaking();
            return usefulDrop(drop.getItemId(), drop.getDropListId(), ores, false);
        });
        if (vein == null) return null;
        var site = BotHookshot.site(vein.point());
        int block = BotHookshot.blockAt(world, site.x(), site.y(), site.z());
        if (block >= 0 && block != vein.block()) {
            task.memory.forget(vein::equals);
            if (vein.equals(task.vein)) clearSurvey(task);
            return null;
        }
        boolean continuing = task.vein != null && task.vein.point().equals(vein.point());
        if (continuing && now < task.surveyUntil && task.surveyGoal != null
            && position.distanceSquared(task.surveyGoal) > 1 && !task.surveyGoal.equals(vein.point())
            && IslandSpawns.safe(world, BotHookshot.site(task.surveyGoal))) return task.surveyGoal;
        var approach = block < 0 ? vein.point() : approachBlock(world, position, site.x(), site.y(), site.z());
        if (approach == null || position.distanceSquared(approach) < .5 || (continuing && now >= task.surveyUntil)) {
            task.memory.survey(vein.point(), now, false);
            if (continuing) clearSurvey(task);
            return null;
        }
        if (!continuing) {
            clearSurvey(task);
            task.surveyUntil = now + 10 + position.distance(vein.point()) / 2;
            BotCombatLog.gear(actor, "complete_vein", BlockType.getAssetMap().getAsset(vein.block()).getId());
        }
        task.vein = vein;
        task.surveyGoal = approach;
        return approach;
    }

    private static Vector3dc survey(World world, Store<EntityStore> store, Ref<EntityStore> actor, Vector3d position,
                                    Task task, ItemContainer inventory, double now, Detour detour) {
        short pick = best(inventory, BotEquipment::isPickaxe);
        if (pick < 0) return null;
        var minerals = new ArrayList<MaterialQuantity>();
        boolean stockToProcess = false;
        boolean missingProcessor = false;
        for (var entry : processing.entrySet()) {
            var output = entry.getValue().getPrimaryOutput();
            var ore = CraftingManager.getInputMaterials(entry.getValue()).getFirst();
            int bars = inventory.countRemovableMaterial(output);
            int raw = smeltable(inventory, entry.getValue());
            // Larger armor recipes can cost more than eight bars. Keep a bounded reserve
            // of each metal, while respecting the smaller stock of hides.
            if (bars + raw < (tanning(entry.getValue()) ? 8 : 16)) minerals.add(ore);
            if (!tanning(entry.getValue()) && (raw >= 4 || bars >= 4) && task.hints.isEmpty()) stockToProcess = true;
            if (!tanning(entry.getValue()) && raw >= 4 && !task.hints.isEmpty()
                && !knownWorkshop(world, task, entry.getValue(), true)) missingProcessor = true;
        }
        // Weapon benches and tanneries on the current map do not solve a lack of furnaces.
        // Scout another island before accumulating yet more ore in this one.
        if (missingProcessor && ((IslandWorldGenerator) world.getChunkStore().getGenerator()).benches().stream()
            .anyMatch(b -> b.id().equals("Bench_Furnace") && b.frequency() > 0)) {
            if (task.surveyWorkshop == null && now >= task.workshopSurveyAt) {
                task.workshopSurveyAt = now + 12;
                var landmark = nextIsland(task, position, now, detour);
                if (landmark != null) {
                    clearSurvey(task);
                    task.surveyWorkshop = landmark;
                    task.surveyWorkshopUntil = now + Math.clamp(position.distance(landmark.x(), landmark.y(), landmark.z()) / 2 + 12, 45, 95);
                    BotCombatLog.gear(actor, "scout", "furnace");
                }
            }
            if (task.surveyWorkshop != null) {
                var goal = surveyWorkshop(world, position, task, now, detour, false, false);
                if (goal != null) return goal;
            }
        }
        if (task.finishMetal != null && detour.arena() == null) {
            var bar = task.finishMetal;
            var process = processing.get(bar.getItemId());
            if (process == null || inventory.countRemovableMaterial(bar) + processableUnits(inventory, process) >= bar.getQuantity()) {
                task.finishMetal = null;
                task.reconsiderAt = now;
            } else {
                var ores = CraftingManager.getInputMaterials(process);
                var dropped = dropTarget(store, actor, inventory, position, 8, ores, false, true, false, detour);
                if (dropped != null) return dropped;
                var local = gather(world, store, actor, position, inventory, pick, (short) -1, ores, false, detour, false, false);
                if (local != null) {
                    task.working = local == position;
                    return local;
                }
                var known = finishVein(world, actor, position, task, inventory.getItemStack(pick), ores, now);
                if (known != null) return known;
            }
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        // Finish a local loot stop before gathering unrelated ore for the stockpile.
        boolean lookForPotFirst = detour.arena() == null && generator.loot() != null
            && needsLateWeaponLoot(store, actor, inventory, generator.potions());
        if (lookForPotFirst) {
            var pot = gather(world, store, actor, position, inventory, (short) -1, (short) -1, List.of(), false, detour, false, false);
            if (pot != null) return pot;
        }
        if (!minerals.isEmpty()) {
            var dropped = dropTarget(store, actor, inventory, position, 8, minerals, false, true, false, detour);
            if (dropped != null) return dropped;
            var ore = gather(world, store, actor, position, inventory, pick, (short) -1, minerals, false, detour, false, false);
            if (ore != null) {
                task.working = ore == position;
                return ore;
            }
        }
        boolean seekLoot = wantsMazeLoot(world, store, actor, inventory);
        if (seekLoot) {
            if (!lookForPotFirst) {
                var pot = gather(world, store, actor, position, inventory, (short) -1, (short) -1, List.of(), false, detour, false, false);
                if (pot != null) return pot;
            }
            var loot = generator.loot();
            if (task.surveyWorkshop == null && loot != null) {
                var known = rememberedPot(task, position, now, loot, detour);
                if (known != null) return known;
            }
        }
        boolean shards = inventory.countItemStacks(stack -> BotRunes.SHARD.equals(stack.getItemId())) >= 2;
        if (stockToProcess || shards) {
            var workshop = surveyWorkshop(world, position, task, now, detour, shards, stockToProcess);
            if (workshop != null) return workshop;
        }
        return prospect(world, actor, position, task, now, detour,
            seekLoot && rank(InventoryComponent.getItemInHand(store, actor)) >= 10, inventory.getItemStack(pick), minerals);
    }

    static Arena nextIsland(Task task, Vector3dc position, double now, Detour detour) {
        Arena best = null;
        double cost = Double.POSITIVE_INFINITY;
        for (var hint : task.hints) {
            var site = hint.site();
            if (task.triedWorkshops.getOrDefault(site, 0.) > now || task.memory.knowsBench(site)) continue;
            double horizontal = Math.hypot(site.x() - position.x(), site.z() - position.z());
            if (horizontal < 90) continue;
            double travel = horizontal + 1.5 * Math.abs(site.y() + 1 - position.y());
            if (travel >= cost) continue;
            var point = new Vector3d(site.x() + .5, site.y() + 1, site.z() + .5);
            if (!detour.allows(position, point, 12)) continue;
            cost = travel;
            best = site;
        }
        return best;
    }

    static void finishWorkshopSurvey(Task task, double now, boolean found) {
        var shop = task.surveyWorkshop;
        task.surveyWorkshop = null;
        task.reconsiderAt = now;
        if (found) {
            task.memory.rememberBench(shop);
            task.reachedWorkshop(shop);
        } else {
            task.triedWorkshops.put(shop, now + 90);
        }
    }

    private static Vector3dc surveyWorkshop(World world, Vector3dc position, Task task, double now, Detour detour,
                                           boolean shards, boolean ore) {
        if (task.surveyWorkshop != null) {
            var shop = task.surveyWorkshop;
            var point = new Vector3d(shop.x() + .5, shop.y() + 1, shop.z() + .5);
            if (now < task.surveyWorkshopUntil && position.distanceSquared(point) > 36 && detour.allows(position, point, 12)) return point;
            boolean found = position.distanceSquared(point) <= 36 && benchRef(world, shop) != null;
            finishWorkshopSurvey(task, now, found);
            if (found) return position;
        }
        if (!shards && !ore) return null;
        if (now >= task.workshopSurveyAt) {
            task.workshopSurveyAt = now + 12;
            task.triedWorkshops.values().removeIf(until -> until <= now);
            task.distantWorkshops = nearbyWorkshops(world, position, 120);
        }
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        for (var shop : task.distantWorkshops) {
            if (task.triedWorkshops.containsKey(shop) || (task.workshops.contains(shop) && benchRef(world, shop) != null)) continue;
            int id = generator.workshopBlock(seed, shop);
            var type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
            if (type == null) continue;
            String block = type.getId();
            boolean useful = (shards && block.equals("GoblinLab_Tinkering_Bench"))
                || (ore && (block.equals("Bench_Furnace") || block.equals("Bench_Weapon")
                || block.equals("Bench_Armour") || block.equals("Bench_WorkBench") || block.equals("Bench_Tannery")));
            var point = new Vector3d(shop.x() + .5, shop.y() + 1, shop.z() + .5);
            if (!useful || position.distanceSquared(point) <= 36 || !detour.allows(position, point, 12)) continue;
            clearSurvey(task);
            task.surveyWorkshop = shop;
            task.surveyWorkshopUntil = now + Math.clamp(position.distance(point) / 2 + 10, 20, 65);
            return point;
        }
        return null;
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

    private static List<Arena> nearbyWorkshops(World world, Vector3dc position, int range) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        int seed = (int) world.getWorldConfig().getSeed();
        int px = (int) Math.floor(position.x()), pz = (int) Math.floor(position.z());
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
        if (task.workshop != null && task.workshopTimedOut(position, now)) {
            task.clearCraft();
            task.plan = null;
            task.reconsiderAt = now;
            BotCombatLog.gear(actor, "detour", "workshop");
            return null;
        }
        // The edge of a workshop can be loaded while its bench is in the next chunk.
        var site = task.workshop;
        if (site != null && BotHookshot.blockAt(world, site.x(), site.y() + 1, site.z()) < 0) {
            task.interrupt(now);
            var point = new Vector3d(site.x() + .5, site.y() + 1, site.z() + .5);
            return detour.allows(position, point, recipe.getTimeSeconds() + 1) ? point : null;
        }
        var approach = site == null ? position : adjacent(world, site, position);
        if (approach == null) {
            task.triedWorkshops.put(site, now + 35);
            task.clearCraft();
            task.plan = null;
            task.reconsiderAt = now + 3;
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
                task.triedWorkshops.put(task.workshop, now + 35);
                task.clearCraft();
                task.plan = null;
                task.reconsiderAt = now + 3;
                return null;
            }
            task.reachedWorkshop(task.workshop);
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

    private static float processorProgress(World world, Arena site) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return Float.NaN;
        var processor = at.getStore().getComponent(at, ProcessingBenchBlock.getComponentType());
        return processor != null && processor.isActive() ? processor.getInputProgress() : Float.NaN;
    }

    private static boolean availableProcessor(World world, Arena site) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return false;
        var chunks = at.getStore();
        var bench = chunks.getComponent(at, BenchBlock.getComponentType());
        var processor = chunks.getComponent(at, ProcessingBenchBlock.getComponentType());
        return bench != null && processor != null && bench.getWindows().isEmpty()
            && (!processor.isActive() || processor.getProcessingBench().getFuel() == null)
            && processor.getItemContainer() != null && processor.getItemContainer().isEmpty();
    }

    static int processingRuns(int deficit, int perRun, int available, java.util.function.IntPredicate fueled) {
        int runs = Math.min(MAX_RUNS, Math.min(available, Math.ceilDiv(deficit, perRun)));
        while (runs > 0 && !fueled.test(runs)) runs--;
        return Math.max(0, runs);
    }

    private static boolean loadProcessor(World world, ItemContainer inventory, Arena site, CraftingRecipe recipe, Task task,
                                         List<MaterialQuantity> reserved, Detour detour, Vector3dc from, Vector3dc approach, int runs) {
        var at = benchRef(world, site);
        if (at == null || !at.isValid()) return false;
        var chunks = at.getStore();
        var bench = chunks.getComponent(at, BenchBlock.getComponentType());
        var processor = chunks.getComponent(at, ProcessingBenchBlock.getComponentType());
        var state = chunks.getComponent(at, BlockModule.BlockStateInfo.getComponentType());
        if (bench == null || processor == null || state == null || !bench.getWindows().isEmpty()
            || processor.getItemContainer() == null || !processor.getItemContainer().isEmpty()) return false;
        boolean noFuel = processor.getProcessingBench().getFuel() == null;
        if (processor.isActive() && !noFuel) return false;
        var input = CraftingManager.getInputMaterials(recipe).getFirst();
        var product = recipe.getPrimaryOutput();
        if (runs <= 0) return false;
        ItemStack ore;
        ItemStack fuel;
        while (true) {
            ore = new ItemStack(input.getItemId(), input.getQuantity() * runs);
            fuel = noFuel ? null : enoughFuel(recipe, inventory, processor.getFuelContainer(), reserved, runs);
            if ((fuel != null || noFuel) && inventory.canRemoveItemStack(ore) && processor.getInputContainer().canAddItemStack(ore)
                && (runs == 1 || detour.allows(from, approach, runs * recipe.getTimeSeconds()))) break;
            if (--runs == 0) return false;
        }
        if (processor.isActive()) processor.setActive(false, bench, state);
        inventory.removeItemStack(ore);
        processor.getInputContainer().addItemStack(ore);
        if (fuel != null) {
            inventory.removeItemStack(fuel);
            processor.getFuelContainer().addItemStack(fuel);
        }
        if (!processor.setActive(true, bench, state)) {
            processor.getInputContainer().removeItemStack(ore);
            inventory.addItemStack(ore);
            if (fuel != null) {
                processor.getFuelContainer().removeItemStack(fuel);
                inventory.addItemStack(fuel);
            }
            return false;
        }
        state.markNeedsSaving(chunks);
        task.furnace = at;
        task.furnaceSite = site;
        task.expectedOutput = product.getItemId();
        task.expectedQuantity = product.getQuantity() * runs;
        task.loadedFuel = fuel;
        return true;
    }

    private static ItemStack enoughFuel(CraftingRecipe recipe, ItemContainer inventory, ItemContainer furnace,
                                        List<MaterialQuantity> reserved, int runs) {
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            var item = inventory.getItemStack(slot);
            if (ItemStack.isEmpty(item) || !furnaceFuel(item.getItem().getFuelQuality(), item.getItem().getResourceTypes())) continue;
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
            var approach = adjacent(world, task.furnaceSite, position);
            if (processor != null && bench != null && approach != null) {
                if (!bench.getWindows().isEmpty()) {
                    task.lastBatchOutput = -1;
                    return null;
                }
                if (!detour.allows(position, approach, processor.isActive() ? 6 : 1)) return null;
                if (position.distanceSquared(approach) > 5) {
                    task.lastBatchOutput = -1;
                    return approach;
                }
                var outputs = processor.getOutputContainer();
                boolean blocked = false;
                for (short slot = 0; slot < outputs.getCapacity(); slot++) {
                    var stack = outputs.getItemStack(slot);
                    if (!ItemStack.isEmpty(stack) && stack.getItemId().equals(task.expectedOutput)) {
                        if (processor.isActive() && stack.getQuantity() < task.expectedQuantity
                            && !processor.getInputContainer().isEmpty()) {
                            if (!task.stalledBatch(processor.getInputProgress(), stack.getQuantity(), now)) return approach;
                            blocked = true;
                            break;
                        }
                        int quantity = Math.min(stack.getQuantity(), task.expectedQuantity);
                        if (!inventory.canAddItemStack(stack.withQuantity(quantity))
                            || !outputs.moveItemStackFromSlot(slot, quantity, inventory, true, true).succeeded()) {
                            if (!task.stalledBatch(processor.getInputProgress(), stack.getQuantity(), now)) return null;
                            blocked = true;
                            break;
                        }
                        // The furnace was empty when we loaded it. Two pieces of wood can also
                        // yield charcoal, which would prevent the next load of this same project.
                        // Residual heat can leave one or more of our fuel items unused.
                        var fuel = processor.getInputContainer().isEmpty() ? processor.getFuelContainer() : null;
                        for (short index = 0; fuel != null && index < fuel.getCapacity(); index++) {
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
                        task.deferred = null;
                        if (task.loadedFuel == null && processor.getInputContainer().isEmpty()) {
                            var block = at.getStore().getComponent(at, BlockModule.BlockStateInfo.getComponentType());
                            processor.setActive(false, bench, block);
                        }
                        BotCombatLog.gear(actor, task.loadedFuel == null ? "tan" : "smelt", task.expectedOutput);
                        task.clearBatch();
                        return null;
                    }
                }
                if (!blocked && processor.isActive() && !task.stalledBatch(processor.getInputProgress(), 0, now)) return approach;
            }
        }
        BotCombatLog.gear(actor, "processor_lost", task.expectedOutput);
        task.triedWorkshops.put(task.furnaceSite, now + 35);
        task.clearBatch();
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
