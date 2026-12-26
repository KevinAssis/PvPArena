package dev.pvparena.persistencia;

import java.util.UUID;

import javax.annotation.Nonnull;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;
import lombok.Data;

@Data
public class PvPConfig implements Resource<EntityStore> {

    public static final BuilderCodec<PvPConfig> CODEC = BuilderCodec.builder(
        PvPConfig.class,
        PvPConfig::new
    )
    .append(
        new KeyedCodec<>("CountNonPlayerDeaths", Codec.BOOLEAN),
        (config, value) -> config.countNonPlayerDeaths = value,
        config -> config.countNonPlayerDeaths
    )
    .add()
    .append(
        new KeyedCodec<>("VictoryScore", Codec.INTEGER),
        (config, value) -> config.victoryScore = value,
        config -> config.victoryScore
    )
    .add()
    .append(
        new KeyedCodec<>("SubtractDeaths", Codec.BOOLEAN),
        (config, value) -> config.subtractDeaths = value,
        config -> config.subtractDeaths
    )
    .add()
    .append(
        new KeyedCodec<>("Iniciado", Codec.BOOLEAN),
        (config, value) -> config.iniciado = value,
        config -> config.iniciado
    )
    .add()
    .append(new KeyedCodec<>("CountNonPlayerKills", Codec.BOOLEAN), PvPConfig::countNonPlayerKills, PvPConfig::countNonPlayerKills).add()
    .append(new KeyedCodec<>("EffectPlayerKills", Codec.BOOLEAN), PvPConfig::effectPlayerKills, PvPConfig::effectPlayerKills).add()
    .append(new KeyedCodec<>("EffectEntityKills", Codec.BOOLEAN), PvPConfig::effectEntityKills, PvPConfig::effectEntityKills).add()
    .append(new KeyedCodec<>("EffectPlayerDeaths", Codec.BOOLEAN), PvPConfig::effectPlayerDeaths, PvPConfig::effectPlayerDeaths).add()
    .append(new KeyedCodec<>("EffectEntityDeaths", Codec.BOOLEAN), PvPConfig::effectEntityDeaths, PvPConfig::effectEntityDeaths).add()
    .append(new KeyedCodec<>("KillHealthPercent", Codec.DOUBLE), PvPConfig::killHealthPercent, PvPConfig::killHealthPercent).add()
    .append(new KeyedCodec<>("KillDamagePercent", Codec.DOUBLE), PvPConfig::killDamagePercent, PvPConfig::killDamagePercent).add()
    .append(new KeyedCodec<>("DeathHealthPercent", Codec.DOUBLE), PvPConfig::deathHealthPercent, PvPConfig::deathHealthPercent).add()
    .append(new KeyedCodec<>("DeathDamagePercent", Codec.DOUBLE), PvPConfig::deathDamagePercent, PvPConfig::deathDamagePercent).add()
    .append(new KeyedCodec<>("EffectsByScore", Codec.BOOLEAN), PvPConfig::effectsByScore, PvPConfig::effectsByScore).add()
    .append(new KeyedCodec<>("AllowNegativeScore", Codec.BOOLEAN),
        PvPConfig::allowNegativeScore, PvPConfig::allowNegativeScore).add()
    .append(new KeyedCodec<>("ScoreHealthPercent", Codec.DOUBLE), PvPConfig::scoreHealthPercent, PvPConfig::scoreHealthPercent).add()
    .append(new KeyedCodec<>("ScoreDamagePercent", Codec.DOUBLE), PvPConfig::scoreDamagePercent, PvPConfig::scoreDamagePercent).add()
    .append(new KeyedCodec<>("MatchId", Codec.UUID_STRING), PvPConfig::matchId, PvPConfig::matchId).add()
    .append(new KeyedCodec<>("RaceEnabled", Codec.BOOLEAN), PvPConfig::raceEnabled, PvPConfig::raceEnabled).add()
    .append(new KeyedCodec<>("CreaturePointsHp", Codec.INTEGER), PvPConfig::creaturePointsHp, PvPConfig::creaturePointsHp).add()
    .append(new KeyedCodec<>("CreatureDistance", Codec.INTEGER), PvPConfig::creatureDistance, PvPConfig::creatureDistance).add()
    .append(new KeyedCodec<>("SpawnRadius", Codec.INTEGER), PvPConfig::spawnRadius, PvPConfig::spawnRadius).add()
    .append(new KeyedCodec<>("RespawnRadius", Codec.INTEGER), PvPConfig::respawnRadius, PvPConfig::respawnRadius).add()
    .append(new KeyedCodec<>("RespawnMinRadius", Codec.INTEGER), PvPConfig::respawnMinRadius, PvPConfig::respawnMinRadius).add()
    .append(new KeyedCodec<>("RaceSeconds", Codec.INTEGER), PvPConfig::raceSeconds, PvPConfig::raceSeconds).add()
    .append(new KeyedCodec<>("RaceFirst", Codec.INTEGER), PvPConfig::raceFirst, PvPConfig::raceFirst).add()
    .append(new KeyedCodec<>("RaceSecond", Codec.INTEGER), PvPConfig::raceSecond, PvPConfig::raceSecond).add()
    .append(new KeyedCodec<>("RaceThird", Codec.INTEGER), PvPConfig::raceThird, PvPConfig::raceThird).add()
    .append(new KeyedCodec<>("RaceMinDistanceRatio", Codec.DOUBLE), PvPConfig::raceMinDistanceRatio, PvPConfig::raceMinDistanceRatio).add()
    .append(new KeyedCodec<>("RaceArenaMaxDistance", Codec.INTEGER), PvPConfig::raceArenaMaxDistance, PvPConfig::raceArenaMaxDistance).add()
    .append(new KeyedCodec<>("RaceFrontEffect", Codec.BOOLEAN), PvPConfig::raceFrontEffect, PvPConfig::raceFrontEffect).add()
    .append(new KeyedCodec<>("RaceBackEffect", Codec.BOOLEAN), PvPConfig::raceBackEffect, PvPConfig::raceBackEffect).add()
    .append(new KeyedCodec<>("VictoryMode", Codec.STRING), PvPConfig::victoryMode, PvPConfig::victoryMode).add()
    .append(new KeyedCodec<>("MatchExtras", MatchExtras.CODEC), PvPConfig::extras, PvPConfig::extras).add()
    .build();

    private boolean countNonPlayerDeaths = true;
    private int victoryScore = 10;
    private boolean subtractDeaths = false;
    private boolean iniciado = false;
    private boolean countNonPlayerKills = true;
    private boolean effectPlayerKills = true;
    private boolean effectEntityKills;
    private boolean effectPlayerDeaths = true;
    private boolean effectEntityDeaths;
    private double killHealthPercent;
    private double killDamagePercent;
    private double deathHealthPercent;
    private double deathDamagePercent;
    private boolean effectsByScore;
    private boolean allowNegativeScore = true;
    private double scoreHealthPercent;
    private double scoreDamagePercent;
    private UUID matchId;
    private boolean raceEnabled = true;
    private int raceSeconds = 120;
    private int raceFirst = 3;
    private int raceSecond = 2;
    private int raceThird = 1;
    private double raceMinDistanceRatio = 1.5;
    private int raceArenaMaxDistance;
    private boolean raceFrontEffect;
    private boolean raceBackEffect;
    private String victoryMode = "COMBINED";

    public static final int DEFAULT_SPAWN_RADIUS = 512;
    private int spawnRadius = DEFAULT_SPAWN_RADIUS;
    private Integer respawnRadius;
    private int respawnMinRadius;
    private int creatureDistance = 28;
    private int creaturePointsHp = 100;
    private transient float creatureSpawnIn = 8;
    private MatchExtras extras = new MatchExtras();

    public void creatureDistance(int blocks) {
        creatureDistance = Math.clamp(blocks, 0, 256);
    }

    public void spawnRadius(int blocks) {
        spawnRadius = Math.clamp(blocks, 1, 2048);
    }

    public int respawnRadius() {
        return respawnRadius == null ? spawnRadius : respawnRadius;
    }

    public void respawnRadius(int blocks) {
        respawnRadius = Math.clamp(blocks, 1, 2048);
    }

    public int respawnMinRadius() {
        return Math.min(respawnMinRadius, respawnRadius());
    }

    public void respawnMinRadius(int blocks) {
        respawnMinRadius = Math.clamp(blocks, 0, 2048);
    }

    public void raceMinDistanceRatio(double ratio) {
        if (Double.isFinite(ratio) && ratio >= 1) raceMinDistanceRatio = ratio;
    }

    public void raceArenaMaxDistance(int blocks) {
        if (blocks >= 0) raceArenaMaxDistance = blocks;
    }

    @Nonnull
    @Override
    public Resource<EntityStore> clone() {
        PvPConfig clone = new PvPConfig();
        clone.applySettings(this);
        clone.iniciado = iniciado;
        clone.matchId = matchId;
        return clone;
    }

    public void applySettings(PvPConfig source) {
        countNonPlayerDeaths = source.countNonPlayerDeaths;
        victoryScore = source.victoryScore;
        subtractDeaths = source.subtractDeaths;
        countNonPlayerKills = source.countNonPlayerKills;
        effectPlayerKills = source.effectPlayerKills;
        effectEntityKills = source.effectEntityKills;
        effectPlayerDeaths = source.effectPlayerDeaths;
        effectEntityDeaths = source.effectEntityDeaths;
        killHealthPercent = source.killHealthPercent;
        killDamagePercent = source.killDamagePercent;
        deathHealthPercent = source.deathHealthPercent;
        deathDamagePercent = source.deathDamagePercent;
        effectsByScore = source.effectsByScore;
        allowNegativeScore = source.allowNegativeScore;
        scoreHealthPercent = source.scoreHealthPercent;
        scoreDamagePercent = source.scoreDamagePercent;
        raceEnabled = source.raceEnabled;
        spawnRadius = source.spawnRadius;
        respawnRadius = source.respawnRadius;
        respawnMinRadius = source.respawnMinRadius;
        creatureDistance = source.creatureDistance;
        creaturePointsHp = source.creaturePointsHp;
        raceSeconds = source.raceSeconds;
        raceFirst = source.raceFirst;
        raceSecond = source.raceSecond;
        raceThird = source.raceThird;
        raceMinDistanceRatio = source.raceMinDistanceRatio;
        raceArenaMaxDistance = source.raceArenaMaxDistance;
        raceFrontEffect = source.raceFrontEffect;
        raceBackEffect = source.raceBackEffect;
        victoryMode = source.victoryMode;
        extras = MatchExtras.CODEC.decode(MatchExtras.CODEC.encode(source.extras, new com.hypixel.hytale.codec.ExtraInfo()),
            new com.hypixel.hytale.codec.ExtraInfo());
    }

    public static ResourceType<EntityStore, PvPConfig> getPvpConfigType() {
        return PvPArenaPlugin.instance.pvpConfigType;
    }
}
