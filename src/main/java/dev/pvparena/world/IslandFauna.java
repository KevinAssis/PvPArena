package dev.pvparena.world;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

public final class IslandFauna {
    public static final String CALM = "Chicken,Rabbit,Sheep,Bison";
    public static final String HOSTILE = "Wolf_Black,Bear_Grizzly,Goblin_Scrapper,Skeleton_Fighter";
    public static final int INTERVAL = 8;
    public static final double HUNTER_CHANCE = .12;

    public static final BuilderCodec<IslandFauna> CODEC = BuilderCodec.builder(IslandFauna.class, IslandFauna::new)
        .append(new KeyedCodec<>("SpawnSeconds", Codec.INTEGER), (s, v) -> s.interval = v, s -> s.interval).add()
        .append(new KeyedCodec<>("RegionSize", Codec.INTEGER), (s, v) -> s.regionSize = v, s -> s.regionSize).add()
        .append(new KeyedCodec<>("HostileChance", Codec.DOUBLE), (s, v) -> s.hostileChance = v, s -> s.hostileChance).add()
        .append(new KeyedCodec<>("HunterChance", Codec.DOUBLE), (s, v) -> s.hunterChance = v, s -> s.hunterChance).add()
        .append(new KeyedCodec<>("Hunter", HunterSettings.CODEC), (s, v) -> s.hunter = v, s -> s.hunter).add()
        .append(new KeyedCodec<>("CalmRoles", Codec.STRING), (s, v) -> s.calm = v, s -> s.calm).add()
        .append(new KeyedCodec<>("HostileRoles", Codec.STRING), (s, v) -> s.hostile = v, s -> s.hostile).add()
        .build();

    private int interval = INTERVAL;
    private int regionSize;
    private double hostileChance = .4;
    private double hunterChance = HUNTER_CHANCE;
    private HunterSettings hunter = new HunterSettings();
    private String calm = CALM;
    private String hostile = HOSTILE;

    enum Region { ANY, CALM, HOSTILE }

    record Rules(int interval, int regionSize, double hostileChance, double hunterChance, HunterSettings.Rules hunter,
                 Set<String> calm, Set<String> hostile) {
        Region region(int seed, int x, int z) {
            if (regionSize == 0) return Region.ANY;
            long key = IslandScatter.mix(seed ^ 0xF9C242, Math.floorDiv(x, regionSize), Math.floorDiv(z, regionSize), 0);
            return (key >>> 11) * 0x1.0p-53 < hostileChance ? Region.HOSTILE : Region.CALM;
        }

        boolean allows(Region region, String id) {
            if (IslandHunters.ROLE.equals(id)) return false;
            return switch (region) {
                case ANY -> true;
                case CALM -> calm.contains(id);
                case HOSTILE -> hostile.contains(id);
            };
        }
    }

    Rules resolve() throws WorldGenLoadException {
        if (interval < 1 || interval > 120 || regionSize < 0 || regionSize > 2048
            || (regionSize > 0 && regionSize < 32) || !(hostileChance >= 0 && hostileChance <= 1)
            || !(hunterChance >= 0 && hunterChance <= 1)) {
            throw new WorldGenLoadException("PvPIslands: fauna aceita intervalo de 1 a 120 s, região de 0 ou 32 a 2048 blocos e chances de 0 a 1.");
        }
        var calmRoles = roles(calm);
        var hostileRoles = roles(hostile);
        if (regionSize > 0 && !IslandCreatures.catalog().isEmpty()) {
            if (hostileChance < 1) validateRoles(calmRoles, "tranquila");
            if (hostileChance > 0) validateRoles(hostileRoles, "hostil");
        }
        return new Rules(interval, regionSize, hostileChance, hunterChance, hunter.resolve(), calmRoles, hostileRoles);
    }

    private static Set<String> roles(String value) {
        return Arrays.stream(value.split(",")).map(String::strip).filter(id -> !id.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    private static void validateRoles(Set<String> roles, String region) throws WorldGenLoadException {
        for (String id : roles) {
            if (IslandCreatures.catalog().stream().noneMatch(creature -> creature.id().equals(id) && creature.eligible())) {
                throw new WorldGenLoadException("PvPIslands: criatura incompatível com a região " + region + ": " + id);
            }
        }
    }
}
