package com.dima16263690d.bleckshlng.fluid.compatibility;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;

/**
 * Forge 1.12.2 adapter for the 1.18.2 LiquidBlockContainer contract.
 *
 * Blocks implement this when they can store a fluid without being replaced by
 * a LiquidBlock. The simulation asks canPlaceFluid before spreading and calls
 * placeFluid only after the modern FlowingFluid rules have accepted the cell.
 */
public interface IFluidContainerAdapter {
    /** Returns the fluid currently hosted by this block, or FluidState.EMPTY. */
    FluidState getContainedFluidState(World world, BlockPos pos, IBlockState state);

    boolean canPlaceFluid(World world, BlockPos pos, IBlockState state, Fluid fluid);

    boolean placeFluid(World world, BlockPos pos, IBlockState state, FluidState fluidState);

    /**
     * Updates the amount/falling/source properties of fluid already hosted by
     * this block. This is distinct from placeFluid, which only admits a new
     * fluid into an empty container.
     */
    boolean setContainedFluidState(World world, BlockPos pos,
                                   IBlockState state, FluidState fluidState);

    /** Removes the hosted fluid while preserving the host block. */
    boolean drainFluid(World world, BlockPos pos, IBlockState state);
}
