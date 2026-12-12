package dev.pvparena.world;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;

/** Immutable block data from the installed game prefabs. */
record NativeTrees(List<List<Tree>> species, int reach, int height) {
    private static final String[][] PATHS = {
        {"Oak/Stage_1/Oak_Stage1_001", "Oak/Stage_1/Oak_Stage1_002"},
        {"Beech/Stage_1/Beech_Stage1_001", "Beech/Stage_1/Beech_Stage1_002"},
        {"Maple/Stage_0/Maple_Stage0_001"},
        {"Cedar/Stage_0/Cedar_Stage0_001", "Cedar/Stage_0/Cedar_Stage0_002"},
        {"Birch/Stage_1/Birch_Stage1_001", "Birch/Stage_1/Birch_Stage1_002"}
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

    static NativeTrees load() {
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
                if (blocks.stream().noneMatch(b -> b.x() == 0 && b.y() == 0 && b.z() == 0)) {
                    throw new IllegalArgumentException("Prefab sem tronco na âncora: " + path);
                }
                int width = blocks.stream().mapToInt(b -> Math.max(Math.abs(b.x()), Math.abs(b.z()))).max().orElseThrow();
                int tall = blocks.stream().mapToInt(Block::y).max().orElseThrow() + 1;
                variants.add(new Tree(List.copyOf(blocks), width, tall));
                reach = Math.max(reach, width);
                height = Math.max(height, tall);
            }
            species.add(List.copyOf(variants));
        }
        return new NativeTrees(List.copyOf(species), reach, height);
    }

    Tree select(SplittableRandom random) {
        var variants = species.get(random.nextInt(species.size()));
        return variants.get(random.nextInt(variants.size()));
    }
}
