package com.dima16263690d.bleckshlng.fluid.physics;

import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FluidSurfaceCollisionHooksTest {
    @Test
    public void onlySourceFluidsAndOptedInEntitiesCanUseTheStableSurface() {
        AxisAlignedBB query = new AxisAlignedBB(0.1D, 0.45D, 0.1D,
                0.9D, 0.9D, 0.9D);

        assertTrue(FluidSurfaceCollisionHooks.shouldAddStableSurface(
                true, true, query, BlockPos.ORIGIN));
        assertFalse(FluidSurfaceCollisionHooks.shouldAddStableSurface(
                false, true, query, BlockPos.ORIGIN));
        assertFalse(FluidSurfaceCollisionHooks.shouldAddStableSurface(
                true, false, query, BlockPos.ORIGIN));
    }

    @Test
    public void surfaceMustIntersectTheRequestedCollisionBox() {
        AxisAlignedBB above = new AxisAlignedBB(0.1D, 0.6D, 0.1D,
                0.9D, 1.0D, 0.9D);
        AxisAlignedBB below = new AxisAlignedBB(0.1D, 0.1D, 0.1D,
                0.9D, 0.4D, 0.9D);

        assertFalse(FluidSurfaceCollisionHooks.shouldAddStableSurface(
                true, true, above, BlockPos.ORIGIN));
        assertTrue(FluidSurfaceCollisionHooks.shouldAddStableSurface(
                true, true, below, BlockPos.ORIGIN));
    }
}
