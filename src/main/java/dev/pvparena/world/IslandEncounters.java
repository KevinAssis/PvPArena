package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.Objects;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.dependency.SystemGroupDependency;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.Competitor;
import dev.pvparena.state.GameManager;

public final class IslandEncounters implements Resource<EntityStore> {
    static final String VENDOR = "PvP_Merchant";
    private static final int RADIUS = 80;

    private static final class Reward {
        private static final BuilderCodec<Reward> CODEC = BuilderCodec.builder(Reward.class, Reward::new)
            .append(new KeyedCodec<>("Player", Codec.UUID_STRING), (r, v) -> r.player = v, r -> r.player).add()
            .append(new KeyedCodec<>("Item", Codec.STRING), (r, v) -> r.item = v, r -> r.item).add()
            .append(new KeyedCodec<>("Count", Codec.INTEGER), (r, v) -> r.count = v, r -> r.count).add().build();

        private UUID player;
        private String item;
        private int count;

        Reward() {}
        Reward(UUID player, String item, int count) {
            this.player = player;
            this.item = item;
            this.count = count;
        }
    }

    public static final BuilderCodec<IslandEncounters> CODEC = BuilderCodec.builder(IslandEncounters.class, IslandEncounters::new)
        .append(new KeyedCodec<>("Rewards", ArrayCodec.ofBuilderCodec(Reward.CODEC, Reward[]::new)),
            (state, rewards) -> state.rewards.addAll(List.of(rewards)),
            state -> state.rewards.toArray(Reward[]::new)).add().build();

    private final List<Reward> rewards = new ArrayList<>();
    private final Set<IslandWorldGenerator.Site> claimed = new HashSet<>();
    private IslandWorldGenerator currentGenerator;
    private final Map<IslandWorldGenerator.Site, Ref<EntityStore>> merchants = new HashMap<>();
    private final Map<IslandWorldGenerator.Site, Ref<EntityStore>> guardians = new HashMap<>();
    private UUID match;
    private double elapsed;
    private double checkAt;
    private long observer;

    public IslandEncounters() {}

    public static final class Guardian implements Component<EntityStore> {
        final Map<UUID, Double> damage = new HashMap<>();
        UUID match;
        String item;
        int count;
        IslandWorldGenerator.Site site;

        public Guardian() {}

        @Override public Guardian clone() {
            var copy = new Guardian();
            copy.damage.putAll(damage);
            copy.match = match;
            copy.item = item;
            copy.count = count;
            copy.site = site;
            return copy;
        }
    }

    public static final class Clock extends TickingSystem<EntityStore> {
        @Override public void tick(float dt, int index, Store<EntityStore> store) {
            var world = store.getExternalData().getWorld();
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)
                || IslandTerrainReset.isRunning(world)) return;
            var settings = GameManager.getConfig(store).extras();
            var state = store.getResource(PvPArenaPlugin.instance.encountersType);
            if (!settings.guardians() && !settings.vendors() && state.rewards.isEmpty()
                && state.merchants.isEmpty() && state.guardians.isEmpty()) return;
            state.elapsed += dt;
            if (state.elapsed < state.checkAt) return;
            state.checkAt = state.elapsed + 6;
            world.execute(() -> {
                if (!IslandTerrainReset.isRunning(world) && world.getChunkStore().getGenerator() == generator) {
                    state.populate(world, store, generator);
                }
            });
        }
    }

    private void populate(World world, Store<EntityStore> store, IslandWorldGenerator generator) {
        var config = GameManager.getConfig(store);
        var settings = config.extras();
        pay(store);
        boolean reset = currentGenerator != generator;
        if (!settings.vendors() || reset) clear(store, merchants);
        if (!settings.guardians() || !config.iniciado() || reset || !Objects.equals(match, config.matchId())) {
            clear(store, guardians);
            claimed.clear();
            match = config.matchId();
        }
        currentGenerator = generator;
        var players = new ArrayList<>(world.getPlayerRefs());
        if (players.isEmpty()) return;
        var player = players.get((int) Math.floorMod(observer++, players.size()));
        var actor = player.getReference();
        if (actor == null || !actor.isValid() || actor.getStore() != store) return;
        var transform = store.getComponent(actor, TransformComponent.getComponentType());
        if (transform == null) return;
        var position = transform.getPosition();
        int seed = (int) world.getWorldConfig().getSeed();
        merchants.values().removeIf(ref -> !ref.isValid());
        guardians.values().removeIf(ref -> !ref.isValid());
        boolean vendorPlaced = false;
        boolean guardianPlaced = false;
        int cx = ((int) Math.floor(position.x)) >> ChunkUtil.BITS;
        int cz = ((int) Math.floor(position.z)) >> ChunkUtil.BITS;
        for (int x = cx - 2; x <= cx + 2; x++) for (int z = cz - 2; z <= cz + 2; z++) {
            if (settings.vendors() && !vendorPlaced) {
                for (var area : generator.workshopsCenteredInChunk(seed, x, z)) {
                    if (draw(seed, area, 0x13BD74) >= settings.vendorChance()) continue;
                    var site = new IslandWorldGenerator.Site(area.x() - area.radius() + 2, area.y() + 1, area.z(),
                        IslandWorldGenerator.SiteKind.WORKSHOP);
                    if (!merchants.containsKey(site)) {
                        var entity = spawn(world, store, site, VENDOR, null, position, 4);
                        if (entity != null) {
                            merchants.put(site, entity);
                            vendorPlaced = true;
                            break;
                        }
                    }
                }
            }
            if (settings.guardians() && config.iniciado() && !guardianPlaced) {
                for (var area : generator.arenasInChunk(seed, x, z)) {
                    if (draw(seed, area, 0x47AA04) >= settings.guardianChance()) continue;
                    var site = new IslandWorldGenerator.Site(area.x() + area.radius() / 2, area.y() + 1, area.z(),
                        IslandWorldGenerator.SiteKind.ARENA);
                    if (guardians.containsKey(site) || claimed.contains(site)) continue;
                    var loot = new Guardian();
                    loot.match = config.matchId();
                    loot.item = settings.guardianItem();
                    loot.count = settings.guardianCount();
                    loot.site = site;
                    var entity = spawn(world, store, site, settings.guardianRole(), loot, position, 14);
                    if (entity != null) {
                        guardians.put(site, entity);
                        player.sendMessage(L10n.message("pvp.world.guardianSpotted")
                            .param("x", site.x()).param("y", site.y()).param("z", site.z()));
                        guardianPlaced = true;
                        break;
                    }
                }
            }
        }
    }

    private static void clear(Store<EntityStore> store, Map<IslandWorldGenerator.Site, Ref<EntityStore>> entities) {
        for (var ref : entities.values()) if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
        entities.clear();
    }

    private static double draw(int seed, Arena area, int salt) {
        return new java.util.SplittableRandom(IslandScatter.mix(seed ^ salt, area.x(), area.z(), area.y())).nextDouble();
    }

    private static Ref<EntityStore> spawn(World world, Store<EntityStore> store, IslandWorldGenerator.Site site,
                                          String role, Guardian guardian, Vector3d near, int minDistance) {
        double distance = IslandSpawns.distanceSquared(site, near);
        if (distance > RADIUS * RADIUS || distance < minDistance * minDistance
            || !IslandSpawns.safe(world, site) || IslandSpawns.occupied(world, site)) return null;
        var npc = NPCPlugin.get();
        int roleId = npc.getIndex(role);
        if (roleId < 0) return null;
        var result = npc.spawnEntity(store, roleId, new Vector3d(site.x() + .5, site.y(), site.z() + .5),
            new Rotation3f(), null, (entity, holder, accessor) -> {
                holder.putComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
                holder.putComponent(Nameplate.getComponentType(), new Nameplate(guardian == null ? "Mercador de sucata" : "Guardião da arena"));
                if (guardian != null) holder.putComponent(PvPArenaPlugin.instance.guardianType, guardian);
            }, null);
        return result == null ? null : result.left();
    }

    public static final class Contribution extends DamageEventSystem {
        @Override public Query<EntityStore> getQuery() { return PvPArenaPlugin.instance.guardianType; }

        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemGroupDependency<>(Order.AFTER, DamageModule.get().getFilterDamageGroup()),
                new SystemDependency<>(Order.BEFORE, DamageSystems.ApplyDamage.class));
        }

        @Override
        public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                           CommandBuffer<EntityStore> buffer, Damage damage) {
            if (damage.isCancelled() || !Float.isFinite(damage.getAmount()) || damage.getAmount() <= 0
                || !(damage.getSource() instanceof Damage.EntitySource source)) return;
            var actor = source.getRef();
            if (actor == null || !actor.isValid() || actor.getStore() != store || !Competitor.belongs(actor, store)) return;
            var id = Competitor.idOf(actor, store);
            if (id == null) return;
            var stats = chunk.getComponent(index, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            if (hp == null || hp.get() <= hp.getMin()) return;
            double actual = Math.min(Math.round(damage.getAmount()), hp.get() - hp.getMin());
            if (actual > 0) chunk.getComponent(index, PvPArenaPlugin.instance.guardianType).damage.merge(id, actual, Double::sum);
        }
    }

    public static void defeated(Store<EntityStore> store, Ref<EntityStore> target) {
        var guardian = store.getComponent(target, PvPArenaPlugin.instance.guardianType);
        if (guardian == null || guardian.count <= 0) return;
        var world = store.getExternalData().getWorld();
        world.execute(() -> {
            var config = GameManager.getConfig(store);
            var state = store.getResource(PvPArenaPlugin.instance.encountersType);
            if (state.claimed.contains(guardian.site) || !Objects.equals(config.matchId(), guardian.match)) return;
            state.claimed.add(guardian.site);
            for (var share : split(guardian.damage, guardian.count).entrySet()) {
                if (share.getValue() > 0) state.rewards.add(new Reward(share.getKey(), guardian.item, share.getValue()));
            }
            state.pay(store);
        });
    }

    private void pay(Store<EntityStore> store) {
        if (rewards.isEmpty()) return;
        var present = new HashMap<UUID, Ref<EntityStore>>();
        for (var player : Competitor.list(store)) {
            if (player.present() && store.getComponent(player.ref(), DeathComponent.getComponentType()) == null) {
                present.put(player.id(), player.ref());
            }
        }
        rewards.removeIf(reward -> {
            var ref = present.get(reward.player);
            if (ref == null) return false;
            HuntContracts.give(store, ref, new ItemStack(reward.item, reward.count));
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player != null) player.sendMessage(L10n.message("pvp.world.guardianLoot")
                .param("count", reward.count).param("item", reward.item));
            return true;
        });
    }

    private record Share(UUID id, int whole, double remainder) {}

    static Map<UUID, Integer> split(Map<UUID, Double> damage, int count) {
        double total = damage.values().stream().mapToDouble(Double::doubleValue).sum();
        if (!(total > 0)) return Map.of();
        List<Share> shares = damage.entrySet().stream().map(entry -> {
            double exact = count * entry.getValue() / total;
            int whole = (int) Math.floor(exact);
            return new Share(entry.getKey(), whole, exact - whole);
        }).sorted(Comparator.comparingDouble(Share::remainder).reversed().thenComparing(Share::id)).toList();
        int left = count - shares.stream().mapToInt(Share::whole).sum();
        var result = new LinkedHashMap<UUID, Integer>();
        for (int i = 0; i < shares.size(); i++) {
            var share = shares.get(i);
            result.put(share.id(), share.whole() + (i < left ? 1 : 0));
        }
        return result;
    }

    @Override public IslandEncounters clone() {
        var copy = new IslandEncounters();
        copy.rewards.addAll(rewards);
        return copy;
    }
}
