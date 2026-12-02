package com.hexvane.snowballs.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

/** Never loads chunks and never replaces blocks unless the caller has verified ownership. */
final class SnowballBlocks {
    static final String PILE = "Snowballs_Pile";
    static final String SECRET = "Snowballs_Secret_Snowflake";
    static final String PACKED = "Snowballs_Packed_Snowball";
    private static final int SETTINGS = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO
        | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;

    private SnowballBlocks() {}

    static BlockSection section(World world, SnowballWorldData.Cell cell) {
        Ref<ChunkStore> ref = world.getChunkStore().getChunkSectionReferenceAtBlock(cell.x(), cell.y(), cell.z());
        return ref == null || !ref.isValid() ? null : world.getChunkStore().getStore().getComponent(ref, BlockSection.getComponentType());
    }

    /** Null means unavailable; Empty is a loaded empty block. */
    static String id(World world, SnowballWorldData.Cell cell) {
        BlockSection section = section(world, cell);
        if (section == null) return null;
        BlockType type = BlockType.getAssetMap().getAsset(section.get(cell.x(), cell.y(), cell.z()));
        return type == null ? null : type.getId();
    }

    static int rotation(World world, SnowballWorldData.Cell cell) {
        BlockSection section = section(world, cell);
        return section == null ? 0 : section.getRotationIndex(cell.x(), cell.y(), cell.z());
    }

    static boolean blocksLineOfSight(World world, SnowballWorldData.Cell cell) {
        BlockSection section = section(world, cell);
        if (section == null) return true;
        BlockType type = BlockType.getAssetMap().getAsset(section.get(cell.x(), cell.y(), cell.z()));
        return type == null || type.getMaterial() == BlockMaterial.Solid;
    }

    static boolean set(World world, SnowballWorldData.Cell cell, String id, int rotation) {
        Ref<ChunkStore> ref = world.getChunkStore().getChunkSectionReferenceAtBlock(cell.x(), cell.y(), cell.z());
        if (ref == null || !ref.isValid()) return false;
        int index = BlockType.getAssetMap().getIndex(id);
        if (index < 0) return false;
        BlockType type = BlockType.getAssetMap().getAsset(index);
        if (type == null) return false;
        return BlockOperations.setBlock(world.getChunkStore(), ref, cell.x(), cell.y(), cell.z(), index, type,
            rotation, FillerBlockUtil.NO_FILLER, SETTINGS);
    }

    static String splatId(int stage) { return stage >= 8 ? PACKED : "Snowballs_Splat_" + stage; }
}
