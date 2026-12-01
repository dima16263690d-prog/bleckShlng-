package com.dima16263690d.bleckshlng.fluid.compatibility;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.core.FluidVector;
import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
import com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler;
import com.dima16263690d.bleckshlng.fluid.state.FluidLevelMapper;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;

/**
 * Behavioral adapter for the Minecraft 1.18.2 LiquidBlock class.
 *
 * Forge 1.12.2 registers four legacy BlockLiquid instances rather than one
 * LiquidBlock backed by FluidState. We retain those registry objects and their
 * metadata for old-world compatibility, but route every lifecycle operation
 * through this class and the portable FluidState/FlowingFluid engine.
 */
public final class LiquidBlock112Adapter {
    private LiquidBlock112Adapter() {
    }

    public static boolean owns(IBlockState state) {
        if (state == null) {
            return false;
        }
        Block block = state.getBlock();
        return block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }

    /** Equivalent of LiquidBlock#getFluidState(BlockState). */
    public static FluidStateBridge getFluidState(IBlockState state) {
        return FluidStateMapper.fromBlockState(state);
    }

    /** Equivalent of LiquidBlock#onPlace. */
    public static boolean onPlace(World world, BlockPos pos, IBlockState state) {
        return scheduleFromLifecycle(world, pos, state);
    }

    /** Equivalent of LiquidBlock#neighborChanged. */
    public static boolean neighborChanged(World world, BlockPos pos,
                                          IBlockState state) {
        return scheduleFromLifecycle(world, pos, state);
    }

    /**
     * The old engine exposes one neighbor callback where 1.18.2 has
     * updateShape + neighborChanged. Scheduling on every neighbor change is
     * the safe union of both 1.18.2 rules; source adjacency is therefore never
     * missed when the old block API collapses those callbacks.
     */
    private static boolean scheduleFromLifecycle(World world, BlockPos pos,
                                                  IBlockState state) {
        if (!owns(state)) {
            return false;
        }
        if (world == null || pos == null || world.isRemote
                || !world.isBlockLoaded(pos)) {
            return true;
        }

        try {
            IBlockState current = world.getBlockState(pos);
            if (!owns(current)) {
                return true;
            }

            // LiquidBlock#shouldSpreadLiquid: lava reacts to water above or
            // horizontally, and to soul soil + adjacent blue ice. The helper
            // also applies the 1.18.2 source/flowing result and fizz event.
            if (current.getMaterial() == Material.LAVA
                    && FluidMixingHandler.reactAt(world, pos, current)) {
                return true;
            }

            ModernFluidEngine.scheduleFluidTick(world, pos);
            return true;
        } catch (Throwable error) {
            // Do not fall back into BlockStaticLiquid/BlockDynamicLiquid:
            // doing so would re-enable the old 1.12.2 simulation. Retry only
            // through the modern engine's native-block scheduler.
            if (com.dima16263690d.bleckshlng.BleckShlng.LOGGER != null) {
                com.dima16263690d.bleckshlng.BleckShlng.LOGGER.error(
                        "LiquidBlock compatibility lifecycle failed at {}", pos, error);
            }
            ModernFluidEngine.scheduleFluidTick(world, pos);
            return true;
        }
    }

    /** Equivalent of FluidState#tick / FlowingFluid#tick. */
    public static boolean tick(World world, BlockPos pos, IBlockState expectedState) {
        if (!owns(expectedState)) {
            return false;
        }
        if (world == null || pos == null || world.isRemote
                || !world.isBlockLoaded(pos)) {
            return true;
        }

        IBlockState current = world.getBlockState(pos);
        if (!owns(current)) {
            return true;
        }
        try {
            ModernFluidEngine.tick(world, pos);
        } catch (Throwable error) {
            if (com.dima16263690d.bleckshlng.BleckShlng.LOGGER != null) {
                com.dima16263690d.bleckshlng.BleckShlng.LOGGER.error(
                        "Modern FluidState tick failed at {}; legacy simulation remains disabled",
                        pos, error);
            }
            try {
                IBlockState retryState = world.getBlockState(pos);
                if (owns(retryState)) {
                    world.scheduleUpdate(pos, retryState.getBlock(),
                            Math.max(1, com.dima16263690d.bleckshlng.fluid.state.FluidProperties
                                    .tickRate(world, retryState.getMaterial())));
                }
            } catch (Throwable retryError) {
                if (com.dima16263690d.bleckshlng.BleckShlng.LOGGER != null) {
                    com.dima16263690d.bleckshlng.BleckShlng.LOGGER.error(
                            "Could not reschedule failed modern fluid tick at {}", pos, retryError);
                }
            }
        }
        return true;
    }

    /** Equivalent of LiquidBlock#randomTick delegating to FluidState. */
    public static boolean randomTick(Block block, World world, BlockPos pos,
                                     IBlockState state, Random random) {
        if (!owns(state) || block != state.getBlock()) {
            return false;
        }
        if (world == null || pos == null || random == null || world.isRemote
                || !world.isBlockLoaded(pos)) {
            return true;
        }

        FluidStateBridge fluid = getFluidState(state);
        if (fluid != null && fluid.getKind() == FluidStateBridge.FluidKind.LAVA) {
            try {
                ModernFluidEngine.randomTick(world, pos, random);
            } catch (Throwable error) {
                if (com.dima16263690d.bleckshlng.BleckShlng.LOGGER != null) {
                    com.dima16263690d.bleckshlng.BleckShlng.LOGGER.error(
                            "Modern lava random tick failed at {}; legacy random tick remains disabled",
                            pos, error);
                }
            }
        }
        // WaterFluid.isRandomlyTicking() is false; suppress inherited
        // BlockDynamicLiquid.randomTick -> updateTick behavior in 1.12.2.
        return true;
    }

    /** Equivalent of FluidState#animateTick. */
    public static boolean animateTick(World world, BlockPos pos, Random random) {
        if (world == null || pos == null || !world.isRemote
                || random == null || !world.isBlockLoaded(pos)) {
            return false;
        }
        if (!owns(world.getBlockState(pos))) {
            return false;
        }
        return ModernFluidEngine.animateTick(world, pos, random);
    }

    /** Equivalent of FluidState#getFlow. */
    public static FluidVector getFlow(World world, BlockPos pos) {
        if (world == null || pos == null || !world.isBlockLoaded(pos)
                || !owns(world.getBlockState(pos))) {
            return FluidVector.ZERO;
        }
        return ModernFluidEngine.getFlow(world, pos);
    }

    /** Equivalent of LiquidBlock#isPathfindable. */
    public static boolean isPathfindable(IBlockState state) {
        return owns(state) && state.getMaterial() != Material.LAVA;
    }

    /** Equivalent of LiquidBlock#pickupBlock source-level test. */
    public static boolean canPickup(IBlockState state) {
        if (!owns(state)) {
            return false;
        }
        return state.getValue(BlockLiquid.LEVEL).intValue()
                == FluidLevelMapper.SOURCE_METADATA;
    }

    /** Modern LiquidBlock hides the host model and uses the fluid renderer. */
    public static boolean hasInvisibleModel(IBlockState state) {
        return owns(state);
    }

    /** Equivalent of LiquidBlock#skipRendering for equal fluid families. */
    public static boolean skipRendering(IBlockState state, IBlockState neighbor) {
        FluidStateBridge first = getFluidState(state);
        FluidStateBridge second = getFluidState(neighbor);
        return FluidStateMapper.isSameFluid(first, second);
    }
}
