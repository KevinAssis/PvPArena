package dev.pvparena.world;

import java.util.function.Consumer;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;

public final class TransitCrystal extends SimpleInstantInteraction {
    public static final BuilderCodec<TransitCrystal> CODEC =
        BuilderCodec.builder(TransitCrystal.class, TransitCrystal::new, SimpleInstantInteraction.CODEC).build();

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        if (type != InteractionType.Primary && type != InteractionType.Secondary) return;
        var item = context.getHeldItem();
        var ref = context.getEntity();
        if (item == null || !IslandMobility.CRYSTAL.equals(item.getItemId()) || ref == null || !ref.isValid()
            || context.getCommandBuffer() == null) return;
        var store = ref.getStore();
        var world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (!IslandMobility.available(store, ref) || IslandTerrainReset.isRunning(world)) return;
            var viewer = store.getComponent(ref, PlayerRef.getComponentType());
            if (viewer == null) return;
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
                || (!islands.mobility().launch() && !islands.mobility().travel().enabled())) {
                viewer.sendMessage(Message.raw("As estações de travessia estão desligadas neste mundo."));
                return;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var player = store.getComponent(ref, Player.getComponentType());
            if (transform == null || player == null || player.getPageManager().getCustomPage() instanceof TransitPage) return;
            float yaw = Wayfinding.yaw(store, ref, transform);
            Consumer<String> tell = text -> viewer.sendMessage(Message.raw(text));
            if (IslandMobility.departure(world, islands, transform.getPosition(), yaw, tell) == null) return;
            if (type == InteractionType.Primary) {
                IslandMobility.launchFromStation(ref, store, islands, yaw, tell);
            } else if (islands.mobility().travel().enabled()) {
                player.getPageManager().openCustomPage(ref, store, new TransitPage(viewer));
            } else {
                tell.accept("A viagem rápida está desligada neste mundo.");
            }
        });
    }

    @Override
    protected void simulateFirstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        // The client predicts an instant interaction. Only the authoritative interaction can launch or open the page.
    }
}
