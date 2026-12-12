package dev.pvparena.world;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.BasicCustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;

public final class FieldGuidepost extends SimpleInstantInteraction {
    static final String ID = "PvP_Field_Guidepost";
    public static final BuilderCodec<FieldGuidepost> CODEC =
        BuilderCodec.builder(FieldGuidepost.class, FieldGuidepost::new, SimpleInstantInteraction.CODEC).build();

    @Override
    protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        var actor = context.getEntity();
        var target = context.getTargetBlock();
        if (type != InteractionType.Use || actor == null || !actor.isValid() || target == null
            || context.getCommandBuffer() == null) return;
        var store = actor.getStore();
        var world = store.getExternalData().getWorld();
        int x = target.x, y = target.y, z = target.z;
        world.execute(() -> {
            if (!IslandMobility.available(store, actor) || IslandTerrainReset.isRunning(world)
                || !(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
                || islands.trails().sign() == 0) return;
            var player = store.getComponent(actor, Player.getComponentType());
            var viewer = store.getComponent(actor, PlayerRef.getComponentType());
            var position = store.getComponent(actor, TransformComponent.getComponentType());
            if (player == null || viewer == null || position == null
                || position.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 36) return;
            var chunks = world.getChunkStore();
            var ref = chunks.getChunkSectionReferenceAtBlock(x, y, z);
            if (ref == null || !ref.isValid()) return;
            var section = chunks.getStore().getComponent(ref, BlockSection.getComponentType());
            if (section == null || section.get(x, y, z) != islands.trails().sign()) return;
            var extras = dev.pvparena.state.GameManager.getConfig(store).extras();
            player.getPageManager().openCustomPage(actor, store, new Guide(viewer, extras.hunts(), islands.trails().chance() > 0));
        });
    }

    @Override
    protected void simulateFirstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        // The server verifies distance and the block before opening the guide.
    }

    private static final class Guide extends BasicCustomUIPage {
        private final boolean hunts;
        private final boolean shortcuts;

        Guide(PlayerRef player, boolean hunts, boolean shortcuts) {
            super(player, CustomPageLifetime.CanDismiss);
            this.hunts = hunts;
            this.shortcuts = shortcuts;
        }

        @Override
        public void build(UICommandBuilder builder) {
            builder.append("PvPFieldGuide.ui");
            builder.set("#Contracts.Text", hunts
                ? "Contratos · use /pvpcontrato aceitar <ID> para caçar por uma recompensa pessoal."
                : "Caça livre · procure os habitats do guia e aproveite o saque natural das criaturas.");
            builder.set("#Shortcuts.Text", shortcuts
                ? "Atalhos · plataformas espaçadas ligam algumas ilhas. Leve o planador para a travessia."
                : "Travessias · use pontes, planadores e estações habilitadas para mudar de ilha.");
        }
    }
}
