package com.dima16263690d.bleckshlng.fluid.physics;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.core.FluidState;

/**
 * Opt-in equivalent of the entity collision context's canStandOnFluid query.
 * 1.12.2 has no CollisionContext parameter on the block collision API, so
 * entities that support this behavior expose the decision through this hook.
 */
public interface IFluidSurfaceWalker {
    boolean canStandOnFluid(World world, BlockPos pos,
                            FluidState fluidState, FluidState fluidAbove);
}
