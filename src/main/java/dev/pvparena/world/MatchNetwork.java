package dev.pvparena.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.protocol.io.PacketStatsRecorder;
import com.hypixel.hytale.protocol.packets.connection.PongType;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChains;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.setup.AssetPart;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlocks;
import com.hypixel.hytale.protocol.packets.world.SetChunk;
import com.hypixel.hytale.protocol.packets.worldmap.UpdateWorldMap;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;

/** Restrict only new terrain. No interception or reordering of gameplay packets. */
public final class MatchNetwork extends TickingSystem<EntityStore> {
    private static final long SECOND = 1_000_000_000L;
    private static final Map<ChunkTracker, Session> sessions = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<World, Clock> clocks = Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicInteger ids = new AtomicInteger();
    private static volatile Settings settings = new Settings(false, false);

    record Settings(boolean enabled, boolean logs) {
        static Settings read(Path file) throws IOException {
            Properties values = new Properties();
            try (var in = Files.newInputStream(file)) { values.load(in); }
            return new Settings(Boolean.parseBoolean(values.getProperty("enabled")),
                Boolean.parseBoolean(values.getProperty("logs")));
        }

        void save(Path file) throws IOException {
            Files.createDirectories(file.getParent());
            var temp = file.resolveSibling("network.properties.tmp");
            Files.writeString(temp, "enabled=" + enabled + "\nlogs=" + logs + "\n");
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void setup(PvPArenaPlugin plugin) {
        var file = plugin.getDataDirectory().resolve("network.properties");
        try {
            if (Files.notExists(file)) new Settings(true, true).save(file);
            settings = Settings.read(file);
        } catch (IOException | IllegalArgumentException ex) {
            plugin.getLogger().atWarning().log("PvPNet desativado. Erro ao ler configuração: %s", ex);
        }
        plugin.getCommandRegistry().registerCommand(new Command(file));
    }

    public static boolean enabled() { return settings.enabled; }

    private static final class Command extends AbstractCommand {
        private final Path file;
        private final OptionalArg<Boolean> active = withOptionalArg("ativo", "server.pvp.command.arg.networkActive", ArgTypes.BOOLEAN);
        private final OptionalArg<Boolean> logs = withOptionalArg("logs", "server.pvp.command.arg.networkLogs", ArgTypes.BOOLEAN);

        Command(Path file) {
            super("pvprede", "server.pvp.command.pvprede.description");
            addAliases("pvpnetwork");
            requirePermission("pvparena.network");
            this.file = file;
        }

        @Override protected synchronized CompletableFuture<Void> execute(CommandContext context) {
            if (active.provided(context) || logs.provided(context)) {
                var next = new Settings(active.provided(context) ? context.get(active) : settings.enabled,
                    logs.provided(context) ? context.get(logs) : settings.logs);
                try {
                    next.save(file);
                    settings = next;
                } catch (IOException ex) {
                    context.sendMessage(L10n.message("pvp.command.network.saveError"));
                }
            }
            context.sendMessage(L10n.message("pvp.command.network.status").param("enabled", settings.enabled).param("logs", settings.logs));
            return CompletableFuture.completedFuture(null);
        }
    }

    static final class Budget {
        private int original, applied, bad, good;

        int restore(int current) {
            int result = applied != 0 && current == applied ? original : current;
            original = applied = bad = good = 0;
            return result;
        }

        int sample(int current, boolean pressure) {
            if (applied != 0 && applied != current) return restore(current);
            if (pressure) {
                good = 0;
                if (++bad < 3 || current <= 60) return current;
                bad = 0;
                if (applied == 0) original = current;
                return applied = Math.clamp(current / 2, 60, 120);
            }
            bad = 0;
            if (applied == 0 || ++good < 5) return current;
            good = 0;
            if (current >= original / 2) return restore(current);
            return applied = current * 2;
        }
    }

    private static class Clock {
        long previous, next, maxGap;
    }

    private static final class Session {
        final int id = ids.incrementAndGet();
        final Budget budget = new Budget();
        long lastLog, gap;
        Traffic traffic;
        void restore(ChunkTracker tracker) {
            int current = tracker.getMaxSectionsPerSecond();
            int limit = budget.restore(current);
            if (limit != current) tracker.setMaxSectionsPerSecond(limit);
        }
    }

    public static void leave(PlayerRef player) {
        if (player == null) return;
        var tracker = player.getChunkTracker();
        var session = sessions.remove(tracker);
        if (session != null) session.restore(tracker);
    }

    public static void stop() {
        settings = new Settings(false, false);
        synchronized (sessions) {
            sessions.forEach((tracker, session) -> session.restore(tracker));
            sessions.clear();
        }
    }

    @Override public void tick(float dt, int index, Store<EntityStore> store) {
        var world = store.getExternalData().getWorld();
        if (!IslandTerrainReset.supports(world)) return;
        var options = settings;
        if (!options.enabled && !options.logs && sessions.isEmpty()) return;
        var clock = clocks.computeIfAbsent(world, ignored -> new Clock());
        long now = System.nanoTime();
        if (clock.previous != 0) clock.maxGap = Math.max(clock.maxGap, now - clock.previous);
        clock.previous = now;
        if (now < clock.next) return;
        clock.next = now + SECOND;
        for (var player : world.getPlayerRefs()) {
            var handler = player.getPacketHandler();
            var tracker = player.getChunkTracker();
            if (tracker == null || handler == null || handler.getChannel() == null) continue;
            if (handler.isLocalConnection() || (!options.enabled && !options.logs)) {
                leave(player);
                continue;
            }
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store) continue;
            var entity = store.getComponent(ref, Player.getComponentType());
            if (entity == null || entity.isWaitingForClientReady() || !tracker.isReadyForChunks()) {
                leave(player);
                continue;
            }
            var session = sessions.computeIfAbsent(tracker, ignored -> new Session());
            sample(options, tracker, handler, session, now, clock.maxGap);
        }
        clock.maxGap = 0;
    }

    private static long ping(PacketHandler handler, PongType type) {
        return Math.max(0, handler.getPingInfo(type).getPingMetricSet().getLastValue()) / 1000;
    }

    private static void sample(Settings options, ChunkTracker tracker, PacketHandler handler,
                               Session session, long now, long gap) {
        long raw = ping(handler, PongType.Raw), direct = ping(handler, PongType.Direct), tick = ping(handler, PongType.Tick);
        boolean writable = handler.getChannel().isWritable();
        int queued = handler.getQueuedPacketsCount();
        int current = tracker.getMaxSectionsPerSecond();
        boolean pressure = !writable || queued >= 128 || Math.max(raw, Math.max(direct, tick)) >= 300;
        int cap = options.enabled ? session.budget.sample(current, pressure) : session.budget.restore(current);
        if (cap != current) tracker.setMaxSectionsPerSecond(cap);
        if (!options.logs) {
            session.traffic = null;
            return;
        }
        session.gap = Math.max(session.gap, gap);
        long elapsed = now - session.lastLog;
        if (session.traffic != null && elapsed < 5 * SECOND && cap == current) return;
        var traffic = Traffic.read(handler.getPacketStatsRecorder());
        String rates = session.traffic == null ? "baseline" : traffic.rates(session.traffic, elapsed);
        PvPArenaPlugin.instance.getLogger().atInfo().log("PvPNet %s",
            "session=" + session.id + " enabled=" + options.enabled + " rawMs=" + raw + " directMs=" + direct
            + " tickMs=" + tick + " queued=" + queued + " writable=" + writable
            + " clientQueueAvg=" + handler.getPingInfo(PongType.Tick).getPacketQueueMetric().getAverage()
            + " maxGapMs=" + session.gap / 1_000_000 + " loading=" + tracker.getLoadingSectionsCount()
            + " cap=" + cap + " " + rates);
        session.traffic = traffic;
        session.lastLog = now;
        session.gap = 0;
    }

    record Traffic(long[] totals) {
        static final String[] names = {"entities", "interactions", "block", "blocks", "chunk", "map", "asset", "hud"};
        static final int[] packets = {EntityUpdates.PACKET_ID, SyncInteractionChains.PACKET_ID, ServerSetBlock.PACKET_ID,
            ServerSetBlocks.PACKET_ID, SetChunk.PACKET_ID, UpdateWorldMap.PACKET_ID, AssetPart.PACKET_ID, CustomHud.PACKET_ID};

        static Traffic read(PacketStatsRecorder recorder) {
            return capture(id -> {
                var entry = recorder == null || recorder == PacketStatsRecorder.NOOP ? null : recorder.getEntry(id);
                return entry == null ? -1 : entry.getSentCompressedTotal();
            });
        }

        static Traffic capture(java.util.function.IntToLongFunction bytes) {
            return new Traffic(java.util.Arrays.stream(packets).mapToLong(bytes).toArray());
        }

        String rates(Traffic before, long elapsed) {
            var result = new StringBuilder();
            for (int i = 0; i < packets.length; i++) {
                long previous = before.totals[i];
                long rate = previous < 0 || totals[i] < previous ? -1 : Math.round((totals[i] - previous) * 1e9 / elapsed);
                result.append(names[i]).append("Bps=").append(rate).append(' ');
            }
            return result.toString();
        }
    }
}
