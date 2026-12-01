package com.dima16263690d.bleckshlng.fluid.waterlogging;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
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
            if (adapter.isWaterlogged(blockState)) {
                return false;
            }
            IBlockState changed = adapter.withWaterlogged(blockState, true);
            if (changed == null || changed == blockState
                    || !world.setBlockState(pos, changed, 3)) {
                return false;
            }

            FluidStateBridge stored = FluidStateBridge.source(FluidStateBridge.FluidKind.WATER);
            FluidShapeCalculator.invalidate(world, pos);
            ChunkFluidData data = ChunkFluidData.get(world);
            if (data != null) {
                data.putWater(pos, stored);
            }
            FluidNetwork.syncState(world, pos, stored);
            // Placement only records the source and schedules its first
            // fluid tick. Immediate spreading here duplicated the scheduled
            // update and caused waterlogged blocks to fan out too early.
            FluidTickScheduler.schedule(world, pos, 5);
            return true;
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null || data.getWater(pos) != null) {
            return false;
        }

        FluidStateBridge stored = FluidStateBridge.source(FluidStateBridge.FluidKind.WATER);
        if (!data.putWater(pos, stored)) {
            return false;
        }

        FluidShapeCalculator.invalidate(world, pos);
        FluidNetwork.syncState(world, pos, stored);
        FluidTickScheduler.schedule(world, pos, 1);
        world.notifyNeighborsOfStateChange(pos, blockState.getBlock(), false);
        return true;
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
        FluidTickScheduler.schedule(world, pos, 5);
        return true;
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

        FluidStateBridge stored = incoming.isSource()
                ? FluidStateBridge.source(FluidStateBridge.FluidKind.WATER)
                : FluidStateBridge.flowing(FluidStateBridge.FluidKind.WATER,
                        incoming.getAmount(), incoming.isFalling());
        data.putWater(pos, stored);
        FluidNetwork.syncState(world, pos, stored);
        FluidShapeCalculator.invalidate(world, pos);
        world.notifyNeighborsOfStateChange(pos, host.getBlock(), false);
        FluidTickScheduler.schedule(world, pos,
                incoming.getType().getTickDelay(
                        new com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter(world)));
        return true;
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

        FluidShapeCalculator.invalidate(world, pos);
        FluidNetwork.removeState(world, pos);
        world.notifyNeighborsOfStateChange(pos, state.getBlock(), false);
        return true;
    }

    public static void tick(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null
                || !world.isBlockLoaded(pos)) {
            return;
        }

        IBlockState state = world.getBlockState(pos);

        // The same scheduler also handles native static source blocks.
        // Flowing BlockDynamicLiquid ticks are intercepted by FluidCoreHooks.
        if (state.getBlock() instanceof net.minecraft.block.BlockLiquid) {
            // Native LiquidBlocks carry their own FluidState in metadata.
            // A stale sidecar must not shadow or duplicate that state.
            ChunkFluidData data = ChunkFluidData.get(world);
            if (data != null && data.remove(pos)) {
                FluidNetwork.removeState(world, pos);
            }
            com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine
                    .tick(world, pos);
            return;
        }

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
                        && contained.getType().isSame(
                                com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER)) {
                    ChunkFluidData data = ChunkFluidData.get(world);
                    if (data != null && data.getFluid(pos) == null) {
                        FluidStateBridge stored = contained.isSource()
                                ? FluidStateBridge.source(FluidStateBridge.FluidKind.WATER)
                                : FluidStateBridge.flowing(FluidStateBridge.FluidKind.WATER,
                                        contained.getAmount(), contained.isFalling());
                        if (data.putWater(pos, stored)) {
                            FluidNetwork.syncState(world, pos, stored);
                            FluidShapeCalculator.invalidate(world, pos);
                        }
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
