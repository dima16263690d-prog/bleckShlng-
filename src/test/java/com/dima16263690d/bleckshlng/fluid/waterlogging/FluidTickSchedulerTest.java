package com.dima16263690d.bleckshlng.fluid.waterlogging;

import org.junit.Test;

import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;

import static org.junit.Assert.assertEquals;

/** 1.18.2 fluid tick delays used by sidecar and container scheduling. */
public class FluidTickSchedulerTest {
    @Test
    public void waterUsesFiveTicksInEveryDimension() {
        assertEquals(5, FluidTickScheduler.getFluidTickDelay(
                FluidStateBridge.FluidKind.WATER, false));
        assertEquals(5, FluidTickScheduler.getFluidTickDelay(
                FluidStateBridge.FluidKind.WATER, true));
    }

    @Test
    public void lavaUsesThirtyTicksNormallyAndTenInUltraWarmDimensions() {
        assertEquals(30, FluidTickScheduler.getFluidTickDelay(
                FluidStateBridge.FluidKind.LAVA, false));
        assertEquals(10, FluidTickScheduler.getFluidTickDelay(
                FluidStateBridge.FluidKind.LAVA, true));
    }
}
