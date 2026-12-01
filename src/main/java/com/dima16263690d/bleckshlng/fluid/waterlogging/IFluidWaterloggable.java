package com.dima16263690d.bleckshlng.fluid.waterlogging;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.waterlogging.WaterloggedFluidHandler;

/**
 * Implement on backported/modded block classes which store waterlogging
 * directly in their own block state/metadata. Existing vanilla 1.12.2 blocks
 * continue to use the persistent sidecar because their metadata cannot change.
 */
public interface IFluidWaterloggable extends IFluidContainerAdapter {
    boolean isWaterlogged(IBlockState state);
    IBlockState withWaterlogged(IBlockState state, boolean waterlogged);

    /**
     * Boolean WATERLOGGED properties represent a full source in the modern
     * fluid model. Flowing water may therefore be stored as a source here.
     * Lava is deliberately rejected by this water-specific interface.
     */
    @Override
    default FluidState getContainedFluidState(World world, BlockPos pos,
                                              IBlockState state) {
        return isWaterlogged(state) ? Fluids.waterSource() : FluidState.EMPTY;
    }

    @Override
    default boolean canPlaceFluid(World world, BlockPos pos,
                                  IBlockState state, Fluid fluid) {
        return world != null && pos != null && state != null
                && fluid != null && fluid.isSame(Fluids.WATER)
                && !world.provider.doesWaterVaporize()
                && !isWaterlogged(state);
    }

    @Override
    default boolean placeFluid(World world, BlockPos pos,
                               IBlockState state, FluidState fluidState) {
        return WaterloggedFluidHandler.placeFluid(this, world, pos, state, fluidState);
    }

    @Override
    default boolean setContainedFluidState(World world, BlockPos pos,
                                           IBlockState state, FluidState fluidState) {
        return WaterloggedFluidHandler.updateFluid(this, world, pos, state, fluidState);
    }

    @Override
    default boolean drainFluid(World world, BlockPos pos, IBlockState state) {
        return WaterloggedFluidHandler.pickupWater(world, pos, state);
    }
}
