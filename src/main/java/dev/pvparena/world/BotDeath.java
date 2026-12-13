package dev.pvparena.world;

import java.util.ArrayList;

import org.joml.Vector3d;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.gameplay.DeathConfig;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** DeathSystems.DropPlayerDeathItems only runs on players. Apply the world's rules to a competitor NPC. */
final class BotDeath {
    private BotDeath() {}

    static int lost(DeathConfig.ItemsLossMode mode, int quantity, boolean droppable, double percent) {
        return switch (mode) {
            case NONE -> 0;
            case ALL -> quantity;
            case CONFIGURED -> !droppable || percent <= 0 ? 0
                : Math.min(quantity, Math.max(1, (int) Math.floor(quantity * (percent / 100))));
        };
    }

    static Holder<EntityStore> inventory(Store<EntityStore> store, Ref<EntityStore> actor,
                                          CommandBuffer<EntityStore> buffer, TransformComponent transform) {
        var rules = store.getExternalData().getWorld().getDeathConfig();
        var saved = EntityStore.REGISTRY.newHolder();
        var drops = new ArrayList<ItemStack>();
        for (var type : InventoryComponent.EVERYTHING) transfer(type, store, actor, saved, drops, rules);
        // Hytale 0.8.0 excludes the ability bar from InventoryComponent.EVERYTHING.
        transfer(InventoryComponent.AbilitySlots.getComponentType(), store, actor, saved, drops, rules);
        if (transform != null && !drops.isEmpty()) {
            var position = new Vector3d(transform.getPosition()).add(0, 1, 0);
            var entities = ItemComponent.generateItemDrops(store, drops, position, new Rotation3f());
            buffer.addEntities(entities, AddReason.SPAWN);
        }
        return saved;
    }

    @SuppressWarnings("unchecked")
    private static <T extends InventoryComponent> void transfer(ComponentType<EntityStore, T> type,
            Store<EntityStore> store, Ref<EntityStore> actor, Holder<EntityStore> saved,
            ArrayList<ItemStack> drops, DeathConfig rules) {
        var source = store.getComponent(actor, type);
        if (source == null) return;
        var copy = (T) source.clone();
        var bag = copy.getInventory();
        for (short slot = 0; slot < bag.getCapacity(); slot++) {
            var stack = bag.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) continue;
            var item = stack.getItem();
            var worn = !stack.isBroken() && item.getDurabilityLossOnDeath() && rules.getItemsDurabilityLossPercentage() > 0
                ? stack.withIncreasedDurability(-stack.getMaxDurability() * rules.getItemsDurabilityLossPercentage() / 100)
                : stack;
            int lost = lost(rules.getItemsLossMode(), stack.getQuantity(), item.dropsOnDeath(), rules.getItemsAmountLossPercentage());
            if (lost > 0) drops.add(worn.withQuantity(lost));
            if (lost == stack.getQuantity()) bag.removeItemStackFromSlot(slot);
            else if (lost > 0 || worn != stack) bag.replaceItemStackInSlot(slot, stack, worn.withQuantity(stack.getQuantity() - lost));
        }
        saved.putComponent(type, copy);
        source.getInventory().clear();
    }
}
