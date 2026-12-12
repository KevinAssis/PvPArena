package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;

/** Immutable block data from the installed game prefabs. */
record NativeTrees(List<List<Tree>> species, int reach, int height) {
    private static final String[][] PATHS = {
        {"Oak/Stage_2/Oak_Stage2_001", "Oak/Stage_2/Oak_Stage2_010"},
        {"Beech/Stage_2/Beech_Stage2_001", "Beech/Stage_3/Beech_Stage3_001"},
        {"Cedar/Stage_1/Cedar_Stage1_001", "Cedar/Stage_1/Cedar_Stage1_002"},
        {"Birch/Stage_2/Birch_Stage2_001", "Birch/Stage_2/Birch_Stage2_002"}
    };

    private record Block(int x, int y, int z, int id, int rotation, int filler, int support) {}
    record Tree(List<Block> blocks, int reach, int height) {
        void place(GeneratedBlockChunk chunk, Holder<ChunkStore>[] sections, int x, int y, int z) {
            for (Block block : blocks) {
                int bx = x + block.x();
                int by = y + block.y();
                int bz = z + block.z();
                if (bx >= 0 && bx < ChunkUtil.SIZE && bz >= 0 && bz < ChunkUtil.SIZE && by < ChunkUtil.HEIGHT) {
                    chunk.setBlock(bx, by, bz, block.id(), block.rotation(), block.filler());
                    BlockPhysics.setSupportValue(sections[ChunkUtil.indexSection(by)], bx, by, bz, block.support());
                }
            }
        }
    }

    static NativeTrees load(int maxHeight) {
        var species = new ArrayList<List<Tree>>();
        int reach = 0;
        int height = 0;
        for (String[] paths : PATHS) {
            var variants = new ArrayList<Tree>();
            for (String path : paths) {
                var prefab = PrefabStore.get().getAssetPrefabFromAnyPack("Orbis/Trees/" + path + ".prefab.json");
                if (prefab == null) throw new IllegalArgumentException("Prefab de árvore ausente: " + path);
                int ax = prefab.getAnchorX(), ay = prefab.getAnchorY(), az = prefab.getAnchorZ();
                var blocks = new ArrayList<Block>();
                prefab.forEachBlock((x, y, z, block) -> {
                    if (y >= ay && block.blockId() > 0) {
                        blocks.add(new Block(x - ax, y - ay, z - az, block.blockId(), block.rotation(), block.filler(),
                            block.supportValue()));
                    }
                });
                int width = blocks.stream().mapToInt(b -> Math.max(Math.abs(b.x()), Math.abs(b.z()))).max().orElseThrow();
                int tall = blocks.stream().mapToInt(Block::y).max().orElseThrow() + 1;
                if (tall > maxHeight) continue;
                var base = blocks.stream().filter(b -> b.y() == 0).toList();
                // A second ground contact could keep part of the tree standing after the cut.
                if (base.size() != 1 || base.getFirst().x() != 0 || base.getFirst().z() != 0
                    || !BlockType.getAssetMap().getAsset(base.getFirst().id()).getId().contains("_Trunk")) {
                    throw new IllegalArgumentException("Prefab sem tronco único na âncora: " + path);
                }
                variants.add(new Tree(List.copyOf(blocks), width, tall));
                reach = Math.max(reach, width);
                height = Math.max(height, tall);
            }
            if (!variants.isEmpty()) species.add(List.copyOf(variants));
        }
        return species.isEmpty() ? null : new NativeTrees(List.copyOf(species), reach, height);
    }

    Tree select(SplittableRandom random) {
        var variants = species.get(random.nextInt(species.size()));
        return variants.get(random.nextInt(variants.size()));
    }
}
