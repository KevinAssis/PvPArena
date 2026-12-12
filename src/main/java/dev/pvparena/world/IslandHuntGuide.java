package dev.pvparena.world;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.joml.Vector3d;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDrop;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;

import dev.pvparena.state.CombatEffects;
import dev.pvparena.state.GameManager;
import dev.pvparena.world.IslandCreatures.Creature;

public final class IslandHuntGuide extends AbstractCommand {
    private static final int HABITAT_RANGE = 192;
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}");
    private final RequiredArg<String> target = withRequiredArg("criatura", "Nome ou ID da criatura", ArgTypes.GREEDY_STRING);

    public IslandHuntGuide() {
        super("pvpcaca", "Consulta saque, vida, valor de abate e habitat de uma criatura");
        requireNoPermission();
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
        if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
        var ref = context.senderAsPlayerRef();
        if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
        var store = ref.getStore();
        return CompletableFuture.runAsync(() -> lookup(context, ref, store), store.getExternalData().getWorld());
    }

    private void lookup(CommandContext context, Ref<EntityStore> ref, Store<EntityStore> store) {
        if (!ref.isValid() || ref.getStore() != store) return;
        var world = store.getExternalData().getWorld();
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)) {
            context.sendMessage(Message.raw("O guia de caça descreve apenas as ilhas PvP."));
            return;
        }
        var viewer = store.getComponent(ref, PlayerRef.getComponentType());
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (viewer == null || transform == null) return;
        String query = normalized(context.get(target));
        if (query.isEmpty()) return;
        var catalog = IslandCreatures.catalog();
        var creature = catalog.stream().filter(c -> normalized(c.id()).equals(query)).findFirst().orElse(null);
        if (creature == null) {
            var matches = catalog.stream().filter(c -> normalized(c.id()).contains(query)
                || normalized(translatedName(c, viewer.getLanguage())).contains(query)).toList();
            if (matches.size() != 1) {
                context.sendMessage(Message.raw(matches.isEmpty() ? "Nenhuma criatura encontrada."
                    : "Use /pvpcaca com um destes IDs: " + String.join(", ", matches.stream().map(Creature::id).limit(12).toList())
                        + (matches.size() > 12 ? " … Refine a busca para ver outras." : "")));
                return;
            }
            creature = matches.getFirst();
        }

        var config = GameManager.getConfig(store);
        var effects = CombatEffects.of(GameManager.getScore(ref, store, config), config);
        String points = !config.countNonPlayerKills() || creature.hp() <= 0 ? "sem pontos de abate pelas regras atuais"
            : GameManager.formatScore(effects.creaturePoints(creature.hp(), config.creaturePointsHp())) + " ponto(s) estimado(s) por abate"
                + (GameManager.VictoryMode.of(config) == GameManager.VictoryMode.RACE ? " · vitória definida pela corrida" : "");
        context.sendMessage(Message.raw(translatedName(creature, viewer.getLanguage()) + " · " + creature.id()
            + " · " + (creature.hp() > 0 ? creature.hp() + " HP base" : "HP base indisponível") + " · " + points));

        var drops = drops(creature);
        if (drops.isEmpty()) {
            context.sendMessage(Message.raw("Nenhum saque registrado nas tabelas do papel desta criatura."));
        } else {
            var listing = Message.raw("Saques possíveis: ");
            for (int i = 0; i < Math.min(drops.size(), 12); i++) {
                if (i > 0) listing.insert(", ");
                var item = Item.getAssetMap().getAsset(drops.get(i));
                listing.insert(item == null ? Message.raw(drops.get(i)) : item.getTranslationMessage());
            }
            if (drops.size() > 12) listing.insert(" …");
            context.sendMessage(listing);
        }

        var position = transform.getPosition();
        var sighting = nearbyCreature(store, position, creature.id());
        if (sighting != null) context.sendMessage(Message.raw(
            "Vista perto de " + approximate(sighting.x(), 32) + " / " + approximate(sighting.y(), 8) + " / "
                + approximate(sighting.z(), 32) + " · coordenadas aproximadas, a criatura pode se mover."));
        if (!creature.eligible() || config.creatureDistance() == 0) {
            context.sendMessage(Message.raw("A criatura está fora do sorteio de fauna terrestre deste mundo."));
            return;
        }
        int seed = (int) world.getWorldConfig().getSeed();
        var fauna = islands.fauna();
        String id = creature.id();
        int distance = config.creatureDistance();
        int range = Math.max(HABITAT_RANGE, distance + 64);
        var habitat = islands.spawnSites(seed, position.x(), position.z(), range).stream()
            .filter(site -> site.kind() != IslandWorldGenerator.SiteKind.WORKSHOP)
            .filter(site -> fauna.allows(fauna.region(seed, site.x(), site.z()), id))
            .filter(site -> {
                double delta = IslandSpawns.distanceSquared(site, position);
                return delta >= distance * distance && delta <= range * range;
            })
            .filter(site -> IslandSpawns.safe(world, site))
            .min(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, position)));
        var regions = new ArrayList<String>();
        if (fauna.regionSize() == 0) regions.add("terras secas das ilhas");
        else {
            if (fauna.hostileChance() < 1 && fauna.calm().contains(id)) regions.add("regiões tranquilas");
            if (fauna.hostileChance() > 0 && fauna.hostile().contains(id)) regions.add("regiões hostis");
        }
        if (regions.isEmpty()) {
            context.sendMessage(Message.raw("A fauna regional está ativa e esta criatura está fora das listas configuradas."));
            return;
        }
        context.sendMessage(Message.raw("Habitat: " + String.join(" e ", regions)
            + habitat.map(site -> " · ponto elegível mais próximo: " + site.x() + " / " + site.y() + " / " + site.z()
                + " · o aparecimento é aleatório.").orElse(" · nenhum ponto elegível carregado no entorno.")));
    }

    private static Vector3d nearbyCreature(Store<EntityStore> store, Vector3d position, String id) {
        var spatial = store.getResource(EntityModule.get().getEntitySpatialResourceType());
        List<Ref<EntityStore>> refs = SpatialResource.getThreadLocalReferenceList();
        refs.clear();
        spatial.getSpatialStructure().collect(position, HABITAT_RANGE, refs);
        Vector3d best = null;
        double nearest = (double) HABITAT_RANGE * HABITAT_RANGE;
        for (var ref : refs) {
            if (!ref.isValid() || store.getComponent(ref, DeathComponent.getComponentType()) != null) continue;
            var npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc == null || !id.equals(npc.getRoleName())) continue;
            var target = store.getComponent(ref, TransformComponent.getComponentType());
            if (target == null) continue;
            double distance = target.getPosition().distanceSquared(position);
            if (distance < nearest) {
                nearest = distance;
                best = target.getPosition();
            }
        }
        return best;
    }

    private static int approximate(double position, int step) {
        return Math.floorDiv((int) Math.floor(position), step) * step + step / 2;
    }

    static List<String> drops(Creature creature) {
        return Stream.of(creature.dropList(), creature.inventoryDropList()).filter(key -> key != null && !key.isBlank())
            .distinct().map(key -> ItemDropList.getAssetMap().getAsset(key)).filter(list -> list != null)
            .flatMap(list -> list.getContainer().getAllDrops(new ArrayList<>()).stream())
            .map(ItemDrop::getItemId).distinct().sorted().toList();
    }

    private static String translatedName(Creature creature, String language) {
        if (creature.nameKey() == null || creature.nameKey().isBlank()) return creature.id();
        var localized = I18nModule.get().getMessage(language, creature.nameKey());
        return localized == null || localized.isBlank() ? creature.id() : localized;
    }

    private static String normalized(String value) {
        return ACCENTS.matcher(Normalizer.normalize(value.strip(), Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
