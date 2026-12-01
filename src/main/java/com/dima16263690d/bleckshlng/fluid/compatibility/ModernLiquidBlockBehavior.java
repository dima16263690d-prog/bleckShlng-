package com.dima16263690d.bleckshlng.fluid.compatibility;

import java.util.Random;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidVector;
import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
import com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter;
import com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler;
import com.dima16263690d.bleckshlng.fluid.state.FluidProperties;

/**
 * Runtime behavior used directly by the replacement liquid block classes.
 *
 * This is not a transformer or a callback installed into BlockStaticLiquid /
 * BlockDynamicLiquid. The registered replacement block's own virtual methods
 * call this class, and the portable FluidState engine owns every transition.
 */
public final class ModernLiquidBlockBehavior {
    private ModernLiquidBlockBehavior() {
    }

    public static void onPlaced(IModernLiquidBlock block, World world,
                                BlockPos pos, IBlockState state) {
        scheduleFromBlockLifecycle(block, world, pos, state);
    }

    public static void onNeighborChanged(IModernLiquidBlock block, World world,
                                         BlockPos pos, IBlockState state) {
        scheduleFromBlockLifecycle(block, world, pos, state);
    }

    private static void scheduleFromBlockLifecycle(IModernLiquidBlock block,
                                                    World world, BlockPos pos,
                                                    IBlockState state) {
        if (block == null || world == null || pos == null || state == null
                || world.isRemote || !world.isBlockLoaded(pos)) {
            return;
        }

        IBlockState current = world.getBlockState(pos);
        if (current.getBlock() != state.getBlock()
                || !(current.getBlock() instanceof IModernLiquidBlock)) {
            return;
        }

        try {
            Fluid fluid = block.getFluidType();
            if (fluid != null && !fluid.isSame(
                    com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER)
                    && FluidMixingHandler.reactAt(world, pos, current)) {
                return;
            }
            ModernFluidEngine.scheduleFluidTick(world, pos);
        } catch (Throwable error) {
            logFailure("Modern liquid placement/neighbor update failed", pos, error);
            retry(world, pos);
        }
    }

    public static void updateTick(IModernLiquidBlock block, World world,
                                   BlockPos pos, IBlockState expectedState,
                                   Random random) {
        if (!isCurrent(block, world, pos, expectedState) || world.isRemote) {
            return;
        }

        try {
            // The replacement block is the scheduled-tick token. Its own
            // updateTick enters the modern FluidState/FlowingFluid algorithm.
            ModernFluidEngine.tick(world, pos);
        } catch (Throwable error) {
            logFailure("Modern FluidState update failed", pos, error);
            retry(world, pos);
        }
    }

    public static void randomTick(IModernLiquidBlock block, World world,
                                  BlockPos pos, IBlockState state, Random random) {
        if (!isCurrent(block, world, pos, state) || world.isRemote || random == null) {
            return;
        }

        try {
            ModernFluidEngine.randomTick(world, pos, random);
        } catch (Throwable error) {
            logFailure("Modern fluid random tick failed", pos, error);
        }
    }

    public static void animateTick(IModernLiquidBlock block, World world,
                                   BlockPos pos, Random random) {
        if (block == null || world == null || pos == null || random == null
                || !world.isRemote || !world.isBlockLoaded(pos)) {
            return;
        }

        try {
            ModernFluidEngine.animateTick(world, pos, random);
        } catch (Throwable error) {
            logFailure("Modern fluid animation tick failed", pos, error);
        }
    }

    public static Vec3d getFlow(IModernLiquidBlock block, IBlockAccess access,
                                BlockPos pos, IBlockState state) {
        if (!(access instanceof World) || block == null || pos == null
                || state == null || !access.getBlockState(pos).getBlock().equals(state.getBlock())) {
            return Vec3d.ZERO;
        }

        FluidVector flow = ModernFluidEngine.getFlow((World) access, pos);
        return new Vec3d(flow.getX(), flow.getY(), flow.getZ());
    }

    public static Vec3d modifyAcceleration(IModernLiquidBlock block, World world,
                                           BlockPos pos, Entity entity, Vec3d motion) {
        if (motion == null) {
            return Vec3d.ZERO;
        }
        // Entity fluid pushing is centralized in FluidEntityHandler. Returning
        // the incoming accumulator unchanged prevents BlockLiquid's old
        // per-block path from applying a second, water-only current.
        return motion;
    }

    public static int tickRate(IModernLiquidBlock block, World world) {
        if (block == null || block.getFluidType() == null || world == null) {
            return 1;
        }
        return Math.max(1, block.getFluidType().getTickDelay(
                new Minecraft112FluidWorldAdapter(world)));
    }

    private static boolean isCurrent(IModernLiquidBlock block, World world,
                                     BlockPos pos, IBlockState state) {
        return block != null && world != null && pos != null && state != null
                && world.isBlockLoaded(pos)
                && state.getBlock() instanceof IModernLiquidBlock
                && state.getBlock() == block;
    }

    private static void retry(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null
                || !world.isBlockLoaded(pos)) {
            return;
        }
        IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof IModernLiquidBlock)) {
            return;
        }
        int delay = FluidProperties.tickRate(world, state.getMaterial());
        world.scheduleUpdate(pos, state.getBlock(), Math.max(1, delay));
    }

    private static void logFailure(String message, BlockPos pos, Throwable error) {
        if (BleckShlng.LOGGER != null) {
            BleckShlng.LOGGER.error("{} at {}; legacy liquid simulation is not invoked",
                    message, pos, error);
        }
    }
}
