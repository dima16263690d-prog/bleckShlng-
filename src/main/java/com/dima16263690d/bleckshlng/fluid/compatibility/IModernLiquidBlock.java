package com.dima16263690d.bleckshlng.fluid.compatibility;

import com.dima16263690d.bleckshlng.fluid.core.Fluid;

/**
 * Marker implemented by the four registered modern liquid block instances.
 * It carries the fluid identity that 1.12.2 split between four block classes.
 */
public interface IModernLiquidBlock {
    Fluid getFluidType();

    boolean isSourceBlock();
}
