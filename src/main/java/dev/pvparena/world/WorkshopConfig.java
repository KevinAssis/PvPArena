package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

final class WorkshopConfig {
    static final BuilderCodec<WorkshopConfig> CODEC = BuilderCodec.builder(WorkshopConfig.class, WorkshopConfig::new)
        .append(new KeyedCodec<>("Block", Codec.STRING), (c, v) -> c.block = v, c -> c.block).add()
        .append(new KeyedCodec<>("Frequency", Codec.DOUBLE), (c, v) -> c.frequency = v, c -> c.frequency).add()
        .append(new KeyedCodec<>("MinDistance", Codec.INTEGER), (c, v) -> c.minDistance = v, c -> c.minDistance).add()
        .append(new KeyedCodec<>("Radius", Codec.INTEGER), (c, v) -> c.radius = v, c -> c.radius).add()
        .append(new KeyedCodec<>("FloorBlock", Codec.STRING), (c, v) -> c.floor = v, c -> c.floor).add()
        .append(new KeyedCodec<>("MinTier", Codec.INTEGER), (c, v) -> c.minTier = v, c -> c.minTier).add()
        .append(new KeyedCodec<>("MaxTier", Codec.INTEGER), (c, v) -> c.maxTier = v, c -> c.maxTier).add()
        .build();

    private String block = "Bench_WorkBench";
    private double frequency = 0.6;
    private int minDistance = 96;
    private int radius = 6;
    private String floor = "Rock_Stone_Cobble";

    private int minTier = 1;
    private int maxTier = 1;

    static WorkshopConfig optional(String block, double frequency, int tier) {
        var workshop = new WorkshopConfig();
        workshop.block = block;
        workshop.frequency = frequency;
        workshop.minTier = tier;
        workshop.maxTier = tier;
        workshop.radius = 7;
        return workshop;
    }

    String id() { return block; }

    record Bench(String id, int block, double frequency, int distance, int radius, int floor,
                 List<Part> tiers, List<Part> companions, int minTier) {
        int height() {
            return java.util.stream.Stream.concat(tiers.stream(), companions.stream()).mapToInt(Part::height).max().orElse(1);
        }
    }

    record Part(BlockType base, BlockType type, int dx, int dz, List<Vector3i> cells, int augmentLevel) {
        int height() { return 1 + cells.stream().mapToInt(p -> p.y).max().orElse(0); }
    }

    static boolean isWorkshop(BlockType type) {
        return type.getBench() != null || type.getId().equals("Bench_Abilities");
    }

    Bench resolve() throws WorldGenLoadException {
        if (!(frequency >= 0 && frequency <= 1) || minDistance < 0 || radius < 2 || radius > 64) {
            throw new WorldGenLoadException("PvPIslands: valores inválidos para a mesa " + block);
        }
        int index = IslandWorldProvider.blockIndex(block);
        BlockType type = BlockType.getAssetMap().getAsset(index);
        if (type == null || !isWorkshop(type) || type.isState()) {
            throw new WorldGenLoadException("PvPIslands: " + block + " não é um bloco-base de mesa.");
        }
        int supportedTier = 1;
        var bench = type.getBench();
        if (bench != null) {
            while (bench.getTierLevel(supportedTier + 1) != null) supportedTier++;
        }
        if (minTier < 1 || minTier > maxTier || maxTier > supportedTier) {
            throw new WorldGenLoadException("PvPIslands: " + block + " aceita níveis de 1 a " + supportedTier + ".");
        }
        List<Part> companions = new ArrayList<>();
        if (frequency > 0 && block.equals("GoblinLab_Tinkering_Bench")) {
            companions.add(part("GoblinLab_Generator", -4, 0, 1));
            companions.add(part("GoblinLab_Tinkering_Bench_Recipeset_C", 4, 0, 1));
            companions.add(part("Bench_Abilities", 0, 4, 0));
        }
        List<Part> tiers = new ArrayList<>();
        for (int tier = minTier; tier <= maxTier; tier++) {
            var state = tier == 1 ? type : type.getBlockForState(new BenchBlock(tier, null).getTierStateName());
            var part = part(type, state, 0, 0, 0);
            validate(part);
            tiers.add(part);
        }
        for (Part companion : companions) validate(companion);
        return new Bench(block, index, frequency, minDistance, radius, IslandWorldProvider.blockIndex(floor),
            List.copyOf(tiers), List.copyOf(companions), minTier);
    }

    private static Part part(String id, int dx, int dz, int augmentLevel) throws WorldGenLoadException {
        var original = BlockType.getAssetMap().getAsset(IslandWorldProvider.blockIndex(id));
        var state = augmentLevel == 0 ? original : original.getBlockForState("On");
        return part(original, state, dx, dz, augmentLevel);
    }

    private static Part part(BlockType base, BlockType state, int dx, int dz, int augmentLevel) {
        var type = state == null ? base : state;
        List<Vector3i> cells = new ArrayList<>();
        cells.add(new Vector3i());
        BlockBoundingBoxes hitbox = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (hitbox != null) {
            FillerBlockUtil.forEachFillerBlock(hitbox.get(0), (x, y, z) -> {
                if ((x | y | z) != 0) cells.add(new Vector3i(x, y, z));
            });
        }
        return new Part(base, type, dx, dz, List.copyOf(cells), augmentLevel);
    }

    private void validate(Part part) throws WorldGenLoadException {
        if (part.cells().stream().anyMatch(p -> p.y < 0 || square(p.x + part.dx()) + square(p.y + 1)
            + square(p.z + part.dz()) > radius * radius)) {
            throw new WorldGenLoadException("PvPIslands: a mesa " + block + " precisa caber dentro do raio configurado.");
        }
    }

    private static int square(int n) { return n * n; }
}
