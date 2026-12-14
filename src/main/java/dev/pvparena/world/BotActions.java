package dev.pvparena.world;

import java.util.concurrent.atomic.AtomicBoolean;

import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.Rotation;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;

final class BotActions {
    static final String ARROW = "Weapon_Arrow_Crude";
    private static final BlockRotation UNROTATED = new BlockRotation(Rotation.None, Rotation.None, Rotation.None);

    private BotActions() {}

    static boolean shoot(World world, Store<EntityStore> store, Ref<EntityStore> bot, Vector3dc from, Vector3dc to) {
        var shot = ProjectileConfig.getAssetMap().getAsset("PvP_Bot_Arrow");
        if (shot == null) return false;
        var inventory = InventoryComponent.getCombined(store, bot, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        short ammo = BotEquipment.best(inventory, ARROW::equals);
        short bow = BotEquipment.best(inventory, BotEquipment::isBow);
        if (ammo < 0 || bow < 0) return false;
        var origin = new Vector3d(from).add(0, 1.35, 0);
        var target = new Vector3d(to).add(0, 1.05, 0);
        if (!BotHookshot.clear(world, origin, target, .3)) return false;
        var hotbar = store.getComponent(bot, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getInventory().getCapacity() == 0) return false;
        if (bow >= hotbar.getInventory().getCapacity()) {
            short handSlot = (short) Math.max(0, hotbar.getActiveSlot());
            if (!inventory.swapItems(bow, inventory, handSlot, (short) 1).succeeded()) return false;
            if (ammo == handSlot) ammo = bow;
            bow = handSlot;
        }
        hotbar.setActiveSlot((byte) bow, bot, store);
        var direction = target.sub(origin);
        direction.y += .005 * direction.lengthSquared();
        if (!project(store, bot, shot, origin, direction.normalize())) return false;
        playWeaponAnimation(store, bot, inventory.getItemStack(bow), "Bow", "Shoot");
        inventory.removeItemStackFromSlot(ammo, 1);
        var stack = inventory.getItemStack(bow);
        if (!ItemStack.isEmpty(stack) && BotEquipment.isBow(stack.getItemId()) && stack.getMaxDurability() > 0) {
            inventory.replaceItemStackInSlot(bow, stack, stack.withDurability(Math.max(0, stack.getDurability() - 1)));
        }
        return true;
    }

    static void playWeaponAnimation(Store<EntityStore> store, Ref<EntityStore> bot, ItemStack item,
                                    String fallback, String action) {
        String animationSet = fallback;
        if (!ItemStack.isEmpty(item)) {
            String itemSet = item.getItem().getPlayerAnimationsId();
            var animations = itemSet == null ? null : ItemPlayerAnimations.getAssetMap().getAsset(itemSet);
            if (animations != null && animations.getAnimations().containsKey(action)) animationSet = itemSet;
        }
        AnimationUtils.playAnimation(bot, AnimationSlot.Action, animationSet, action, store);
    }

    static boolean project(Store<EntityStore> store, Ref<EntityStore> bot, ProjectileConfig config, Vector3d origin, Vector3d direction) {
        var fired = new AtomicBoolean();
        store.forEachChunk(NPCComponent.getComponentType(), (chunk, buffer) -> {
            if (fired.compareAndSet(false, true)) ProjectileModule.get().spawnProjectile(bot, buffer, config, origin, direction);
        });
        return fired.get();
    }

    static boolean bridgeStep(World world, Store<EntityStore> store, Ref<EntityStore> bot, Vector3dc feet, Vector3dc goal) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator gen)) return false;
        var tile = BotHookshot.site(feet);
        if (!IslandSpawns.safe(world, tile) || Math.abs(goal.y() - feet.y()) > 2) return false;
        double dx = goal.x() - feet.x(), dz = goal.z() - feet.z();
        if (dx * dx + dz * dz < 5) return false;
        int stepX = Math.abs(dx) >= Math.abs(dz) ? (int) Math.signum(dx) : 0;
        int stepZ = stepX == 0 ? (int) Math.signum(dz) : 0;
        int x = tile.x() + stepX, y = tile.y() - 1, z = tile.z() + stepZ;
        if (!IslandSpawns.safe(world, new IslandWorldGenerator.Site(x + stepX, y + 1, z + stepZ, tile.kind()))
            || BotHookshot.blockAt(world, x, y, z) != 0 || BotHookshot.blockAt(world, x, y + 1, z) != 0
            || BotHookshot.blockAt(world, x, y + 2, z) != 0 || IslandSpawns.occupied(world,
            new IslandWorldGenerator.Site(x, y + 1, z, tile.kind()))
            || gen.isProtected((int) world.getWorldConfig().getSeed(), x, y, z)) return false;

        var hotbar = store.getComponent(bot, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) return false;
        var inventory = InventoryComponent.getCombined(store, bot, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        short slot = BotEquipment.best(inventory, id -> id.equals("Rock_Stone_Cobble") || id.equals("Wood_Softwood_Planks"));
        if (slot < 0) return false;
        ItemStack block = inventory.getItemStack(slot);
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        if (section == null || !section.isValid()) return false;
        if (!BlockPlaceUtils.placeBlock(bot, block, block.getItem().getBlockId(), inventory,
            new Vector3i(stepX, 0, stepZ), new Vector3i(x, y, z), UNROTATED, (byte) 0, false,
            section, chunks.getStore(), store, false, false, false)) return false;
        inventory.removeItemStackFromSlot(slot, 1);
        return true;
    }

    static Vector3d skyGlideTarget(World world, IslandWorldGenerator generator, Vector3dc feet, Vector3dc goal) {
        var candidates = generator.spawnSites((int) world.getWorldConfig().getSeed(), feet.x(), feet.z(), 58).stream()
            .filter(site -> site.kind() != IslandWorldGenerator.SiteKind.INTERIOR && feet.y() - site.y() >= 4)
            .map(site -> new Vector3d(site.x() + .5, site.y(), site.z() + .5))
            .filter(point -> Math.hypot(point.x - feet.x(), point.z - feet.z()) <= Math.min(60, (feet.y() - point.y) * 1.65))
            .sorted(java.util.Comparator.comparingDouble(point -> point.distanceSquared(goal) + .25 * point.distanceSquared(feet)))
            .limit(12).toList();
        if (candidates.isEmpty()) return null;
        var start = new Vector3d(feet).add(0, 1, 0);
        for (var point : candidates) {
            var landing = new Vector3d(point).add(0, 1, 0);
            double distance = start.distance(landing);
            var approach = landing.lerp(start, Math.min(1, 16 / distance), new Vector3d());
            if (IslandSpawns.safe(world, BotHookshot.site(point))
                && BotHookshot.clear(world, approach, landing, .4) && clearKnownFlight(world, start, approach)) return point;
        }
        var chunks = world.getChunkStore();
        var ideal = candidates.getFirst();
        int samples = Math.max(1, (int) Math.ceil(feet.distance(ideal) / 16));
        for (int i = 1; i <= samples; i++) {
            var sample = BotHookshot.site(feet.lerp(ideal, (double) i / samples, new Vector3d()));
            chunks.getChunkSectionReferenceAtBlockAsync(sample.x(), sample.y(), sample.z(),
                com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags.SET_TICKING);
        }
        return null;
    }

    private static boolean clearKnownFlight(World world, Vector3dc from, Vector3dc to) {
        int samples = Math.max(1, (int) Math.ceil(from.distance(to)));
        var point = new Vector3d();
        for (int step = 0; step < samples; step++) {
            from.lerp(to, (double) step / samples, point);
            var site = BotHookshot.site(point);
            if (BotHookshot.blockAt(world, site.x(), site.y(), site.z()) > 0) return false;
        }
        return true;
    }

    static Vector3d glideTarget(World world, Vector3dc feet, Vector3dc goal) {
        var start = BotHookshot.site(feet);
        if (!IslandSpawns.safe(world, start)) return null;
        var heading = new Vector3d(goal).sub(feet);
        double range = Math.min(30, Math.hypot(heading.x, heading.z));
        if (range < 6) return null;
        heading.y = 0;
        heading.normalize();
        var lead = new Vector3d(feet).fma(1.25, heading);
        if (!BotHookshot.clear(world, new Vector3d(feet).add(0, .25, 0), new Vector3d(lead).add(0, .25, 0), 0)) return null;
        for (int distance = (int) range; distance >= 6; distance -= 2) {
            int x = (int) Math.floor(feet.x() + heading.x * distance);
            int z = (int) Math.floor(feet.z() + heading.z * distance);
            for (int drop = 4; drop <= Math.min(22, distance); drop++) {
                int y = start.y() - drop;
                var landing = new IslandWorldGenerator.Site(x, y, z, start.kind());
                if (!IslandSpawns.safe(world, landing)) continue;
                var end = new Vector3d(x + .5, y, z + .5);
                if (end.distance(goal) + 3 >= feet.distance(goal)) continue;
                if (BotHookshot.clear(world, new Vector3d(lead).add(0, .25, 0), new Vector3d(end).add(0, .25, 0), 0)
                    && BotHookshot.clear(world, new Vector3d(feet).add(0, 1.4, 0), new Vector3d(lead).add(0, 1.4, 0), 0)
                    && BotHookshot.clear(world, new Vector3d(lead).add(0, 1.4, 0), new Vector3d(end).add(0, 1.4, 0), 0)) return end;
            }
        }
        return null;
    }
}
