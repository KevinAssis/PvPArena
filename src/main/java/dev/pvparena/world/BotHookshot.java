package dev.pvparena.world;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;

public final class BotHookshot extends SimpleInstantInteraction {
    public static final BuilderCodec<BotHookshot> CODEC =
        BuilderCodec.builder(BotHookshot.class, BotHookshot::new, SimpleInstantInteraction.CODEC).build();
    private static final String TOOL = "Tool_Hookshot";
    private static final String PROJECTILE = "PvP_Bot_Hookshot";
    private static final VelocityConfig PULL = new VelocityConfig();

    record Aim(int x, int y, int z, IslandWorldGenerator.Site landing) {}

    static Aim fire(World world, Store<EntityStore> store, Ref<EntityStore> bot, Vector3dc feet, Vector3dc goal) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator gen) || gen.anchors() == null
            || !IslandSpawns.safe(world, site(feet))) return null;
        var projectile = ProjectileConfig.getAssetMap().getAsset(PROJECTILE);
        if (projectile == null) return null;
        var inventory = InventoryComponent.getCombined(store, bot, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            var tool = inventory.getItemStack(slot);
            if (ItemStack.isEmpty(tool) || !TOOL.equals(tool.getItemId()) || tool.getDurability() < 1) continue;
            Aim aim = find(world, gen.anchors().block(), feet, goal);
            if (aim == null) return null;
            var eye = new Vector3d(feet).add(0, 1.4, 0);
            var direction = new Vector3d(aim.x + .5, aim.y + .4, aim.z + .5).sub(eye);
            direction.y += 2 * direction.lengthSquared() / 2500;
            direction.normalize();
            if (!BotActions.project(store, bot, projectile, eye, direction)) return null;
            inventory.replaceItemStackInSlot(slot, tool, tool.withDurability(tool.getDurability() - 1));
            return aim;
        }
        return null;
    }

    static Aim find(World world, int anchor, Vector3dc feet, Vector3dc goal) {
        Aim best = null;
        double score = feet.distance(goal) - 4;
        int bx = (int) Math.floor(feet.x()), by = (int) Math.floor(feet.y()), bz = (int) Math.floor(feet.z());
        var eyes = new Vector3d(feet).add(0, 1.4, 0);
        int gx = (int) Math.floor(goal.x()), gz = (int) Math.floor(goal.z());
        for (int x = Math.max(bx - 14, gx - 18); x <= Math.min(bx + 14, gx + 18); x++) {
            for (int z = Math.max(bz - 14, gz - 18); z <= Math.min(bz + 14, gz + 18); z++) {
                double horizontal = Math.hypot(x + .5 - feet.x(), z + .5 - feet.z());
                if (horizontal < 5 || horizontal > 14) continue;
                for (int y = by + 1; y <= by + 8; y++) {
                    if (blockAt(world, x, y, z) != anchor) continue;
                    var target = new Vector3d(x + .5, y + .4, z + .5);
                    if (eyes.distanceSquared(target) > 16 * 16 || !clear(world, eyes, target, 0.8)) continue;
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        if (Math.abs(dx) + Math.abs(dz) != 1) continue;
                        for (int dy = 1; dy <= 3; dy++) {
                            var landing = new IslandWorldGenerator.Site(x + dx, y - dy, z + dz, IslandWorldGenerator.SiteKind.PLAIN);
                            double distance = goal.distance(landing.x() + .5, landing.y(), landing.z() + .5);
                            if (distance >= score || !IslandSpawns.safe(world, landing)) continue;
                            var end = new Vector3d(landing.x() + .5, landing.y(), landing.z() + .5);
                            if (!clear(world, new Vector3d(feet).add(0, 1, 0), end.add(0, 1, 0), 0)) continue;
                            score = distance;
                            best = new Aim(x, y, z, landing);
                        }
                    }
                }
            }
        }
        return best;
    }

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        var target = context.getTargetBlock();
        var owner = context.getOwningEntity();
        var buffer = context.getCommandBuffer();
        if (target == null || owner == null || !owner.isValid() || buffer == null) return;
        var body = buffer.getComponent(owner, PvPArenaPlugin.instance.botBodyType);
        var velocity = buffer.getComponent(owner, Velocity.getComponentType());
        var transform = buffer.getComponent(owner, TransformComponent.getComponentType());
        if (body == null || velocity == null || transform == null) return;
        var landing = body.takeHookLanding(target.x, target.y, target.z);
        var world = owner.getStore().getExternalData().getWorld();
        if (landing == null || !IslandSpawns.safe(world, landing)) return;
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator gen) || gen.anchors() == null
            || blockAt(world, target.x, target.y, target.z) != gen.anchors().block()) return;
        var feet = transform.getPosition();
        double dx = landing.x() + .5 - feet.x(), dz = landing.z() + .5 - feet.z();
        double dy = landing.y() - feet.y();
        double flight = Math.clamp(Math.hypot(dx, dz) / 11, .62, 1.32);
        velocity.addInstruction(new Vector3d(dx / flight, dy / flight + 6 * flight, dz / flight),
            PULL, ChangeVelocityType.Set);
    }

    @Override
    protected void simulateFirstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {}

    static IslandWorldGenerator.Site site(Vector3dc point) {
        return new IslandWorldGenerator.Site((int) Math.floor(point.x()), (int) Math.floor(point.y() + .06),
            (int) Math.floor(point.z()), IslandWorldGenerator.SiteKind.PLAIN);
    }

    static int blockAt(World world, int x, int y, int z) {
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        if (section == null || !section.isValid()) return -1;
        var blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
        return blocks == null ? 0 : blocks.get(x, y, z);
    }

    static boolean clear(World world, Vector3dc start, Vector3dc end, double stopShort) {
        double distance = start.distance(end);
        int samples = (int) Math.ceil(distance * 5);
        var point = new Vector3d();
        for (int i = 1; i <= samples && distance * (1 - (double) i / samples) >= stopShort; i++) {
            start.lerp(end, (double) i / samples, point);
            if (blockAt(world, (int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z)) != 0) return false;
        }
        return true;
    }
}
