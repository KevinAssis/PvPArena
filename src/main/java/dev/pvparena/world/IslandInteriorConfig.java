package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

final class IslandInteriorConfig {
    static final BuilderCodec<IslandInteriorConfig> CODEC = BuilderCodec.builder(
        IslandInteriorConfig.class, IslandInteriorConfig::new
    )
        .append(new KeyedCodec<>("Frequency", Codec.DOUBLE), (c, v) -> c.frequency = v, c -> c.frequency).add()
        .append(new KeyedCodec<>("CaveFrequency", Codec.DOUBLE), (c, v) -> c.caveFrequency = v, c -> c.caveFrequency).add()
        .append(new KeyedCodec<>("CaveRoughness", Codec.DOUBLE), (c, v) -> c.caveRoughness = v, c -> c.caveRoughness).add()
        .append(new KeyedCodec<>("Floors", Variation.CODEC), (c, v) -> c.floors = v, c -> c.floors).add()
        .append(new KeyedCodec<>("CorridorWidth", Variation.CODEC), (c, v) -> c.corridors = v, c -> c.corridors).add()
        .append(new KeyedCodec<>("RoomSize", Variation.CODEC), (c, v) -> c.rooms = v, c -> c.rooms).add()
        .append(new KeyedCodec<>("RoomSpacing", Codec.INTEGER), (c, v) -> c.roomSpacing = v, c -> c.roomSpacing).add()
        .append(new KeyedCodec<>("RoomFrequency", Codec.DOUBLE), (c, v) -> c.roomFrequency = v, c -> c.roomFrequency).add()
        .append(new KeyedCodec<>("LadderBlock", Codec.STRING), (c, v) -> c.ladder = v, c -> c.ladder).add()
        .append(new KeyedCodec<>("Ores", ArrayCodec.ofBuilderCodec(Vein.CODEC, Vein[]::new)),
            (c, v) -> c.veins = v, c -> c.veins).add()
        .build();

    private double frequency = 0.8;
    private double caveFrequency = 0.35;
    private double caveRoughness;
    private Variation floors = new Variation(1, 3, 1);
    private Variation corridors = new Variation(1, 3, 1);
    private Variation rooms = new Variation(5, 11, 2);
    private int roomSpacing = 14;
    private double roomFrequency = 0.75;
    private String ladder = "Furniture_Crude_Ladder";
    private Vein[] veins = {
        new Vein("Ore_Copper_Stone", 0.80, 9, 1, 3),
        new Vein("Ore_Iron_Stone", 0.65, 11, 1, 3),
        new Vein("Ore_Gold_Stone", 0.28, 13, 1, 2)
    };

    IslandInterior resolve(boolean advancedMetals) throws WorldGenLoadException {
        if (!isProbability(frequency) || !isProbability(caveFrequency) || !isProbability(roomFrequency) || !isProbability(caveRoughness)
            || roomSpacing < 5 || roomSpacing > 128) {
            throw new WorldGenLoadException("PvPIslands: confira as frequências e o espaçamento das salas.");
        }
        List<IslandInterior.Ore> ores = new ArrayList<>();
        List<Vein> sources = new ArrayList<>(List.of(veins));
        if (advancedMetals) {
            for (var ore : List.of(new Vein("Ore_Thorium_Sandstone", .38, 12, 1, 3),
                new Vein("Ore_Cobalt_Slate", .29, 15, 1, 3), new Vein("Ore_Adamantite_Magma", .19, 19, 1, 2))) {
                if (sources.stream().noneMatch(vein -> vein.block.equals(ore.block))) sources.add(ore);
            }
        }
        for (Vein vein : sources) {
            if (!isProbability(vein.frequency) || vein.minRadius < 1 || vein.minRadius > vein.maxRadius
                || vein.spacing < 3 || vein.spacing > 512 || vein.maxRadius > (vein.spacing - 1) / 2) {
                throw new WorldGenLoadException("PvPIslands: configuração de veio inválida para " + vein.block);
            }
            if (vein.frequency > 0) {
                ores.add(new IslandInterior.Ore(IslandWorldProvider.blockIndex(vein.block), vein.frequency,
                    vein.spacing, vein.minRadius, vein.maxRadius));
            }
        }
        return new IslandInterior(frequency, caveFrequency, caveRoughness, floors.range(1, 60, "Floors"),
            corridors.range(1, roomSpacing - 2, "CorridorWidth"), rooms.range(3, roomSpacing - 2, "RoomSize"),
            roomSpacing, roomFrequency, IslandWorldProvider.blockIndex(ladder), List.copyOf(ores));
    }

    private static boolean isProbability(double value) {
        return value >= 0 && value <= 1;
    }

    private static final class Variation {
        static final BuilderCodec<Variation> CODEC = BuilderCodec.builder(Variation.class, Variation::new)
            .append(new KeyedCodec<>("Min", Codec.INTEGER), (v, x) -> v.min = x, v -> v.min).add()
            .append(new KeyedCodec<>("Max", Codec.INTEGER), (v, x) -> v.max = x, v -> v.max).add()
            .append(new KeyedCodec<>("Deviation", Codec.DOUBLE), (v, x) -> v.deviation = x, v -> v.deviation).add()
            .build();
        private int min = 1;
        private int max = 1;
        private double deviation;

        Variation() {}

        Variation(int min, int max, double deviation) {
            this.min = min;
            this.max = max;
            this.deviation = deviation;
        }

        IslandInterior.Range range(int minimum, int maximum, String name) throws WorldGenLoadException {
            if (min < minimum || max < min || max > maximum || !Double.isFinite(deviation) || deviation < 0) {
                throw new WorldGenLoadException("PvPIslands: intervalo inválido em Interior." + name);
            }
            return new IslandInterior.Range(min, max, deviation);
        }
    }

    private static final class Vein {
        static final BuilderCodec<Vein> CODEC = BuilderCodec.builder(Vein.class, Vein::new)
            .append(new KeyedCodec<>("Block", Codec.STRING), (v, x) -> v.block = x, v -> v.block).add()
            .append(new KeyedCodec<>("Frequency", Codec.DOUBLE), (v, x) -> v.frequency = x, v -> v.frequency).add()
            .append(new KeyedCodec<>("Spacing", Codec.INTEGER), (v, x) -> v.spacing = x, v -> v.spacing).add()
            .append(new KeyedCodec<>("MinRadius", Codec.INTEGER), (v, x) -> v.minRadius = x, v -> v.minRadius).add()
            .append(new KeyedCodec<>("MaxRadius", Codec.INTEGER), (v, x) -> v.maxRadius = x, v -> v.maxRadius).add()
            .build();
        private String block = "Ore_Copper_Stone";
        private double frequency = 1;
        private int spacing = 9;
        private int minRadius = 1;
        private int maxRadius = 3;

        Vein() {}

        Vein(String block, double frequency, int spacing, int minRadius, int maxRadius) {
            this.block = block;
            this.frequency = frequency;
            this.spacing = spacing;
            this.minRadius = minRadius;
            this.maxRadius = maxRadius;
        }
    }
}
