package com.dima16263690d.bleckshlng.fluid.waterlogging;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.util.EnumFacing;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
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
    private static final Map<World, Map<Long, Long>> PENDING =
            new WeakHashMap<World, Map<Long, Long>>();

    private FluidTickScheduler() {
    }

    public static void schedule(World world, BlockPos pos, int delay) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }

        Map<Long, Long> tasks = PENDING.get(world);
        if (tasks == null) {
            tasks = new HashMap<Long, Long>();
            PENDING.put(world, tasks);
        }

        long due = world.getTotalWorldTime() + Math.max(1, delay);
        scheduleAt(world, pos, due);
    }

    private static void scheduleAt(World world, BlockPos pos, long dueTime) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }

        long due = Math.max(world.getTotalWorldTime() + 1L, dueTime);
        Map<Long, Long> tasks = PENDING.get(world);
        if (tasks == null) {
            tasks = new HashMap<Long, Long>();
            PENDING.put(world, tasks);
        }

        Long key = Long.valueOf(pos.toLong());
        Long oldDue = tasks.get(key);
        if (oldDue == null || due < oldDue.longValue()) {
            tasks.put(key, Long.valueOf(due));
            ChunkFluidData data = ChunkFluidData.get(world);
            if (data != null) {
                data.putScheduledTick(pos, dueTime);
            }
        }
    }

    @SubscribeEvent
    public static void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event == null || event.phase != TickEvent.Phase.END
                || event.world == null || event.world.isRemote) {
            return;
        }

        Map<Long, Long> tasks = PENDING.get(event.world);
        if (tasks == null || tasks.isEmpty()) {
            return;
        }

        long now = event.world.getTotalWorldTime();
        List<BlockPos> duePositions = new ArrayList<BlockPos>();
        Iterator<Map.Entry<Long, Long>> iterator = tasks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, Long> task = iterator.next();
            if (task.getValue().longValue() > now) {
                continue;
            }

            BlockPos pos = BlockPos.fromLong(task.getKey().longValue());
            if (!event.world.isBlockLoaded(pos)) {
                // Keep the task pending without loading the chunk. Its persisted
                // due time is restored if the server restarts before the chunk returns.
                task.setValue(Long.valueOf(now + 20L));
                continue;
            }

            iterator.remove();
            ChunkFluidData data = ChunkFluidData.get(event.world);
            if (data != null) {
                data.removeScheduledTick(pos);
            }
            duePositions.add(pos);
        }

        // Run callbacks only after iteration. Fluid updates can schedule more
        // waterlogged positions, and mutating the same HashMap from inside the
        // iterator would otherwise throw ConcurrentModificationException.
        for (BlockPos pos : duePositions) {
            try {
                WaterloggedFluidHandler.tick(event.world, pos);
            } catch (RuntimeException error) {
                // A failed callback must not silently delete a fluid update.
                // Keep the task alive and retry on the next scheduled cycle.
                schedule(event.world, pos, 5);
                if (BleckShlng.LOGGER != null) {
                    BleckShlng.LOGGER.error("Failed to process scheduled fluid at {}", pos, error);
                }
            }
        }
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
                schedule(world, pos, 5);
            }
        }
    }

    // Pending updates are intentionally retained while chunks unload. The
    // world tick loop does not load chunks and defers unloaded work; persisted
    // due times are restored by onChunkLoad after a server restart.

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (world != null && !world.isRemote) {
            PENDING.remove(world);
        }
    }



    /**
     * Fallback for player placement into an existing water block. The coremod
     * World#setBlockState hook handles all world mutations; this Forge event
     * also covers normal ItemBlock placement if another transformer changes
     * the World method before our hook is applied.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.PlaceEvent event) {
        World world = event.getWorld();
        if (world == null || world.isRemote) {
            return;
        }

        BlockPos pos = event.getPos();
        if (pos == null || !world.isBlockLoaded(pos)) {
            return;
        }

        net.minecraft.block.state.IBlockState placedState = world.getBlockState(pos);
        if (!com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                .canWaterlog(placedState.getBlock())) {
            return;
        }

        net.minecraftforge.common.util.BlockSnapshot snapshot = event.getBlockSnapshot();
        if (snapshot == null) {
            return;
        }

        net.minecraft.block.state.IBlockState replacedState = snapshot.getReplacedBlock();
        if (replacedState != null
                && replacedState.getMaterial() == net.minecraft.block.material.Material.WATER) {
            WaterloggedFluidHandler.tryWaterlog(world, pos, placedState, 0);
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
            schedule(world, pos, 5);
            return;
        }

        // Blocks may keep fluid directly in their own block state/entity
        // through the 1.18.2 LiquidBlockContainer adapter.
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof IFluidContainerAdapter) {
            FluidState contained = ((IFluidContainerAdapter) state.getBlock())
                    .getContainedFluidState(world, pos, state);
            if (contained != null && !contained.isEmpty()) {
                schedule(world, pos, 5);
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
