package com.dima16263690d.bleckshlng.fluid.waterlogging;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter;
import com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.network.FluidNetwork;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;

/**
 * Modern waterlogging adapter for legacy 1.12.2 vanilla blocks.
 * The target block itself is never replaced and its metadata stays unchanged.
 */
public final class WaterloggedFluidHandler {
    private WaterloggedFluidHandler() {
    }

    public static boolean tryWaterlog(World world, BlockPos pos,
                                      IBlockState blockState, int legacyLevel) {
        if (world == null || world.isRemote || pos == null || blockState == null
                || !world.isBlockLoaded(pos)
                || world.provider.doesWaterVaporize()
                || blockState.getMaterial() == Material.WATER
                || !WaterloggedBlockRegistry.canWaterlog(blockState.getBlock())) {
            return false;
        }

        if (blockState.getBlock() instanceof IFluidWaterloggable) {
            IFluidWaterloggable adapter = (IFluidWaterloggable) blockState.getBlock();
            if (!adapter.isWaterlogged(blockState)) {
                IBlockState changed = adapter.withWaterlogged(blockState, true);
                if (changed == null || changed.equals(blockState)
                        || !world.setBlockState(pos, changed, 3)) {
                    return false;
                }
            }
        }

        return storeWaterSource(world, pos, blockState.getBlock(), true);
    }

    /**
     * 1.18.2 LiquidBlockContainer#placeLiquid adapter for blocks whose
     * WATERLOGGED property stores water as a source FluidState.
     */
    public static boolean placeFluid(IFluidWaterloggable adapter, World world,
                                     BlockPos pos, IBlockState host,
                                     com.dima16263690d.bleckshlng.fluid.core.FluidState incoming) {
        if (adapter == null || world == null || world.isRemote || pos == null
                || host == null || incoming == null || incoming.isEmpty()
                || !world.isBlockLoaded(pos)
                || world.provider.doesWaterVaporize()
                || !incoming.getType().isSame(
                        com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER)
                || adapter.isWaterlogged(host)) {
            return false;
        }

        IBlockState wet = adapter.withWaterlogged(host, true);
        if (wet == null || wet.equals(host) || !world.setBlockState(pos, wet, 3)) {
            return false;
        }

        // IFluidWaterloggable mirrors the vanilla 1.18.2 SimpleWaterloggedBlock
        // contract: the host's boolean property contains a source, regardless
        // of the amount of the incoming stream.
        FluidStateBridge stored = FluidStateBridge.source(
                FluidStateBridge.FluidKind.WATER);
        ChunkFluidData data = ChunkFluidData.get(world);
        if (data != null) {
            data.putWater(pos, stored);
        }
        FluidNetwork.syncState(world, pos, stored);
        FluidShapeCalculator.invalidate(world, pos);
        world.notifyNeighborsOfStateChange(pos, host.getBlock(), false);
        return storeWaterSource(world, pos, host.getBlock(), true);
    }

    /**
     * Updates an already-waterlogged host from the modern FlowingFluid tick.
     * The host property remains true; the sidecar carries amount/falling data
     * that legacy block metadata cannot represent.
     */
    public static boolean updateFluid(IFluidWaterloggable adapter, World world,
                                      BlockPos pos, IBlockState host,
                                      com.dima16263690d.bleckshlng.fluid.core.FluidState incoming) {
        if (adapter == null || world == null || world.isRemote || pos == null
                || host == null || incoming == null || incoming.isEmpty()
                || !world.isBlockLoaded(pos)
                || world.provider.doesWaterVaporize()
                || !incoming.getType().isSame(
                        com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER)) {
            return false;
        }

        if (!adapter.isWaterlogged(host)) {
            return placeFluid(adapter, world, pos, host, incoming);
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null) {
            return false;
        }

        // WATERLOGGED has source semantics in 1.18.2, even when the
        // incoming fluid state was a flowing stream.
        return storeWaterSource(world, pos, host.getBlock(), true);
    }

    /**
     * Removes stored water from a waterlogged host while keeping the block.
     * Used by empty bucket pickup and sponge absorption.
     */
    public static boolean pickupWater(World world, BlockPos pos, IBlockState state) {
        if (world == null || world.isRemote || pos == null || state == null
                || !world.isBlockLoaded(pos)) {
            return false;
        }

        boolean removed = false;

        if (state.getBlock() instanceof IFluidWaterloggable) {
            IFluidWaterloggable adapter = (IFluidWaterloggable) state.getBlock();
            if (adapter.isWaterlogged(state)) {
                IBlockState changed = adapter.withWaterlogged(state, false);
                // Do not remove the synchronized sidecar state unless the
                // host block actually accepted the transition to dry.
                if (changed == null || changed == state || changed.equals(state)
                        || !world.setBlockState(pos, changed, 3)) {
                    return false;
                }
                removed = true;
            }
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data != null && data.getWater(pos) != null) {
            if (data.remove(pos)) {
                removed = true;
            }
        }

        if (!removed) {
            return false;
        }

        FluidTickScheduler.cancel(world, pos);
        FluidShapeCalculator.invalidate(world, pos);
        FluidNetwork.removeState(world, pos);
        world.notifyNeighborsOfStateChange(pos, state.getBlock(), false);
        return true;
    }

    /**
     * Discards hosted fluid when the block at this position is replaced by a
     * block that cannot contain it, matching a 1.18.2 BlockState replacement.
     */
    public static boolean discardStoredFluid(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null
                || !world.isBlockLoaded(pos)) {
            return false;
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null || data.getFluid(pos) == null) {
            FluidTickScheduler.cancel(world, pos);
            return false;
        }
        if (!data.remove(pos)) {
            return false;
        }

        FluidTickScheduler.cancel(world, pos);
        FluidNetwork.removeState(world, pos);
        FluidShapeCalculator.invalidate(world, pos);
        world.notifyNeighborsOfStateChange(pos,
                world.getBlockState(pos).getBlock(), false);
        return true;
    }

    private static boolean storeWaterSource(World world, BlockPos pos,
                                             net.minecraft.block.Block host,
                                             boolean notifyNeighbors) {
        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null) {
            return false;
        }

        FluidStateBridge existing = data.getFluid(pos);
        if (existing != null
                && existing.getKind() != FluidStateBridge.FluidKind.WATER) {
            return false;
        }

        FluidStateBridge source = FluidStateBridge.source(
                FluidStateBridge.FluidKind.WATER);
        if (!source.equals(existing)) {
            data.putWater(pos, source);
            FluidNetwork.syncState(world, pos, source);
            FluidShapeCalculator.invalidate(world, pos);
            if (notifyNeighbors) {
                world.notifyNeighborsOfStateChange(pos, host, false);
            }
        }

        FluidTickScheduler.schedule(world, pos, waterTickDelay(world));
        return true;
    }

    private static int waterTickDelay(World world) {
        return Math.max(1, Fluids.WATER.getTickDelay(
                new Minecraft112FluidWorldAdapter(world)));
    }

    public static void tick(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null
                || !world.isBlockLoaded(pos)) {
            return;
        }

        IBlockState state = world.getBlockState(pos);

        if (state.getBlock() instanceof
                com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter) {
            com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter
                    container =
                    (com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter)
                            state.getBlock();
            com.dima16263690d.bleckshlng.fluid.core.FluidState contained =
                    container.getContainedFluidState(world, pos, state);
            if (contained != null && !contained.isEmpty()) {
                // Older saves can contain a WATERLOGGED property without the
                // synchronized sidecar entry. Recreate it for chunk rendering
                // and clients while keeping the container's actual FluidState
                // as the simulation source of truth.
                if (state.getBlock() instanceof IFluidWaterloggable
                        && contained.getType().isSame(Fluids.WATER)) {
                    ChunkFluidData data = ChunkFluidData.get(world);
                    FluidStateBridge source = FluidStateBridge.source(
                            FluidStateBridge.FluidKind.WATER);
                    if (data != null && !source.equals(data.getFluid(pos))) {
                        data.putWater(pos, source);
                        FluidNetwork.syncState(world, pos, source);
                        FluidShapeCalculator.invalidate(world, pos);
                    }
                }
                ModernFluidEngine.tick(world, pos);
            } else {
                ChunkFluidData data = ChunkFluidData.get(world);
                if (data != null) {
                    data.remove(pos);
                }
                FluidNetwork.removeState(world, pos);
            }
            return;
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null || data.getFluid(pos) == null) {
            return;
        }

        if (!WaterloggedBlockRegistry.canWaterlog(state.getBlock())) {
            boolean releaseIntoWorld = world.isAirBlock(pos)
                    || state.getBlock().isReplaceable(world, pos);
            FluidStateBridge stored = data.getFluid(pos);
            if (data.remove(pos)) {
                FluidNetwork.removeState(world, pos);
                if (releaseIntoWorld && stored != null) {
                    BlockLiquid legacyBlock;
                    if (stored.getKind() == FluidStateBridge.FluidKind.WATER) {
                        legacyBlock = stored.isSource()
                                ? (BlockLiquid) Blocks.WATER
                                : (BlockLiquid) Blocks.FLOWING_WATER;
                    } else {
                        legacyBlock = stored.isSource()
                                ? (BlockLiquid) Blocks.LAVA
                                : (BlockLiquid) Blocks.FLOWING_LAVA;
                    }
                    IBlockState released = legacyBlock.getDefaultState()
                            .withProperty(BlockLiquid.LEVEL,
                                    Integer.valueOf(stored.toLegacyMetadata()));
                    world.setBlockState(pos, released, 3);
                } else if (!releaseIntoWorld) {
                    world.notifyNeighborsOfStateChange(pos, state.getBlock(), false);
                }
            }
            return;
        }

        ModernFluidEngine.tick(world, pos);
    }
}
