package com.dima16263690d.bleckshlng.fluid.physics;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.api.FluidAPI;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;

/**
 * Entity-aware 1.18.2 LiquidBlock.STABLE_SHAPE compatibility for 1.12.2.
 * Ordinary entities retain the legacy empty liquid collision shape.
 */
public final class FluidSurfaceCollisionHooks {
    private FluidSurfaceCollisionHooks() {
    }

    public static boolean tryAddFluidSurface(Block block, IBlockState state,
                                             World world, BlockPos pos,
                                             AxisAlignedBB entityBox,
                                             List<AxisAlignedBB> collidingBoxes,
                                             Entity entity, boolean isActualState) {
        if (!isVanillaLiquid(block) || !(block instanceof BlockLiquid)
                || state == null || state.getBlock() != block
                || world == null || pos == null || entityBox == null
                || collidingBoxes == null || !(entity instanceof IFluidSurfaceWalker)
                || !world.isBlockLoaded(pos)) {
            return false;
        }

        FluidState fluid = FluidAPI.getFluidState(world, pos);
        if (fluid.isEmpty() || !fluid.isSource()) {
            return false;
        }

        BlockPos abovePos = pos.up();
        FluidState above = world.isBlockLoaded(abovePos)
                ? FluidAPI.getFluidState(world, abovePos) : FluidState.EMPTY;
        boolean canStand = ((IFluidSurfaceWalker) entity)
                .canStandOnFluid(world, pos, fluid, above);
        if (!shouldAddStableSurface(true, canStand, entityBox, pos)) {
            return false;
        }

        collidingBoxes.add(stableSurface(pos));
        return true;
    }

    /** Pure decision seam used by regression tests. */
    public static boolean shouldAddStableSurface(boolean source,
                                                 boolean canStandOnFluid,
                                                 AxisAlignedBB entityBox,
                                                 BlockPos pos) {
        return source && canStandOnFluid && entityBox != null && pos != null
                && entityBox.intersects(stableSurface(pos));
    }

    private static AxisAlignedBB stableSurface(BlockPos pos) {
        // LiquidBlock.STABLE_SHAPE: 0..16 x 0..8 x 0..16.
        return new AxisAlignedBB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0D, pos.getY() + 0.5D, pos.getZ() + 1.0D);
    }

    private static boolean isVanillaLiquid(Block block) {
        return block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }
}
