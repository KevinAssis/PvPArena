package dev.pvparena.world;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;

import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.json.JsonWriterSettings;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.Universe;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.PvPConfig;

public final class SettingsProfiles {
    private static final int VERSION = 1;
    private static final int MAX_BYTES = 256 * 1024;

    private SettingsProfiles() {}

    public static BsonDocument rules(PvPConfig config) {
        var document = PvPConfig.CODEC.encode(config, new ExtraInfo());
        document.remove("Iniciado");
        document.remove("MatchId");
        return document;
    }

    public static PvPConfig decodeRules(BsonDocument rules) {
        var config = PvPConfig.CODEC.decode(rules, new ExtraInfo());
        config.extras().validate();
        if (rules.getInt32("SpawnRadius", new BsonInt32(config.spawnRadius())).getValue() != config.spawnRadius()
            || rules.getInt32("RespawnRadius", new BsonInt32(config.respawnRadius())).getValue() != config.respawnRadius()
            || rules.getInt32("CreatureDistance", new BsonInt32(config.creatureDistance())).getValue() != config.creatureDistance()) {
            throw new IllegalArgumentException("Use distâncias de início e renascimento de 1 a 2048 e distância da fauna de 0 a 256 blocos.");
        }
        if (rules.getInt32("RespawnMinRadius", new BsonInt32(0)).getValue() != config.respawnMinRadius()) {
            throw new IllegalArgumentException("A distância mínima de renascimento deve ficar entre zero e a máxima.");
        }
        if (config.victoryScore() < 1 || config.raceSeconds() < 1 || config.raceSeconds() > 86400
            || config.raceFirst() < 0 || config.raceSecond() < 0 || config.raceThird() < 0
            || config.creaturePointsHp() < 1 || config.creaturePointsHp() > 100000) {
            throw new IllegalArgumentException("Revise a meta de vitória, os pontos ou a duração da corrida.");
        }
        for (double rate : new double[] {config.killHealthPercent(), config.killDamagePercent(), config.deathHealthPercent(),
            config.deathDamagePercent(), config.scoreHealthPercent(), config.scoreDamagePercent()}) {
            if (!Double.isFinite(rate)) throw new IllegalArgumentException("Os efeitos de combate exigem valores finitos.");
        }
        if (!java.util.Set.of("KILLS", "RACE", "COMBINED").contains(config.victoryMode())) {
            throw new IllegalArgumentException("Use KILLS, RACE ou COMBINED no modo de vitória.");
        }
        return config;
    }

    public static Path directory() {
        var worldRoot = Universe.get().getPath().toAbsolutePath().normalize();
        // An integrated server stores its universe under UserData/Saves/<save>.
        var save = worldRoot.getParent();
        var saves = save == null ? null : save.getParent();
        if (saves != null && saves.getFileName() != null && saves.getFileName().toString().equalsIgnoreCase("Saves")) {
            return saves.getParent().resolve("PvPProfiles");
        }
        var data = PvPArenaPlugin.instance.getDataDirectory();
        var parent = data.toAbsolutePath().normalize().getParent();
        var worldSave = parent != null && parent.getFileName() != null && parent.getFileName().toString().equalsIgnoreCase("mods")
            ? parent.getParent() : null;
        if (worldSave != null && worldSave.getParent() != null && worldSave.getParent().getFileName() != null
            && worldSave.getParent().getFileName().toString().equalsIgnoreCase("Saves")) {
            return worldSave.getParent().getParent().resolve("PvPProfiles");
        }
        return data.resolve("profiles");
    }

    public static BsonDocument load(String name) throws IOException {
        var file = file(name);
        if (!Files.isRegularFile(file)) throw new IOException("Perfil “" + name + "” não encontrado.");
        try (var input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("O perfil excede 256 KB.");
            var profile = BsonDocument.parse(new String(bytes, StandardCharsets.UTF_8));
            if (profile.getInt32("Version", new BsonInt32(0)).getValue() != VERSION) {
                throw new IOException("Versão de perfil incompatível.");
            }
            return profile;
        }
    }

    public record ExistingProfile(String name, long size, FileTime modified, Object fileKey) {}

    public static final class ProfileExists extends IOException {
        private final ExistingProfile profile;

        private ProfileExists(ExistingProfile profile) {
            super("O perfil já existe.");
            this.profile = profile;
        }

        public ExistingProfile profile() { return profile; }
    }

    public static synchronized Path export(String name, BsonDocument terrain, BsonDocument rules,
                                           ExistingProfile confirmed) throws IOException {
        var file = file(name);
        Files.createDirectories(file.getParent());
        var json = new BsonDocument("Version", new BsonInt32(VERSION))
            .append("Terrain", terrain).append("Rules", rules)
            .toJson(JsonWriterSettings.builder().indent(true).build());
        var temp = Files.createTempFile(file.getParent(), ".profile-", ".tmp");
        try {
            Files.writeString(temp, json);
            if (confirmed != null) {
                if (!confirmed.equals(existing(name, file))) {
                    throw new IOException("O perfil mudou desde a confirmação. Exporte novamente para revisar.");
                }
                return Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                return Files.move(temp, file);
            } catch (java.nio.file.FileAlreadyExistsException exists) {
                throw new ProfileExists(existing(name, file));
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static ExistingProfile existing(String name, Path file) throws IOException {
        var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) throw new IOException("O caminho do perfil precisa ser um arquivo comum.");
        return new ExistingProfile(name, attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
    }

    private static Path file(String name) {
        if (!name.matches("[a-zA-Z0-9][a-zA-Z0-9_-]{0,31}")) {
            throw new IllegalArgumentException("Informe um nome de até 32 caracteres com letras, números, - ou _.");
        }
        return directory().resolve(name + ".json");
    }
}
