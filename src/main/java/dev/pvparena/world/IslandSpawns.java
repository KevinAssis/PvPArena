package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig;
import com.hypixel.hytale.server.core.asset.type.gameplay.MutableDeathConfig;
import com.hypixel.hytale.server.core.asset.type.gameplay.respawn.RespawnController;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.state.GameManager;
import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;

public final class IslandSpawns {
    private static final Set<World> STARTING = ConcurrentHashMap.newKeySet();
    private static final int SPAWN_CHUNK_FLAGS = GetChunkFlags.HIGH_PRIORITY | GetChunkFlags.SET_TICKING;

    private IslandSpawns() {}

    public static void install(World world) {
        if (world.getDeathConfig().getRespawnController() instanceof Respawn) return;
        var config = new MutableDeathConfig(world.getDeathConfig());
        config.setRespawnController(new Respawn());
        world.getWorldConfig().setDeathConfigOverride(config);
        world.getWorldConfig().markChanged();
    }

    public static void protectInitialSpawn(World world, Ref<EntityStore> player) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) return;
        var store = player.getStore();
        if (store.getComponent(player, PvPArenaPlugin.instance.islandFallResistance) != null) return;
        var transform = store.getComponent(player, TransformComponent.getComponentType());
        int seed = (int) world.getWorldConfig().getSeed();
        var start = generator.getSpawnPoints(seed)[0].getPosition();
        if (transform == null || transform.getPosition().distanceSquared(start) > .25) return;
        Site origin = new Site((int) Math.floor(start.x()), (int) Math.floor(start.y()),
            (int) Math.floor(start.z()), SiteKind.PLAIN);
        if (generator.isolated(seed, origin)) IslandFall.grant(store, player);
    }

    public static boolean isStarting(World world) {
        return STARTING.contains(world);
    }

    public static void distribute(World world, Store<EntityStore> store, Vector3dc preferredCenter, Runnable begin) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) {
            begin.run();
            return;
        }
        if (!STARTING.add(world)) return;
        install(world);
        var players = world.getPlayerRefs().stream().map(PlayerRef::getReference)
            .filter(ref -> ref != null && ref.isValid() && ref.getStore() == store
                && store.getComponent(ref, DeathComponent.getComponentType()) == null).toList();
        if (players.isEmpty()) {
            STARTING.remove(world);
            return;
        }
        Vector3dc center = preferredCenter == null ? midpoint(world, store, null) : preferredCenter;
        int radius = GameManager.getConfig(store).spawnRadius();
        selectInitialSites(world, generator, center, radius, players.size()).thenComposeAsync(assigned -> {
            if (assigned.size() != players.size()) {
                world.sendMessage(L10n.message("pvp.world.noStarterSites"));
                return CompletableFuture.completedFuture(false);
            }
            // A search may span multiple ticks. Re-request the selected sections before moving anyone.
            var ready = assigned.stream().map(site -> prepareSite(world, site)).toList();
            return CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new)).thenComposeAsync(ignored -> {
                if (ready.stream().anyMatch(check -> !check.join()) || assigned.stream().anyMatch(site -> !safe(world, site))) {
                    world.sendMessage(L10n.message("pvp.world.unsafeStarterSite"));
                    return CompletableFuture.completedFuture(false);
                }
                var arrivals = new ArrayList<CompletableFuture<Void>>();
                for (int i = 0; i < players.size(); i++) {
                    var ref = players.get(i);
                    if (ref.isValid()) arrivals.add(teleport(store, ref, assigned.get(i)));
                }
                return CompletableFuture.allOf(arrivals.toArray(CompletableFuture[]::new))
                    .orTimeout(30, TimeUnit.SECONDS).thenApply(done -> !arrivals.isEmpty());
            }, world);
        }, world).whenCompleteAsync((ready, failure) -> {
            STARTING.remove(world);
            if (failure != null) {
                PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                    .log("Falha ao preparar os pontos iniciais em %s", world.getName());
                world.sendMessage(L10n.message("pvp.world.arrivalPrepFailed"));
                return;
            }
            if (ready) begin.run();
        }, world);
    }

    static CompletableFuture<List<Site>> selectInitialSites(World world, IslandWorldGenerator generator, Vector3dc center,
                                                            int radius, int count) {
        // All points within half the distance satisfy the full cap between any pair.
        double limit = count > 1 ? radius / 2.0 : radius;
        var search = search(world, generator, center, limit);
        var assigned = new ArrayList<Site>();
        CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
        for (int i = 0; i < count; i++) {
            int expected = i;
            pending = pending.thenComposeAsync(ignored -> {
                if (assigned.size() != expected) return CompletableFuture.completedFuture(null);
                return search.next(search.spread(assigned), site -> true).thenAccept(site -> {
                    if (site != null) assigned.add(site);
                });
            }, world);
        }
        return pending.thenApply(ignored -> List.copyOf(assigned));
    }

    static CompletableFuture<Boolean> prepareSite(World world, Site site) {
        int x = site.x(), y = site.y(), z = site.z();
        if (y < 1 || y + 1 >= ChunkUtil.HEIGHT) return CompletableFuture.completedFuture(false);
        var chunks = world.getChunkStore();
        return chunks.getChunkSectionReferenceAtBlockAsync(x, y - 1, z, SPAWN_CHUNK_FLAGS).thenComposeAsync(floor -> {
            if (floor == null || !floor.isValid()) return CompletableFuture.completedFuture(false);
            if (ChunkUtil.chunkCoordinate(y - 1) == ChunkUtil.chunkCoordinate(y + 1)) {
                return CompletableFuture.completedFuture(true);
            }
            return chunks.getChunkSectionReferenceAtBlockAsync(x, y + 1, z, SPAWN_CHUNK_FLAGS)
                .thenApply(head -> head != null && head.isValid());
        }, world);
    }

    public static void placeLateJoin(World world, Store<EntityStore> store, Ref<EntityStore> ref) {
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) return;
        var config = GameManager.getConfig(store);
        if (config.iniciado()) {
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player != null) dev.pvparena.state.MatchTeams.get(store).enroll(player.getUuid(), config);
        }
        var score = store.getComponent(ref, Pontuacao.getComponentType());
        if (!config.iniciado() || (score != null && Objects.equals(config.matchId(), score.matchId()))) return;
        var match = config.matchId();
        store.ensureAndGetComponent(ref, Pontuacao.getComponentType()).reset(match);
        giveStartingItems(store, ref);
        locate(world, generator, store, ref, false).thenAcceptAsync(site -> {
            if (site != null && ref.isValid() && config.iniciado() && Objects.equals(match, config.matchId())) {
                teleport(store, ref, site);
            }
        }, world).exceptionally(failure -> {
            PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                .log("Falha ao distribuir jogador que entrou durante a partida");
            return null;
        });
    }

    public static void giveStartingItems(Store<EntityStore> store, Ref<EntityStore> player) {
        giveLoadout(store, player);
        giveMobilityItems(store, player);
    }

    private static void giveMobilityItems(Store<EntityStore> store, Ref<EntityStore> player) {
        giveGlider(store, player);
        IslandMobility.giveCrystal(store, player);
    }

    static void giveLoadout(Store<EntityStore> store, Ref<EntityStore> actor) {
        var rules = GameManager.getConfig(store).extras();
        if (rules.startingHatchet()) giveItem(store, actor, "Tool_Hatchet_Wood");
        if (!rules.startingWeapons()) return;
        if (!rules.startingSwordAndShield()) {
            // Hytale represents the pair as one dual-wield item.
            giveItem(store, actor, "Weapon_Daggers_Crude");
            return;
        }
        giveItem(store, actor, "Weapon_Sword_Crude");
        var utility = store.ensureAndGetComponent(actor, InventoryComponent.Utility.getComponentType());
        if (utility.getInventory().getCapacity() == 0) utility.ensureCapacity((short) 1, List.of());
        var shield = new ItemStack("Weapon_Shield_Wood");
        var result = utility.getInventory().addItemStack(shield);
        if (!result.succeeded()) giveItem(store, actor, shield.getItemId());
    }

    private static void giveItem(Store<EntityStore> store, Ref<EntityStore> actor, String id) {
        var available = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var item = new ItemStack(id);
        if (available.addItemStack(item).succeeded()) return;
        var transform = store.getComponent(actor, TransformComponent.getComponentType());
        if (transform == null) return;
        var drop = ItemComponent.generateItemDrop(store, item, transform.getPosition(), transform.getRotation(), 0, .2f, 0);
        if (drop != null) store.addEntity(drop, AddReason.SPAWN);
    }

    private static void giveGlider(Store<EntityStore> store, Ref<EntityStore> player) {
        var inventory = InventoryComponent.getCombined(store, player, InventoryComponent.EVERYTHING);
        var hotbar = InventoryComponent.getCombined(store, player, InventoryComponent.Hotbar.getComponentType());
        var remainder = stockGlider(hotbar, inventory);
        if (remainder == null) return;

        var position = store.getComponent(player, TransformComponent.getComponentType());
        if (position != null) {
            var drop = ItemComponent.generateItemDrop(store, remainder, position.getPosition(),
                position.getRotation(), 0, .2f, 0);
            if (drop != null) store.addEntity(drop, AddReason.SPAWN);
        }
    }

    static ItemStack stockGlider(ItemContainer hotbar, ItemContainer inventory) {
        var glider = new ItemStack("Glider_Scrap");
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            var existing = inventory.getItemStack(slot);
            if (existing != null && existing.getItemId().equals(glider.getItemId())) {
                if (existing.getDurability() >= glider.getDurability()
                    || inventory.replaceItemStackInSlot(slot, existing, glider).succeeded()) return null;
            }
        }
        if (hotbar.addItemStack(glider).succeeded() || inventory.addItemStack(glider).succeeded()) return null;
        return glider;
    }

    private static Vector3d midpoint(World world, Store<EntityStore> store, Ref<EntityStore> excluded) {
        Vector3d center = playerCenter(world, store, excluded);
        return center != null ? center
            : new Vector3d(world.getChunkStore().getGenerator().getSpawnPoints((int) world.getWorldConfig().getSeed())[0].getPosition());
    }

    public static Vector3d playerCenter(World world, Store<EntityStore> store, Ref<EntityStore> excluded) {
        Vector3d sum = new Vector3d();
        int count = 0;
        for (PlayerRef player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store || ref.equals(excluded)
                || store.getComponent(ref, DeathComponent.getComponentType()) != null) continue;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform != null && transform.getPosition().isFinite()) {
                sum.add(transform.getPosition());
                count++;
            }
        }
        return count == 0 ? null : sum.div(count);
    }

    private static Search search(World world, IslandWorldGenerator generator, Vector3dc center, double radius) {
        return search(world, generator, center, 0, radius);
    }

    private static Search search(World world, IslandWorldGenerator generator, Vector3dc center,
                                 double minimum, double maximum) {
        var sites = generator.spawnSites((int) world.getWorldConfig().getSeed(),
            center.x(), center.z(), (int) Math.ceil(maximum + .5));
        sites.removeIf(site -> {
            double squared = distanceSquared(site, center);
            return squared < minimum * minimum || squared > maximum * maximum;
        });
        return new Search(world, center, sites);
    }

    private record Search(World world, Vector3dc center, List<Site> sites) {
        private List<Site> nearest(Vector3dc preferred) {
            return sites.stream().sorted(Comparator.comparing((Site site) -> site.kind() == SiteKind.INTERIOR)
                .thenComparingDouble(site -> distanceSquared(site, preferred))).toList();
        }

        private List<Site> spread(List<Site> assigned) {
            if (assigned.isEmpty()) return nearest(center);
            var islands = new HashSet<IslandWorldGenerator.IslandKey>();
            for (Site site : assigned) islands.add(site.island());
            record Spacing(Site site, double nearest) {}
            return sites.stream().map(site -> new Spacing(site, assigned.stream()
                .mapToDouble(previous -> siteDistanceSquared(site, previous)).min().orElseThrow()))
                .filter(candidate -> candidate.nearest() >= 2)
                .sorted(Comparator.comparing((Spacing candidate) -> islands.contains(candidate.site().island()))
                    .thenComparing(candidate -> candidate.site().kind() == SiteKind.INTERIOR)
                    .thenComparing(Comparator.comparingDouble(Spacing::nearest).reversed()))
                .map(Spacing::site).toList();
        }

        CompletableFuture<Site> next(List<Site> ordered, Predicate<Site> usable) {
            return next(ordered, usable, 0);
        }

        private CompletableFuture<Site> next(List<Site> ordered, Predicate<Site> usable, int from) {
            for (int i = from; i < ordered.size(); i++) {
                Site site = ordered.get(i);
                if (sectionsLoaded(world, site) && (!safe(world, site) || occupied(world, site) || !usable.test(site))) continue;
                int next = i + 1;
                return prepareSite(world, site).thenComposeAsync(ready -> {
                    if (ready && safe(world, site) && !occupied(world, site) && usable.test(site)) {
                        return CompletableFuture.completedFuture(site);
                    }
                    return next(ordered, usable, next);
                }, world);
            }
            return CompletableFuture.completedFuture(null);
        }
    }

    private static double siteDistanceSquared(Site a, Site b) {
        double dx = (double) a.x() - b.x(), dy = (double) a.y() - b.y(), dz = (double) a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }

    static boolean occupied(World world, Site site) {
        var store = world.getEntityStore().getStore();
        for (var competitor : dev.pvparena.state.Competitor.list(store)) {
            if (!competitor.present()) continue;
            var transform = store.getComponent(competitor.ref(), TransformComponent.getComponentType());
            if (transform != null && distanceSquared(site, transform.getPosition()) < 2) return true;
        }
        return false;
    }

    static double distanceSquared(Site site, Vector3dc to) {
        return to.distanceSquared(site.x() + 0.5, site.y(), site.z() + 0.5);
    }

    static CompletableFuture<Site> findBotSpawn(World world, Store<EntityStore> store, int number, boolean respawn) {
        var generator = (IslandWorldGenerator) world.getChunkStore().getGenerator();
        if (respawn) return locate(world, generator, store, null, true);
        var anchors = world.getPlayerRefs().stream().map(PlayerRef::getReference)
            .filter(ref -> ref != null && ref.isValid() && ref.getStore() == store
                && store.getComponent(ref, DeathComponent.getComponentType()) == null)
            .map(ref -> store.getComponent(ref, TransformComponent.getComponentType()))
            .filter(Objects::nonNull).map(transform -> transform.getPosition())
            .filter(Vector3dc::isFinite).toList();
        if (anchors.isEmpty()) return CompletableFuture.completedFuture(null);
        var anchor = anchors.get(Math.floorMod(number - 1, anchors.size()));
        var config = GameManager.getConfig(store);
        int radius = Math.min(80, config.spawnRadius());
        var search = search(world, generator, anchor, radius);
        // Split gathering routes before the first cache. Keep the configured radius and
        // surface preference, even when the first bot has already activated a chunk.
        double angle = number * Math.PI * (3 - Math.sqrt(5));
        double range = Math.min(radius, 24);
        var preferred = new Vector3d(anchor).add(Math.cos(angle) * range, 0, Math.sin(angle) * range);
        var surface = Comparator.comparing((Site site) -> site.kind() == SiteKind.INTERIOR);
        var order = config.extras().botMining()
            ? surface.thenComparingDouble(site -> distanceSquared(site, preferred) + (active(world, site) ? 0 : 16))
            : Comparator.comparing((Site site) -> !active(world, site)).thenComparing(surface)
                .thenComparingDouble(site -> Math.abs(distanceSquared(site, anchor) - 24 * 24));
        var candidates = search.sites().stream().sorted(order).toList();
        return search.next(candidates, site -> nearbyPatrolGround(world, site.x(), site.y(), site.z(), 1, 0) != null);
    }

    static boolean active(World world, Site site) {
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(site.x(), site.y(), site.z());
        return section != null && section.isValid()
            && chunks.getStore().getComponent(section, ChunkStore.REGISTRY.getNonTickingComponentType()) == null;
    }

    static void collectNearby(Store<EntityStore> store, Vector3dc position, double range,
                              List<Ref<EntityStore>> nearby, boolean includeEntities) {
        var entities = EntityModule.get();
        store.getResource(entities.getPlayerSpatialResourceType()).getSpatialStructure().collect(position, range, nearby);
        if (includeEntities) {
            store.getResource(entities.getEntitySpatialResourceType()).getSpatialStructure().collect(position, range, nearby);
        }
    }

    static Vector3d patrolPoint(World world, Vector3d origin) {
        for (int attempt = 0; attempt < 6; attempt++) {
            var point = randomGroundNear(world, origin, 14, 3);
            if (point != null && origin.distanceSquared(point) > 16) return point;
        }
        // Narrow bridges and small rooms rarely provide a safe point 7 to 14 blocks away.
        int x = (int) Math.floor(origin.x), y = (int) Math.floor(origin.y), z = (int) Math.floor(origin.z);
        int start = ThreadLocalRandom.current().nextInt(4);
        for (int distance : new int[] {6, 3, 2}) {
            var nearby = nearbyPatrolGround(world, x, y, z, distance, start);
            if (nearby != null) return nearby;
        }
        return null;
    }

    private static Vector3d nearbyPatrolGround(World world, int x, int y, int z, int distance, int start) {
        for (int offset = 0; offset < 4; offset++) {
            int direction = (start + offset) % 4;
            int px = x + (direction == 0 ? distance : direction == 2 ? -distance : 0);
            int pz = z + (direction == 1 ? distance : direction == 3 ? -distance : 0);
            for (int dy : new int[] {0, 1, -1}) {
                var site = new Site(px, y + dy, pz, SiteKind.PLAIN);
                if (safe(world, site)) return new Vector3d(px + .5, site.y(), pz + .5);
            }
        }
        return null;
    }

    static Vector3d randomGroundNear(World world, Vector3d origin, int radius, int vertical) {
        var random = ThreadLocalRandom.current();
        double angle = random.nextDouble(Math.TAU);
        double distance = random.nextDouble(radius * .5, radius);
        int x = (int) Math.floor(origin.x + Math.cos(angle) * distance);
        int z = (int) Math.floor(origin.z + Math.sin(angle) * distance);
        int y = (int) Math.floor(origin.y);
        for (int offset = 0; offset <= vertical; offset++) {
            if (safe(world, new Site(x, y + offset, z, SiteKind.PLAIN))) return new Vector3d(x + .5, y + offset, z + .5);
            if (offset != 0 && safe(world, new Site(x, y - offset, z, SiteKind.PLAIN))) return new Vector3d(x + .5, y - offset, z + .5);
        }
        return null;
    }

    static boolean safe(World world, Site site) {
        int x = site.x(), y = site.y(), z = site.z();
        if (y < 1 || y + 1 >= ChunkUtil.HEIGHT) return false;
        var chunks = world.getChunkStore();
        var store = chunks.getStore();
        for (int height = y - 1; height <= y + 1; height++) {
            var ref = chunks.getChunkSectionReferenceAtBlock(x, height, z);
            if (ref == null || !ref.isValid()) return false;
            var blocks = store.getComponent(ref, BlockSection.getComponentType());
            var fluids = store.getComponent(ref, FluidSection.getComponentType());
            int lx = x & ChunkUtil.SIZE_MASK, ly = height & ChunkUtil.SIZE_MASK, lz = z & ChunkUtil.SIZE_MASK;
            if (fluids != null && fluids.getFluidId(lx, ly, lz) != 0) return false;
            int block = blocks == null ? 0 : blocks.get(lx, ly, lz);
            if (height >= y) {
                if (block != 0) return false;
                continue;
            }
            BlockType floor = BlockType.getAssetMap().getAsset(block);
            if (floor == null || floor.getMaterial() != BlockMaterial.Solid) return false;
            var boxes = BlockBoundingBoxes.getAssetMap().getAsset(floor.getHitboxTypeIndex());
            if (boxes == null || !boxes.get(blocks.getRotationIndex(lx, ly, lz)).containsPosition(0.5, 0.99, 0.5)) return false;
        }
        return true;
    }

    private static boolean sectionsLoaded(World world, Site site) {
        var chunks = world.getChunkStore();
        return chunks.getChunkSectionReferenceAtBlock(site.x(), site.y() - 1, site.z()) != null
            && chunks.getChunkSectionReferenceAtBlock(site.x(), site.y() + 1, site.z()) != null;
    }

    private static CompletableFuture<Void> teleport(Store<EntityStore> store, Ref<EntityStore> ref, Site site) {
        var world = store.getExternalData().getWorld();
        if (world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator
            && generator.isolated((int) world.getWorldConfig().getSeed(), site)) {
            IslandFall.grant(store, ref);
        }
        var teleport = Teleport.createForPlayer(new Vector3d(site.x() + 0.5, site.y(), site.z() + 0.5),
            new Rotation3f());
        var arrival = new CompletableFuture<Void>();
        teleport.setOnComplete(arrival);
        store.putComponent(ref, Teleport.getComponentType(), teleport);
        return arrival;
    }

    private static CompletableFuture<Site> locate(World world, IslandWorldGenerator generator, Store<EntityStore> store,
                                                   Ref<EntityStore> player, boolean afterDeath) {
        if ((player != null && !player.isValid()) || !world.isAlive() || IslandTerrainReset.isRunning(world)) {
            return CompletableFuture.completedFuture(null);
        }
        Vector3d center = midpoint(world, store, player);
        var config = GameManager.getConfig(store);
        int radius = config.respawnRadius();
        int minimum = afterDeath ? config.respawnMinRadius() : 0;
        var search = search(world, generator, center, minimum, radius);
        double angle = ThreadLocalRandom.current().nextDouble(Math.TAU);
        double offset = Math.max(minimum, Math.min(112, radius * .75));
        var preferred = new Vector3d(center).add(Math.cos(angle) * offset, 0, Math.sin(angle) * offset);
        return search.next(search.nearest(preferred), site -> true);
    }

    public static final class Respawn implements RespawnController {
        public static final BuilderCodec<Respawn> CODEC = BuilderCodec.builder(Respawn.class, Respawn::new).build();

        @Override
        public CompletableFuture<Void> respawnPlayer(World world, Ref<EntityStore> player, ComponentAccessor<EntityStore> accessor) {
            if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator generator)) {
                return GameplayConfig.DEFAULT.getDeathConfig().getRespawnController().respawnPlayer(world, player, accessor);
            }
            return respawnAt(world, generator, player);
        }

        private CompletableFuture<Void> respawnAt(World world, IslandWorldGenerator generator,
                                                   Ref<EntityStore> player) {
            var store = world.getEntityStore().getStore();
            return locate(world, generator, store, player, true).handleAsync((site, failure) -> {
                if (failure != null) {
                    PvPArenaPlugin.instance.getLogger().atWarning().withCause(failure)
                        .log("Falha ao preparar o renascimento em %s", world.getName());
                }
                return site;
            }, world).thenComposeAsync(site -> {
                if (!player.isValid() || !world.isAlive()) return CompletableFuture.completedFuture(null);
                if (IslandTerrainReset.isRunning(world)) {
                    return CompletableFuture.completedFuture(null).thenComposeAsync(
                        ignored -> world.isAlive() && player.isValid() ? respawnAt(world,
                            world.getChunkStore().getGenerator() instanceof IslandWorldGenerator active ? active : generator,
                            player) : CompletableFuture.completedFuture(null),
                        CompletableFuture.delayedExecutor(1, TimeUnit.SECONDS, world));
                }
                CompletableFuture<Void> arrival;
                if (site != null && safe(world, site) && !occupied(world, site)) {
                    arrival = teleport(store, player, site);
                } else {
                    var playerRef = store.getComponent(player, PlayerRef.getComponentType());
                    if (playerRef != null) playerRef.sendMessage(L10n.message("pvp.world.respawnFallback"));
                    arrival = GameplayConfig.DEFAULT.getDeathConfig().getRespawnController().respawnPlayer(world, player, store);
                }
                return arrival.thenRunAsync(() -> {
                    if (player.isValid() && player.getStore() == store) giveMobilityItems(store, player);
                }, world);
            }, world);
        }
    }
}
