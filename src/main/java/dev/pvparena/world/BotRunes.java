package dev.pvparena.world;

import java.util.ArrayList;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.AbilityCostType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.CoreItemAbility;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Use Hytale's ability slots and cast interactions for cost, cooldown, effects and hit triggers. */
final class BotRunes {
    static final String ENRAGE = "Rune_Enrage";
    static final String POISON = "Rune_PoisonImbue";
    static final String SHARD = "Ingredient_Rune_Shard";
    private static final String[] CORES = {ENRAGE, POISON};
    private double checkAt;
    private Pending pending;

    private record Pending(Ref<EntityStore> actor, String effect, float before, float cost, double expires) {}

    // Hytale 0.8.0 can run ChangeStat twice for NPCs (simulation and execution).
    // Only reconcile a confirmed buff with the matching double debit, including a clamp at zero.
    static float duplicateDebit(float before, float after, float cost) {
        if (cost <= 0 || before < cost || before - after <= cost) return 0;
        float expected = Math.max(0, before - 2 * cost);
        if (after < expected || after > expected + 2) return 0;
        return Math.min(cost, before - after - cost);
    }

    void verifyCast(Store<EntityStore> store, Ref<EntityStore> actor, double now) {
        if (pending == null) return;
        var cast = pending;
        if (now > cast.expires || !actor.equals(cast.actor)) {
            pending = null;
            return;
        }
        var effects = store.getComponent(actor, EffectControllerComponent.getComponentType());
        if (effects == null || !active(effects, cast.effect)) return;
        pending = null;
        var stats = store.getComponent(actor, EntityStatMap.getComponentType());
        int index = DefaultEntityStatTypes.getMana();
        var mana = stats == null ? null : stats.get(index);
        if (mana == null) return;
        float extra = duplicateDebit(cast.before, mana.get(), cast.cost);
        if (extra > 0) stats.addStatValue(index, extra);
        BotCombatLog.rune(actor, cast.effect, cast.before, mana.get(), extra);
    }

    static boolean core(String id) {
        return ENRAGE.equals(id) || POISON.equals(id);
    }

    static boolean owns(Store<EntityStore> store, Ref<EntityStore> actor, ItemContainer bag, String id) {
        var slots = store.getComponent(actor, InventoryComponent.AbilitySlots.getComponentType());
        return (slots != null && BotEquipment.best(slots.getInventory(), id::equals) >= 0)
            || BotEquipment.best(bag, id::equals) >= 0;
    }

    static boolean worthCasting(String id, double health, double distanceSquared, boolean shooting) {
        if (POISON.equals(id)) return !shooting && distanceSquared <= 36;
        return ENRAGE.equals(id) && health >= .45 && (distanceSquared <= 25 || shooting && distanceSquared < 225);
    }

    private static boolean active(EffectControllerComponent effects, String id) {
        return effects.getActiveEffects().containsKey(EntityEffect.getAssetMap().getIndex(id));
    }

    private static void equip(Store<EntityStore> store, Ref<EntityStore> actor) {
        var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (String id : CORES) {
            short from = BotEquipment.best(bag, id::equals);
            if (from < 0) continue;
            var slots = store.ensureAndGetComponent(actor, InventoryComponent.AbilitySlots.getComponentType());
            if (slots.getInventory().getCapacity() < InventoryComponent.DEFAULT_ABILITIES_CAPACITY) {
                slots.ensureCapacity(InventoryComponent.DEFAULT_ABILITIES_CAPACITY, new ArrayList<>());
            }
            var dest = slots.getInventory();
            short slot = ENRAGE.equals(id) ? 0 : InventoryComponent.ABILITIES_LINE_WIDTH;
            if (ItemStack.isEmpty(dest.getItemStack(slot)) && BotEquipment.best(dest, id::equals) < 0) {
                bag.moveItemStackFromSlotToSlot(from, 1, dest, slot);
            }
        }
    }

    double cast(Store<EntityStore> store, Ref<EntityStore> actor, double now, double distanceSquared, boolean shooting) {
        if (now < checkAt || distanceSquared > 225) return 0;
        checkAt = now + .5;
        var effects = store.getComponent(actor, EffectControllerComponent.getComponentType());
        if (effects == null || active(effects, "Ability_Enrage_Buff") || active(effects, "Ability_Poison_Imbue_Buff")) return 0;
        equip(store, actor);
        var slots = store.getComponent(actor, InventoryComponent.AbilitySlots.getComponentType());
        if (slots == null || slots.getInventory().getCapacity() < InventoryComponent.DEFAULT_ABILITIES_CAPACITY) return 0;
        var stats = store.getComponent(actor, EntityStatMap.getComponentType());
        var manager = store.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        if (stats == null || manager == null) return 0;
        var hp = stats.get(DefaultEntityStatTypes.getHealth());
        var mana = stats.get(DefaultEntityStatTypes.getMana());
        if (hp == null || mana == null) return 0;
        for (short slot = 0; slot < InventoryComponent.DEFAULT_ABILITIES_CAPACITY; slot += InventoryComponent.ABILITIES_LINE_WIDTH) {
            var rune = slots.getInventory().getItemStack(slot);
            if (ItemStack.isEmpty(rune) || !worthCasting(rune.getItemId(), hp.get() / Math.max(1, hp.getMax()), distanceSquared, shooting)
                || !(rune.getItem().getAbility() instanceof CoreItemAbility ability)
                || ability.getCostType() != AbilityCostType.Mana || mana.get() < ability.getCost()
                || !ability.canUseWith(InventoryComponent.getItemInHand(store, actor))) continue;
            var root = RootInteraction.getAssetMap().getAsset(ability.getCastRootId());
            if (root == null) continue;
            var type = slot == 0 ? InteractionType.Ability2 : InteractionType.Ability3;
            var context = InteractionContext.forInteraction(manager, actor, type, store);
            if (context.getOriginalItemType() != rune.getItem()) continue;
            pending = new Pending(actor, ENRAGE.equals(rune.getItemId()) ? "Ability_Enrage_Buff" : "Ability_Poison_Imbue_Buff",
                mana.get(), ability.getCost(), now + 1);
            manager.queueExecuteChain(manager.initChain(type, context, root, false));
            checkAt = now + ability.getCooldownS();
            BotCombatLog.gear(actor, "cast", rune.getItemId());
            return POISON.equals(rune.getItemId()) ? .5 : .1;
        }
        return 0;
    }
}
