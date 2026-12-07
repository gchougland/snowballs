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
import javax.annotation.Nullable;

/** Block reads and writes that never load chunks. Callers verify ownership before replacing a block. */
public final class SnowballBlocks {
    private static final int SETTINGS = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO
        | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;

    private SnowballBlocks() {}

    /** The block at a position, or null when its chunk is not loaded. */
    @Nullable
    public static BlockType type(World world, int x, int y, int z) {
        BlockSection section = section(world, x, y, z);
        return section == null ? null : BlockType.getAssetMap().getAsset(section.get(x, y, z));
    }

    /** The block's ID, or null when unavailable; a loaded empty block is {@code Empty}. */
    @Nullable
    public static String id(World world, int x, int y, int z) {
        BlockType type = type(world, x, y, z);
        return type == null ? null : type.getId();
    }

    @Nullable
    static String id(World world, SnowballWorldData.Cell cell) {
        return id(world, cell.x(), cell.y(), cell.z());
    }

    static int rotation(World world, SnowballWorldData.Cell cell) {
        BlockSection section = section(world, cell.x(), cell.y(), cell.z());
        return section == null ? 0 : section.getRotationIndex(cell.x(), cell.y(), cell.z());
    }

    static boolean blocksLineOfSight(World world, SnowballWorldData.Cell cell) {
        BlockType type = type(world, cell.x(), cell.y(), cell.z());
        return type == null || type.getMaterial() == BlockMaterial.Solid;
    }

    static boolean set(World world, SnowballWorldData.Cell cell, String id, int rotation) {
        Ref<ChunkStore> ref = sectionRef(world, cell.x(), cell.y(), cell.z());
        if (ref == null) return false;
        int index = BlockType.getAssetMap().getIndex(id);
        if (index < 0) return false;
        BlockType type = BlockType.getAssetMap().getAsset(index);
        if (type == null) return false;
        return BlockOperations.setBlock(world.getChunkStore(), ref, cell.x(), cell.y(), cell.z(), index, type,
            rotation, FillerBlockUtil.NO_FILLER, SETTINGS);
    }

    @Nullable
    private static Ref<ChunkStore> sectionRef(World world, int x, int y, int z) {
        Ref<ChunkStore> ref = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
        return ref == null || !ref.isValid() ? null : ref;
    }

    @Nullable
    private static BlockSection section(World world, int x, int y, int z) {
        Ref<ChunkStore> ref = sectionRef(world, x, y, z);
        return ref == null ? null : world.getChunkStore().getStore().getComponent(ref, BlockSection.getComponentType());
    }
}
