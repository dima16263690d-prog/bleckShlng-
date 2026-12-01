package com.dima16263690d.bleckshlng.fluid.waterlogging;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraft.util.math.BlockPos;

import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidLevelMapper;

/**
 * Persistent per-dimension storage for fluids held by legacy blocks and
 * the due times of pending fluid updates.
 *
 * 1.12.2 block metadata cannot be expanded safely: sidecar fluid state and
 * scheduler metadata remain outside the original block registry. Both are
 * stored in WorldSavedData and neither operation forces chunks to load.
 */
public class ChunkFluidData extends WorldSavedData {
    private static final String DATA_NAME = "bleckshlng_fluid_states";
    // Historical field name retained for old saves; entries now support both
    // water and lava FluidStates.
    private final Map<Long, FluidStateBridge> waterStates =
            new HashMap<Long, FluidStateBridge>();
    private final Map<Long, Set<Long>> chunkIndex =
            new HashMap<Long, Set<Long>>();
    // Scheduled fluid updates are saved with the world data so a chunk
    // unload or server restart cannot discard a pending fluid tick.
    private final Map<Long, Long> scheduledTicks =
            new HashMap<Long, Long>();
    private final Map<Long, Set<Long>> tickChunkIndex =
            new HashMap<Long, Set<Long>>();

    public ChunkFluidData() {
        super(DATA_NAME);
    }

    public ChunkFluidData(String name) {
        super(name);
    }

    /**
     * Reads existing saved data without creating an empty record. Use this for
     * probes and cleanup paths that must not create WorldSavedData for normal
     * block placements or fluid queries.
     */
    public static ChunkFluidData getIfPresent(World world) {
        if (world == null || world.isRemote) {
            return null;
        }

        MapStorage storage = world.getPerWorldStorage();
        if (storage == null) {
            return null;
        }
        return (ChunkFluidData) storage.getOrLoadData(
                ChunkFluidData.class, DATA_NAME);
    }

    public static ChunkFluidData get(World world) {
        if (world == null || world.isRemote) {
            return null;
        }

        MapStorage storage = world.getPerWorldStorage();
        if (storage == null) {
            return null;
        }

        ChunkFluidData data = (ChunkFluidData) storage.getOrLoadData(
                ChunkFluidData.class, DATA_NAME);
        if (data == null) {
            data = new ChunkFluidData();
            storage.setData(DATA_NAME, data);
        }
        return data;
    }

    public FluidStateBridge getFluid(BlockPos pos) {
        return pos == null ? null : waterStates.get(Long.valueOf(pos.toLong()));
    }

    /** Backward-compatible water-only accessor for existing integrations. */
    public FluidStateBridge getWater(BlockPos pos) {
        FluidStateBridge state = getFluid(pos);
        return state != null && state.getKind() == FluidStateBridge.FluidKind.WATER
                ? state : null;
    }

    public boolean putFluid(BlockPos pos, FluidStateBridge state) {
        if (pos == null || state == null) {
            return false;
        }

        Long key = Long.valueOf(pos.toLong());
        FluidStateBridge old = waterStates.put(key, state);
        if (old == null) {
            addToChunkIndex(key.longValue());
        }
        if (!state.equals(old)) {
            markDirty();
        }
        return true;
    }

    /** Backward-compatible water-only writer. */
    public boolean putWater(BlockPos pos, FluidStateBridge state) {
        return state != null
                && state.getKind() == FluidStateBridge.FluidKind.WATER
                && putFluid(pos, state);
    }

    public boolean remove(BlockPos pos) {
        if (pos == null) {
            return false;
        }

        long packed = pos.toLong();
        FluidStateBridge removed = waterStates.remove(Long.valueOf(packed));
        if (removed != null) {
            removeFromChunkIndex(packed);
            markDirty();
            return true;
        }
        return false;
    }

    public List<BlockPos> getPositionsInChunk(int chunkX, int chunkZ) {
        List<BlockPos> result = new ArrayList<BlockPos>();
        Set<Long> packedPositions = chunkIndex.get(Long.valueOf(chunkKey(chunkX, chunkZ)));
        if (packedPositions == null) {
            return result;
        }
        for (Long key : packedPositions) {
            result.add(BlockPos.fromLong(key.longValue()));
        }
        return result;
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        waterStates.clear();
        chunkIndex.clear();
        scheduledTicks.clear();
        tickChunkIndex.clear();
        NBTTagList entries = compound.getTagList("water", 10);
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            long packedPos = entry.getLong("pos");
            int amount = entry.hasKey("amount") ? entry.getInteger("amount") : 8;
            boolean falling = entry.getBoolean("falling");
            // Old "water" entries had no kind field and always represent water.
            int kindOrdinal = entry.hasKey("kind") ? entry.getInteger("kind")
                    : FluidStateBridge.FluidKind.WATER.ordinal();
            FluidStateBridge.FluidKind[] kinds = FluidStateBridge.FluidKind.values();
            if (kindOrdinal < 0 || kindOrdinal >= kinds.length) {
                continue;
            }
            FluidStateBridge.FluidKind kind = kinds[kindOrdinal];
            // Older sidecar saves did not store an explicit source flag.
            boolean source = entry.hasKey("source")
                    ? entry.getBoolean("source")
                    : amount >= FluidLevelMapper.MAX_AMOUNT && !falling;
            FluidStateBridge state = source
                    ? FluidStateBridge.source(kind)
                    : FluidStateBridge.flowing(kind, amount, falling);
            waterStates.put(Long.valueOf(packedPos), state);
            addToChunkIndex(packedPos);
        }

        // New generic sidecar entries are stored separately from the legacy
        // "water" list so older mod versions never interpret lava as water.
        NBTTagList fluids = compound.getTagList("fluids", 10);
        for (int i = 0; i < fluids.tagCount(); i++) {
            NBTTagCompound entry = fluids.getCompoundTagAt(i);
            long packedPos = entry.getLong("pos");
            int amount = entry.hasKey("amount") ? entry.getInteger("amount") : 8;
            boolean falling = entry.getBoolean("falling");
            int kindOrdinal = entry.hasKey("kind") ? entry.getInteger("kind") : -1;
            FluidStateBridge.FluidKind[] kinds = FluidStateBridge.FluidKind.values();
            if (kindOrdinal < 0 || kindOrdinal >= kinds.length) {
                continue;
            }
            boolean source = entry.hasKey("source")
                    ? entry.getBoolean("source")
                    : amount >= FluidLevelMapper.MAX_AMOUNT && !falling;
            FluidStateBridge state = source
                    ? FluidStateBridge.source(kinds[kindOrdinal])
                    : FluidStateBridge.flowing(kinds[kindOrdinal], amount, falling);
            waterStates.put(Long.valueOf(packedPos), state);
            addToChunkIndex(packedPos);
        }

        NBTTagList ticks = compound.getTagList("ticks", 10);
        for (int i = 0; i < ticks.tagCount(); i++) {
            NBTTagCompound entry = ticks.getCompoundTagAt(i);
            long packedPos = entry.getLong("pos");
            long dueTime = entry.getLong("due");
            scheduledTicks.put(Long.valueOf(packedPos), Long.valueOf(dueTime));
            addToTickChunkIndex(packedPos);
        }
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    private void addToChunkIndex(long packedPos) {
        BlockPos pos = BlockPos.fromLong(packedPos);
        Long key = Long.valueOf(chunkKey(pos.getX() >> 4, pos.getZ() >> 4));
        Set<Long> positions = chunkIndex.get(key);
        if (positions == null) {
            positions = new HashSet<Long>();
            chunkIndex.put(key, positions);
        }
        positions.add(Long.valueOf(packedPos));
    }

    private void removeFromChunkIndex(long packedPos) {
        BlockPos pos = BlockPos.fromLong(packedPos);
        Long key = Long.valueOf(chunkKey(pos.getX() >> 4, pos.getZ() >> 4));
        Set<Long> positions = chunkIndex.get(key);
        if (positions != null) {
            positions.remove(Long.valueOf(packedPos));
            if (positions.isEmpty()) {
                chunkIndex.remove(key);
            }
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        NBTTagList waterEntries = new NBTTagList();
        NBTTagList fluidEntries = new NBTTagList();
        for (Map.Entry<Long, FluidStateBridge> entry : waterStates.entrySet()) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("pos", entry.getKey().longValue());
            tag.setInteger("amount", entry.getValue().getAmount());
            tag.setBoolean("falling", entry.getValue().isFalling());
            tag.setBoolean("source", entry.getValue().isSource());
            tag.setInteger("kind", entry.getValue().getKind().ordinal());
            if (entry.getValue().getKind() == FluidStateBridge.FluidKind.WATER) {
                waterEntries.appendTag(tag);
            } else {
                fluidEntries.appendTag(tag);
            }
        }
        compound.setTag("water", waterEntries);
        compound.setTag("fluids", fluidEntries);

        NBTTagList ticks = new NBTTagList();
        for (Map.Entry<Long, Long> entry : scheduledTicks.entrySet()) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("pos", entry.getKey().longValue());
            tag.setLong("due", entry.getValue().longValue());
            ticks.appendTag(tag);
        }
        compound.setTag("ticks", ticks);
        return compound;
    }

    /**
     * Stores the earliest due time for a fluid tick at this position.
     * Returns true when the persisted schedule changed.
     */
    public boolean putScheduledTick(BlockPos pos, long dueTime) {
        if (pos == null) {
            return false;
        }
        Long key = Long.valueOf(pos.toLong());
        Long old = scheduledTicks.get(key);
        if (old != null && old.longValue() <= dueTime) {
            return false;
        }
        scheduledTicks.put(key, Long.valueOf(dueTime));
        if (old == null) {
            addToTickChunkIndex(key.longValue());
        }
        markDirty();
        return true;
    }

    public boolean removeScheduledTick(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        Long removed = scheduledTicks.remove(Long.valueOf(pos.toLong()));
        if (removed != null) {
            removeFromTickChunkIndex(pos.toLong());
            markDirty();
            return true;
        }
        return false;
    }

    public long getScheduledTickTime(BlockPos pos) {
        if (pos == null) {
            return -1L;
        }
        Long due = scheduledTicks.get(Long.valueOf(pos.toLong()));
        return due == null ? -1L : due.longValue();
    }

    public List<ScheduledTick> getScheduledTicksInChunk(int chunkX, int chunkZ) {
        List<ScheduledTick> result = new ArrayList<ScheduledTick>();
        Set<Long> positions = tickChunkIndex.get(
                Long.valueOf(chunkKey(chunkX, chunkZ)));
        if (positions == null) {
            return result;
        }
        for (Long packed : positions) {
            Long dueTime = scheduledTicks.get(packed);
            if (dueTime != null) {
                result.add(new ScheduledTick(
                        BlockPos.fromLong(packed.longValue()), dueTime.longValue()));
            }
        }
        return result;
    }

    private void addToTickChunkIndex(long packedPos) {
        BlockPos pos = BlockPos.fromLong(packedPos);
        Long key = Long.valueOf(chunkKey(pos.getX() >> 4, pos.getZ() >> 4));
        Set<Long> positions = tickChunkIndex.get(key);
        if (positions == null) {
            positions = new HashSet<Long>();
            tickChunkIndex.put(key, positions);
        }
        positions.add(Long.valueOf(packedPos));
    }

    private void removeFromTickChunkIndex(long packedPos) {
        BlockPos pos = BlockPos.fromLong(packedPos);
        Long key = Long.valueOf(chunkKey(pos.getX() >> 4, pos.getZ() >> 4));
        Set<Long> positions = tickChunkIndex.get(key);
        if (positions != null) {
            positions.remove(Long.valueOf(packedPos));
            if (positions.isEmpty()) {
                tickChunkIndex.remove(key);
            }
        }
    }

    public static final class ScheduledTick {
        private final BlockPos pos;
        private final long dueTime;

        private ScheduledTick(BlockPos pos, long dueTime) {
            this.pos = pos;
            this.dueTime = dueTime;
        }

        public BlockPos getPos() {
            return pos;
        }

        public long getDueTime() {
            return dueTime;
        }
    }
}
