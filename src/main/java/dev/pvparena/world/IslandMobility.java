package dev.pvparena.world;

import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.world.IslandWorldGenerator.Site;
import dev.pvparena.world.IslandWorldGenerator.SiteKind;
import dev.pvparena.PvPArenaPlugin;

public final class IslandMobility {
    static final String PAD = "PvP_Transit_Pad";
    static final String CRYSTAL = "PvP_Transit_Crystal";
    private static final VelocityConfig IMPULSE = new VelocityConfig();

    private IslandMobility() {}

    record Settings(boolean launch, double frequency, double upward, double forward, int pad,
                    IslandTransit.Settings travel, boolean mapMarkers) {}

    public static final class State implements Component<EntityStore> {
        private long launchAgain;
        long combatAt;
        long travelAgain;
        boolean travelling;

        @Override
        public State clone() {
            var copy = new State();
            copy.launchAgain = launchAgain;
            copy.combatAt = combatAt;
            copy.travelAgain = travelAgain;
            return copy;
        }
    }

    private static Site underPlayer(Vector3dc position) {
        return new Site((int) Math.floor(position.x()), (int) Math.floor(position.y() + .05),
            (int) Math.floor(position.z()), SiteKind.PLAIN);
    }

    static boolean present(World world, Site site, int pad) {
        var chunks = world.getChunkStore();
        int floor = site.y() - 1;
        if (floor < 0 || floor >= ChunkUtil.HEIGHT) return false;
        var ref = chunks.getChunkSectionReferenceAtBlock(site.x(), floor, site.z());
        if (ref == null || !ref.isValid()) return false;
        var section = chunks.getStore().getComponent(ref, BlockSection.getComponentType());
        return section != null && section.get(site.x(), floor, site.z()) == pad;
    }

    static Site departure(World world, IslandWorldGenerator islands, Vector3dc position, float yaw, PlayerRef viewer, Consumer<Message> tell) {
        Site feet = underPlayer(position);
        int seed = (int) world.getWorldConfig().getSeed();
        var stations = islands.stations(seed, feet.x(), feet.z(), 160);
        if (stations.contains(feet) && present(world, feet, islands.mobility().pad()) && Math.abs(position.y() - feet.y()) < .16) {
            return feet;
        }
        var nearest = stations.stream()
            .filter(site -> present(world, site, islands.mobility().pad()))
            .min(Comparator.comparingDouble(site -> IslandSpawns.distanceSquared(site, position)));
        tell.accept(nearest.map(site -> L10n.message("pvp.transit.nearest")
            .param("x", site.x()).param("y", site.y()).param("z", site.z())
            .param("direction", Wayfinding.describe(position, new Vector3d(site.x() + .5, site.y(), site.z() + .5), yaw, viewer,
                L10n.text(viewer, "pvp.transit.station"), L10n.text(viewer, "pvp.transit.stationHere"))))
            .orElseGet(() -> L10n.message("pvp.transit.noStation")));
        return null;
    }

    static boolean available(Store<EntityStore> store, Ref<EntityStore> ref) {
        return ref.isValid() && ref.getStore() == store && store.getComponent(ref, DeathComponent.getComponentType()) == null
            && store.getComponent(ref, Teleport.getComponentType()) == null
            && store.getComponent(ref, PendingTeleport.getComponentType()) == null;
    }

    public static final class Launch extends AbstractCommand {
        public Launch() {
            super("pvpimpulso", "server.pvp.command.pvpimpulso.description");
            addAliases("pvplaunch");
            requireNoPermission();
        }

        @Override
        protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
            if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
            var ref = context.senderAsPlayerRef();
            if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
            var store = ref.getStore();
            var world = store.getExternalData().getWorld();
            return CompletableFuture.runAsync(() -> launch(ref, store, world, context::sendMessage), world);
        }
    }

    static void launch(Ref<EntityStore> ref, Store<EntityStore> store, World world, Consumer<Message> tell) {
        if (!available(store, ref) || IslandTerrainReset.isRunning(world)) return;
        if (!(world.getChunkStore().getGenerator() instanceof IslandWorldGenerator islands) || !islands.mobility().launch()) {
            tell.accept(L10n.message("pvp.transit.launchOff"));
            return;
        }
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        float yaw = Wayfinding.yaw(store, ref, transform);
        if (departure(world, islands, transform.getPosition(), yaw, store.getComponent(ref, PlayerRef.getComponentType()), tell) == null) return;

        launchFromStation(ref, store, islands, yaw, tell);
    }

    static void launchFromStation(Ref<EntityStore> ref, Store<EntityStore> store, IslandWorldGenerator islands,
                                  float yaw, Consumer<Message> tell) {
        if (!islands.mobility().launch()) {
            tell.accept(L10n.message("pvp.transit.launchOff"));
            return;
        }
        var velocity = store.getComponent(ref, Velocity.getComponentType());
        if (velocity == null || Math.abs(velocity.getClientVelocity().y()) > 1) return;
        if (!Float.isFinite(yaw)) return;
        var state = store.ensureAndGetComponent(ref, PvPArenaPlugin.instance.mobilityState);
        long now = System.nanoTime();
        if (state.travelling || (state.launchAgain != 0 && state.launchAgain - now > 0)) {
            tell.accept(L10n.message("pvp.transit.launchCooling"));
            return;
        }
        state.launchAgain = now + TimeUnit.SECONDS.toNanos(4);
        var settings = islands.mobility();
        velocity.addInstruction(new Vector3d(-Math.sin(yaw) * settings.forward(), settings.upward(),
            -Math.cos(yaw) * settings.forward()), IMPULSE, ChangeVelocityType.Add);
        tell.accept(L10n.message("pvp.transit.openGlider"));
    }

    public static void giveCrystal(Store<EntityStore> store, Ref<EntityStore> ref) {
        if (!(store.getExternalData().getWorld().getChunkStore().getGenerator() instanceof IslandWorldGenerator islands)
            || (!islands.mobility().launch() && !islands.mobility().travel().enabled())) return;
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (inventory.countItemStacks(stack -> CRYSTAL.equals(stack.getItemId())) > 0) return;
        var hotbar = InventoryComponent.getCombined(store, ref, InventoryComponent.Hotbar.getComponentType());
        var crystal = new ItemStack(CRYSTAL);
        if (hotbar.addItemStack(crystal).succeeded() || inventory.addItemStack(crystal).succeeded()) {
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player != null) player.sendMessage(L10n.message("pvp.transit.crystal"));
        }
    }
}
