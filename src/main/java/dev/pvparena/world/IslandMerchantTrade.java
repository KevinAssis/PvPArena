package dev.pvparena.world;

import com.hypixel.hytale.builtin.adventure.shop.barter.BarterPage;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.npc.components.NPCComponent;

import dev.pvparena.state.GameManager;

public final class IslandMerchantTrade extends SimpleInstantInteraction {
    public static final BuilderCodec<IslandMerchantTrade> CODEC = BuilderCodec.builder(
        IslandMerchantTrade.class, IslandMerchantTrade::new, SimpleInstantInteraction.CODEC).build();
    static final String USE = "PvP_Open_Merchant";
    private static final String SHOP = "PvP_Scrap_Merchant";

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        var actor = context.getEntity();
        var target = context.getTargetEntity();
        if (actor == null || target == null || !actor.isValid() || !target.isValid()
            || actor.getStore() != target.getStore()) return;
        var store = actor.getStore();
        var world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (!IslandMobility.available(store, actor) || !target.isValid() || IslandTerrainReset.isRunning(world)
                || !(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator)
                || !GameManager.getConfig(store).extras().vendors()) return;
            var merchant = store.getComponent(target, NPCComponent.getComponentType());
            var player = store.getComponent(actor, Player.getComponentType());
            var viewer = store.getComponent(actor, PlayerRef.getComponentType());
            var from = store.getComponent(actor, TransformComponent.getComponentType());
            var to = store.getComponent(target, TransformComponent.getComponentType());
            if (merchant == null || !IslandEncounters.VENDOR.equals(merchant.getRoleName()) || player == null || viewer == null
                || from == null || to == null || from.getPosition().distanceSquared(to.getPosition()) > 25) return;
            player.getPageManager().openCustomPage(actor, store, new BarterPage(viewer, SHOP));
        });
    }

    @Override
    protected void simulateFirstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {}
}
