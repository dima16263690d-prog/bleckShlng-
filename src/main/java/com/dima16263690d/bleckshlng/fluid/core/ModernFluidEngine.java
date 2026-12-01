package com.dima16263690d.bleckshlng.fluid.core;

import java.util.Random;

import com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter;

import net.minecraft.util.math.BlockPos;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.BlockStaticLiquid;
import com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;

/** Entry points that execute the portable fluid domain through the 1.12.2 adapter. */
public final class ModernFluidEngine {
    private ModernFluidEngine() { }

    /**
     * Schedules the modern FluidState update for the exact native liquid block
     * currently occupying this position. The block object is only a Forge
     * 1.12.2 callback token; it does not select or execute the old fluid rules.
     */
    public static boolean scheduleFluidTick(World world, BlockPos blockPos) {
        if (world == null || world.isRemote || blockPos == null
                || !world.isBlockLoaded(blockPos)) {
            return false;
        }

        IBlockState legacyState = world.getBlockState(blockPos);
        net.minecraft.block.Block block = legacyState.getBlock();
        if (block != Blocks.WATER && block != Blocks.FLOWING_WATER
                && block != Blocks.LAVA && block != Blocks.FLOWING_LAVA) {
            return false;
        }

        Minecraft112FluidWorldAdapter adapter =
                new Minecraft112FluidWorldAdapter(world);
        FluidState state = adapter.getFluidState(toFluidPos(blockPos));
        if (state.isEmpty()) {
            return false;
        }

        int delay = Math.max(1, state.getType().getTickDelay(adapter));
        if (block instanceof BlockStaticLiquid) {
            // Static 1.12.2 liquid blocks use updateTick for random lava fire
            // ticks. Fluid simulation ticks use the persistent scheduler.
            FluidTickScheduler.schedule(world, blockPos, delay);
        } else {
            world.scheduleUpdate(blockPos, block, delay);
        }
        return true;
    }

    public static boolean tick(World world, BlockPos blockPos) {
        if (world == null || world.isRemote || blockPos == null
                || !world.isBlockLoaded(blockPos)) {
            return false;
        }

        Minecraft112FluidWorldAdapter adapter =
                new Minecraft112FluidWorldAdapter(world);
        FluidPos pos = toFluidPos(blockPos);
        FluidState state = adapter.getFluidState(pos);
        if (state.isEmpty()) {
            return false;
        }

        state.getType().tick(adapter, pos, state);
        return true;
    }

    public static boolean randomTick(World world, BlockPos blockPos, Random random) {
        if (world == null || world.isRemote || blockPos == null || random == null
                || !world.isBlockLoaded(blockPos)) {
            return false;
        }

        Minecraft112FluidWorldAdapter adapter =
                new Minecraft112FluidWorldAdapter(world);
        FluidPos pos = toFluidPos(blockPos);
        FluidState state = adapter.getFluidState(pos);
        if (state.isEmpty() || !state.getType().isRandomlyTicking()) {
            return false;
        }

        state.getType().randomTick(adapter, pos, state, random);
        return true;
    }

    public static boolean animateTick(World world, BlockPos blockPos, Random random) {
        if (world == null || !world.isRemote || blockPos == null || random == null
                || !world.isBlockLoaded(blockPos)) {
            return false;
        }

        Minecraft112FluidWorldAdapter adapter =
                new Minecraft112FluidWorldAdapter(world);
        FluidPos pos = toFluidPos(blockPos);
        FluidState state = adapter.getFluidState(pos);
        if (state.isEmpty()) {
            return false;
        }

        state.getType().animateTick(adapter, pos, state, random);
        return true;
    }

    public static FluidVector getFlow(World world, BlockPos blockPos) {
        if (world == null || blockPos == null || !world.isBlockLoaded(blockPos)) {
            return FluidVector.ZERO;
        }

        Minecraft112FluidWorldAdapter adapter =
                new Minecraft112FluidWorldAdapter(world);
        FluidPos pos = toFluidPos(blockPos);
        FluidState state = adapter.getFluidState(pos);
        return state.isEmpty()
                ? FluidVector.ZERO : state.getType().getFlow(adapter, pos, state);
    }

    private static FluidPos toFluidPos(BlockPos pos) {
        return new FluidPos(pos.getX(), pos.getY(), pos.getZ());
    }
}
