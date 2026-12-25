package dev.pvparena.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import org.bson.BsonDocument;
import org.bson.BsonBoolean;
import org.bson.BsonString;

import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

import dev.pvparena.util.L10n;

public final class TerrainSettings {
    private TerrainSettings() {}

    private static Path staged(World world) {
        return world.getSavePath().resolve("PvPTerrain.json");
    }

    static IslandRouteMarkers.Options landmarkOptions(World world) {
        Path file = staged(world);
        if (!Files.isRegularFile(file)) return null;
        try {
            var settings = BsonDocument.parse(Files.readString(file));
            return settings.containsKey("ArenaMapMarkers") || settings.containsKey("WorkshopMapMarkers")
                ? landmarkOptions(settings) : null;
        } catch (IOException | RuntimeException failure) {
            world.getLogger().atWarning().withCause(failure).log("Falha ao ler marcadores do mapa das ilhas");
            return null;
        }
    }

    private static IslandRouteMarkers.Options landmarkOptions(BsonDocument settings) {
        return new IslandRouteMarkers.Options(settings.getBoolean("ArenaMapMarkers", BsonBoolean.FALSE).getValue(),
            settings.getBoolean("WorkshopMapMarkers", BsonBoolean.FALSE).getValue());
    }

    public static BsonDocument read(World world) throws IOException {
        Path template = InstancesPlugin.getInstanceAssetPath(IslandTerrainReset.INSTANCE);
        if (template == null) throw new IOException("Configuração da instância indisponível.");
        BsonDocument defaults = BsonDocument.parse(Files.readString(template.resolve("instance.bson")))
            .getDocument("WorldGen");
        Path file = staged(world);
        BsonDocument saved;
        if (Files.isRegularFile(file)) {
            saved = BsonDocument.parse(Files.readString(file));
        } else if (world.getWorldConfig().getWorldGenProvider() instanceof IslandWorldProvider live) {
            saved = IslandWorldProvider.CODEC.encode(live, new ExtraInfo());
        } else {
            return defaults;
        }

        // Add controls introduced by a newer version without replacing settings saved by an admin.
        defaults.forEach(saved::putIfAbsent);
        return saved;
    }

    static IslandWorldProvider provider(BsonDocument settings) {
        if (!new BsonString(IslandWorldProvider.ID).equals(settings.get("Type"))) {
            throw new IllegalArgumentException("A configuração precisa usar o gerador PvPIslands.");
        }
        return IslandWorldProvider.CODEC.decode(settings, new ExtraInfo());
    }

    public static void save(World world, BsonDocument baseline, BsonDocument draft)
        throws IOException, WorldGenLoadException {
        if (!read(world).equals(baseline)) {
            throw new IOException("A configuração mudou enquanto o editor estava aberto. Reabra para editar a versão atual.");
        }
        validate(world, draft);
        Path file = staged(world);
        Path temp = Files.createTempFile(file.getParent(), "PvPTerrain-", ".tmp");
        try {
            Files.writeString(temp, draft.toJson());
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        if (world.getWorldMapManager().getMarkerProviders().get("pvpRoute") instanceof IslandRouteMarkers markers) {
            markers.setOptions(landmarkOptions(draft));
        }
    }

    public static BsonDocument normalize(BsonDocument settings) {
        return IslandWorldProvider.CODEC.encode(provider(settings), new ExtraInfo())
            .append("Type", new BsonString(IslandWorldProvider.ID));
    }

    public static void validate(World world, BsonDocument settings) throws WorldGenLoadException {
        ((IslandWorldGenerator) provider(settings).getGenerator()).validateBiomes((int) world.getWorldConfig().getSeed());
    }

    public static List<String> preview(World world, BsonDocument draft, com.hypixel.hytale.server.core.universe.PlayerRef viewer) throws WorldGenLoadException {
        var generator = (IslandWorldGenerator) provider(draft).getGenerator();
        List<String> summary = new ArrayList<>();
        long seed = world.getWorldConfig().getSeed();
        generator.validateBiomes((int) seed);
        summary.add(L10n.text(viewer, "pvp.terrain.preview.header", seed, generator.biomes() == null
            ? L10n.text(viewer, "pvp.terrain.preview.grid") : generator.biomes().id()));
        summary.addAll(generator.preview((int) seed, viewer));
        return summary;
    }
}
