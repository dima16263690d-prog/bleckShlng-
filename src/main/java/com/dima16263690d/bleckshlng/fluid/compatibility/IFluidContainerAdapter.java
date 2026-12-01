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
    boolean canPlaceFluid(World world, BlockPos pos, IBlockState state, Fluid fluid);

    boolean placeFluid(World world, BlockPos pos, IBlockState state, FluidState fluidState);
}
