package com.dima16263690d.bleckshlng.fluid.waterlogging;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.WeakHashMap;

import net.minecraft.util.EnumFacing;
import net.minecraft.block.BlockLiquid;
import net.minecraft.init.Blocks;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;
import com.dima16263690d.bleckshlng.fluid.network.FluidNetwork;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;


/**
 * Server-thread scheduler for fluid states stored inside ordinary blocks.
 * Tasks are only executed while their chunk is already loaded.
 */
@Mod.EventBusSubscriber(modid = "bleckshlng")
public final class FluidTickScheduler {
    private static final Map<World, WorldTasks> PENDING =
            new WeakHashMap<World, WorldTasks>();

    private FluidTickScheduler() {
    }

    public static void schedule(World world, BlockPos pos, int delay) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }
        scheduleAt(world, pos, world.getTotalWorldTime() + Math.max(1, delay));
    }

    /**
     * Cancels a persisted host-fluid tick when its waterlogged block is
     * replaced. Stale priority-queue nodes are ignored by dueByPosition.
     */
    public static void cancel(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }

        WorldTasks tasks = getTasks(world, false);
        if (tasks != null) {
            tasks.dueByPosition.remove(Long.valueOf(pos.toLong()));
        }

        ChunkFluidData data = ChunkFluidData.getIfPresent(world);
        if (data != null) {
            data.removeScheduledTick(pos);
        }
    }

    private static void scheduleAt(World world, BlockPos pos, long dueTime) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }

        long due = Math.max(world.getTotalWorldTime() + 1L, dueTime);
        WorldTasks tasks = getTasks(world, true);
        Long key = Long.valueOf(pos.toLong());
        Long oldDue = tasks.dueByPosition.get(key);

        // Keep the earliest requested update for a position. If an earlier
        // time replaces a later one, the old queue node becomes stale and is
        // ignored when it reaches the head.
        if (oldDue == null || due < oldDue.longValue()) {
            tasks.dueByPosition.put(key, Long.valueOf(due));
            tasks.queue.offer(new ScheduledFluidTick(pos.toLong(), due));

            ChunkFluidData data = ChunkFluidData.get(world);
            if (data != null) {
                data.putScheduledTick(pos, due);
            }
        }
    }

    private static WorldTasks getTasks(World world, boolean create) {
        WorldTasks tasks = PENDING.get(world);
        if (tasks == null && create) {
            tasks = new WorldTasks();
            PENDING.put(world, tasks);
        }
        return tasks;
    }

    private static final class WorldTasks {
        private final Map<Long, Long> dueByPosition =
                new HashMap<Long, Long>();
        private final PriorityQueue<ScheduledFluidTick> queue =
                new PriorityQueue<ScheduledFluidTick>();
    }

    private static final class ScheduledFluidTick
            implements Comparable<ScheduledFluidTick> {
        private final long packedPosition;
        private final long dueTime;

        private ScheduledFluidTick(long packedPosition, long dueTime) {
            this.packedPosition = packedPosition;
            this.dueTime = dueTime;
        }

        @Override
        public int compareTo(ScheduledFluidTick other) {
            if (dueTime < other.dueTime) {
                return -1;
            }
            if (dueTime > other.dueTime) {
                return 1;
            }
            return packedPosition < other.packedPosition ? -1
                    : packedPosition == other.packedPosition ? 0 : 1;
        }
    }

    @SubscribeEvent
    public static void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event == null || event.phase != TickEvent.Phase.END
                || event.world == null || event.world.isRemote) {
            return;
        }

        WorldTasks tasks = getTasks(event.world, false);
        if (tasks == null || tasks.queue.isEmpty()) {
            return;
        }

        long now = event.world.getTotalWorldTime();
        List<BlockPos> duePositions = new ArrayList<BlockPos>();

        // Only inspect entries whose deadline has arrived. Work is O(log N)
        // when scheduling and O(K log N) for K due entries, instead of scanning
        // every pending fluid position on every world tick.
        while (!tasks.queue.isEmpty()
                && tasks.queue.peek().dueTime <= now) {
            ScheduledFluidTick scheduled = tasks.queue.poll();
            Long key = Long.valueOf(scheduled.packedPosition);
            Long currentDue = tasks.dueByPosition.get(key);

            // A newer earlier deadline may have superseded this queue node.
            if (currentDue == null
                    || currentDue.longValue() != scheduled.dueTime) {
                continue;
            }

            BlockPos pos = BlockPos.fromLong(scheduled.packedPosition);
            tasks.dueByPosition.remove(key);

            if (!event.world.isBlockLoaded(pos)) {
                // Keep the work persisted and never force-load an unloaded chunk.
                scheduleAt(event.world, pos, now + 20L);
                continue;
            }

            ChunkFluidData data = ChunkFluidData.get(event.world);
            if (data != null) {
                data.removeScheduledTick(pos);
            }
            duePositions.add(pos);
        }

        // Run callbacks only after queue processing. Fluid updates can schedule
        // new tasks, so they must not mutate this due-entry iteration.
        for (BlockPos pos : duePositions) {
            try {
                net.minecraft.block.state.IBlockState state =
                        event.world.getBlockState(pos);
                if (state.getBlock() == Blocks.WATER
                        || state.getBlock() == Blocks.FLOWING_WATER
                        || state.getBlock() == Blocks.LAVA
                        || state.getBlock() == Blocks.FLOWING_LAVA) {
                    ModernFluidEngine.tick(event.world, pos);
                } else {
                    WaterloggedFluidHandler.tick(event.world, pos);
                }
            } catch (RuntimeException error) {
                schedule(event.world, pos, getFluidTickDelay(event.world, pos));
                if (BleckShlng.LOGGER != null) {
                    BleckShlng.LOGGER.error(
                            "Failed to process scheduled fluid at {}", pos, error);
                }
            }
        }
    }

    /**
     * Returns the 1.18.2 delay for the fluid actually stored in this cell.
     * Waterlogged hosts always expose water sources; generic containers may
     * contain lava and must use its dimension-specific delay.
     */
    public static int getFluidTickDelay(World world, BlockPos pos) {
        if (world == null || pos == null || !world.isBlockLoaded(pos)) {
            return 5;
        }
        net.minecraft.block.state.IBlockState host = world.getBlockState(pos);
        FluidStateBridge fluid = FluidStateMapper.fromWorld(world, pos, host);
        if (fluid == null) {
            return host.getMaterial() == net.minecraft.block.material.Material.LAVA
                    && !world.provider.doesWaterVaporize() ? 30 : 5;
        }
        return getFluidTickDelay(fluid.getKind(),
                world.provider.doesWaterVaporize());
    }

    static int getFluidTickDelay(FluidStateBridge.FluidKind kind,
                                 boolean ultraWarm) {
        return kind == FluidStateBridge.FluidKind.LAVA
                ? (ultraWarm ? 10 : 30) : 5;
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        World world = event.getWorld();
        if (world == null || world.isRemote) {
            return;
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null) {
            return;
        }

        int chunkX = event.getChunk().x;
        int chunkZ = event.getChunk().z;

        // Restore the exact pending tick set from persistent world data.
        for (ChunkFluidData.ScheduledTick tick : data.getScheduledTicksInChunk(chunkX, chunkZ)) {
            scheduleAt(world, tick.getPos(), tick.getDueTime());
        }

        // Compatibility fallback for older saves that contain fluid states
        // but predate persisted tick metadata. Do not shorten a valid modern
        // due time by scheduling every loaded fluid cell after five ticks.
        for (BlockPos pos : data.getPositionsInChunk(chunkX, chunkZ)) {
            if (data.getScheduledTickTime(pos) < 0L) {
                schedule(world, pos, getFluidTickDelay(world, pos));
            }
        }
    }

    // Pending updates are retained while chunks unload. The priority queue
    // defers them without loading chunks; exact due times remain persisted.

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (world != null && !world.isRemote) {
            PENDING.remove(world);
        }
    }



    @SubscribeEvent
    public static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        World world = event.getWorld();
        if (world == null || world.isRemote) {
            return;
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        BlockPos changed = event.getPos();
        scheduleIfWaterlogged(data, world, changed);
        for (EnumFacing side : EnumFacing.values()) {
            scheduleIfWaterlogged(data, world, changed.offset(side));
        }
    }

    private static void scheduleIfWaterlogged(ChunkFluidData data, World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return;
        }

        boolean hasSidecar = data != null && data.getFluid(pos) != null;
        if (hasSidecar) {
            schedule(world, pos, getFluidTickDelay(world, pos));
            return;
        }

        // Blocks may keep fluid directly in their own block state/entity
        // through the 1.18.2 LiquidBlockContainer adapter.
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof IFluidContainerAdapter) {
            FluidState contained = ((IFluidContainerAdapter) state.getBlock())
                    .getContainedFluidState(world, pos, state);
            if (contained != null && !contained.isEmpty()) {
                schedule(world, pos, getFluidTickDelay(world, pos));
            } else {
                // A container may have been drained by another mod/API.
                // Clear any previously replicated state instead of leaving
                // stale fluid geometry in the client chunk cache.
                FluidNetwork.removeState(world, pos);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        World world = event.getWorld();
        if (world == null || world.isRemote) {
            return;
        }

        // BreakEvent fires before the host is replaced. Capture a water
        // FluidState into the persistent sidecar first so its next tick can
        // release it into the now-empty position, just as 1.18.2
        // LiquidBlockContainer removal exposes the contained fluid.
        BlockPos pos = event.getPos();
        ChunkFluidData data = ChunkFluidData.get(world);
        boolean hasSidecar = data != null && data.getFluid(pos) != null;
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        boolean hasContainedFluid = false;

        if (state.getBlock() instanceof IFluidContainerAdapter) {
            FluidState contained = ((IFluidContainerAdapter) state.getBlock())
                    .getContainedFluidState(world, pos, state);
            if (contained != null && !contained.isEmpty()) {
                hasContainedFluid = true;
                if (!hasSidecar && data != null) {
                    FluidStateBridge.FluidKind kind = contained.getType().isSame(Fluids.WATER)
                            ? FluidStateBridge.FluidKind.WATER
                            : FluidStateBridge.FluidKind.LAVA;
                    FluidStateBridge bridge = contained.isSource()
                            ? FluidStateBridge.source(kind)
                            : FluidStateBridge.flowing(kind,
                                    contained.getAmount(), contained.isFalling());
                    data.putFluid(pos, bridge);
                    FluidNetwork.syncState(world, pos, bridge);
                }
            }
        }

        if (hasSidecar || hasContainedFluid) {
            schedule(world, pos, 1);
        }
    }
}
