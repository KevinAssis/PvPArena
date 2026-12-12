package dev.pvparena.world;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

record BridgeStairs(int block, int east, int west, int south, int north) {
    static BridgeStairs resolve(String id) throws WorldGenLoadException {
        int block = IslandWorldProvider.blockIndex(id);
        var type = BlockType.getAssetMap().getAsset(block);
        var hitboxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (hitboxes == null) throw invalid(id);
        int east = findRotation(hitboxes, 1, 0);
        int west = findRotation(hitboxes, -1, 0);
        int south = findRotation(hitboxes, 0, 1);
        int north = findRotation(hitboxes, 0, -1);
        if (east < 0 || west < 0 || south < 0 || north < 0) throw invalid(id);
        return new BridgeStairs(block, east, west, south, north);
    }

    int rotation(boolean xAxis, boolean positive) {
        if (xAxis) return positive ? east : west;
        return positive ? south : north;
    }

    private static int findRotation(BlockBoundingBoxes hitboxes, int dx, int dz) {
        for (Rotation yaw : Rotation.NORMAL) {
            int rotation = RotationTuple.index(yaw, Rotation.None, Rotation.None);
            var boxes = hitboxes.get(rotation);
            double highX = .5 + dx * .3, highZ = .5 + dz * .3;
            double lowX = .5 - dx * .3, lowZ = .5 - dz * .3;
            if (boxes.containsPosition(highX, .8, highZ) && boxes.containsPosition(lowX, .25, lowZ)
                && !boxes.containsPosition(lowX, .8, lowZ)) return rotation;
        }
        return -1;
    }

    private static WorldGenLoadException invalid(String id) {
        return new WorldGenLoadException("PvPIslands: " + id + " precisa ter um degrau utilizável em cada direção.");
    }
}
