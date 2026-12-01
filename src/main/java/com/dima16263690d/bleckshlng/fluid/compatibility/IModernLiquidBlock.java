package com.dima16263690d.bleckshlng.fluid.compatibility;

import net.minecraft.block.state.IBlockState;

import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;

/**
 * Common 1.18.2-style LiquidBlock contract implemented by the two 1.12.2
 * signature adapters (source and flowing). FluidState is independent from
 * the host block state, just as it is in modern Minecraft.
 */
public interface IModernLiquidBlock {
    Fluid getFluidType();

    FluidState getFluidState(IBlockState state);

    boolean isSourceBlock();
}
