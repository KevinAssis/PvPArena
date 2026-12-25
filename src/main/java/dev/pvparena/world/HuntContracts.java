package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDrop;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.GameManager;

public final class HuntContracts extends AbstractCommand {
    public HuntContracts() {
        super("pvpcontrato", "server.pvp.command.pvpcontrato.description");
        addAliases("pvpcontract");
        requireNoPermission();
        addSubCommand(new Accept());
        addSubCommand(new Cancel());
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        return onWorld(context, ref -> {
            var config = GameManager.getConfig(ref.getStore());
            var score = GameManager.getScore(ref, ref.getStore(), config);
            if (score == null || score.huntTarget().isEmpty()) {
                context.sendMessage(L10n.message("pvp.command.contract.howTo"));
            } else {
                context.sendMessage(L10n.message("pvp.command.contract.progress").param("target", score.huntTarget()).param("progress", score.huntProgress()).param("total", config.extras().huntKills()));
            }
        });
    }

    static boolean available(PvPConfig config, IslandFauna.Rules fauna, String id) {
        return config.creatureDistance() > 0 && (fauna.regionSize() == 0
            || (fauna.hostileChance() < 1 && fauna.calm().contains(id))
            || (fauna.hostileChance() > 0 && fauna.hostile().contains(id)));
    }

    private static final class Accept extends AbstractCommand {
        private final RequiredArg<String> species = withRequiredArg("criatura", "server.pvp.command.arg.contractCreature", ArgTypes.STRING);

        Accept() {
            super("aceitar", "server.pvp.command.aceitar.description");
            addAliases("accept");
            requireNoPermission();
        }

        @Override
        protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
            return onWorld(context, ref -> {
                var store = ref.getStore();
                var config = GameManager.getConfig(store);
                if (!config.iniciado() || !config.extras().hunts()
                    || !(store.getExternalData().getWorld().getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)) {
                    context.sendMessage(L10n.message("pvp.command.contract.unavailable"));
                    return;
                }
                String id = context.get(species);
                var fauna = islands.fauna();
                var creature = IslandCreatures.catalog().stream().filter(c -> c.id().equalsIgnoreCase(id) && c.eligible())
                    .filter(c -> available(config, fauna, c.id())).findFirst().orElse(null);
                if (creature == null) {
                    context.sendMessage(L10n.message("pvp.command.contract.excluded"));
                    return;
                }
                var score = store.ensureAndGetComponent(ref, Pontuacao.getComponentType());
                if (!java.util.Objects.equals(score.matchId(), config.matchId())) score.reset(config.matchId());
                if (!score.huntTarget().isEmpty()) {
                    context.sendMessage(L10n.message("pvp.command.contract.alreadyActive"));
                    return;
                }
                score.huntTarget(creature.id());
                score.huntProgress(0);
                var rules = config.extras();
                PlayerRef viewer = store.getComponent(ref, PlayerRef.getComponentType());
                String rewards = (rules.huntItemCount() > 0 ? rules.huntItemCount() + " × " + rules.huntItem() + " · " : "")
                    + (rules.huntLoot() ? L10n.text(viewer, "pvp.command.contract.lootRoll") + " · " : "")
                    + L10n.text(viewer, "pvp.command.contract.bonusPoints", GameManager.formatScore(rules.huntPoints()));
                context.sendMessage(L10n.message("pvp.command.contract.accepted")
                    .param("count", rules.huntKills()).param("creature", creature.id()).param("rewards", rewards));
            });
        }
    }

    private static final class Cancel extends AbstractCommand {
        Cancel() {
            super("cancelar", "server.pvp.command.cancelar.description");
            addAliases("cancel");
            requireNoPermission();
        }

        @Override
        protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
            return onWorld(context, ref -> {
                var store = ref.getStore();
                var score = GameManager.getScore(ref, store, GameManager.getConfig(store));
                if (score == null || score.huntTarget().isEmpty()) {
                    context.sendMessage(L10n.message("pvp.command.contract.noContract"));
                    return;
                }
                score.huntTarget("");
                score.huntProgress(0);
                context.sendMessage(L10n.message("pvp.command.contract.canceled"));
            });
        }
    }

    private static CompletableFuture<Void> onWorld(CommandContext context, Consumer<Ref<EntityStore>> action) {
        if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        return CompletableFuture.runAsync(() -> {
            if (ref.isValid() && ref.getStore() == store) action.accept(ref);
        }, store.getExternalData().getWorld());
    }

    public static void defeated(Store<EntityStore> store, Ref<EntityStore> ref, Pontuacao score, PvPConfig config, String species) {
        var rules = config.extras();
        if (!rules.hunts() || species == null || !species.equals(score.huntTarget())) return;
        int progress = score.huntProgress() + 1;
        score.huntProgress(progress);
        var player = store.getComponent(ref, PlayerRef.getComponentType());
        if (progress < rules.huntKills()) {
            if (player != null) player.sendMessage(L10n.message("pvp.command.contract.kill").param("progress", progress).param("total", rules.huntKills()).param("species", species));
            return;
        }
        score.huntTarget("");
        score.huntProgress(0);
        GameManager.awardBonus(score, config, "Contrato concluído · " + species, rules.huntPoints());
        var rewards = new ArrayList<ItemStack>();
        if (rules.huntItemCount() > 0) rewards.add(new ItemStack(rules.huntItem().strip(), rules.huntItemCount()));
        if (rules.huntLoot()) {
            IslandCreatures.catalog().stream().filter(c -> c.id().equals(species)).findFirst()
                .map(IslandCreatures.Creature::dropList).ifPresent(id -> rollLoot(id, rewards));
        }
        UUID match = config.matchId();
        store.getExternalData().getWorld().execute(() -> {
            if (!ref.isValid() || ref.getStore() != store || !java.util.Objects.equals(match, config.matchId())) return;
            for (ItemStack reward : rewards) give(store, ref, reward);
            if (player != null) player.sendMessage(L10n.message("pvp.command.contract.completed").param("species", species));
        });
    }

    private static void rollLoot(String id, List<ItemStack> rewards) {
        var table = ItemDropList.getAssetMap().getAsset(id);
        if (table == null) return;
        var items = new ArrayList<ItemDrop>();
        var random = ThreadLocalRandom.current();
        table.getContainer().populateDrops(items, random::nextDouble, id);
        for (var item : items) {
            int amount = item.getRandomQuantity(random);
            if (amount > 0) rewards.add(new ItemStack(item.getItemId(), amount, item.getMetadata()));
        }
    }

    static void give(Store<EntityStore> store, Ref<EntityStore> ref, ItemStack stack) {
        var remaining = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING).addItemStack(stack).getRemainder();
        if (ItemStack.isEmpty(remaining)) return;
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var drop = ItemComponent.generateItemDrop(store, remaining, transform.getPosition(), transform.getRotation(), 0, .2f, 0);
        if (drop != null) store.addEntity(drop, AddReason.SPAWN);
    }
}
