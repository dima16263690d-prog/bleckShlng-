package com.dima16263690d.bleckshlng.fluid.engine;

import org.junit.Test;

import com.dima16263690d.bleckshlng.fluid.core.FluidDirection;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FluidMixingHandlerTest {
    @Test
    public void lavaReactsWithWaterBelowBeforeContainerPlacement() {
        assertTrue(FluidMixingHandler.shouldReactDownward(
                Fluids.LAVA, FluidDirection.DOWN, Fluids.waterSource()));
        assertTrue(FluidMixingHandler.shouldReactDownward(
                Fluids.LAVA, FluidDirection.DOWN,
                Fluids.WATER.flowingState(4, false)));
    }

    @Test
    public void otherDirectionsAndFluidFamiliesDoNotTriggerTheReaction() {
        assertFalse(FluidMixingHandler.shouldReactDownward(
                Fluids.LAVA, FluidDirection.NORTH, Fluids.waterSource()));
        assertFalse(FluidMixingHandler.shouldReactDownward(
                Fluids.WATER, FluidDirection.DOWN, Fluids.waterSource()));
        assertFalse(FluidMixingHandler.shouldReactDownward(
                Fluids.LAVA, FluidDirection.DOWN, Fluids.lavaSource()));
        assertFalse(FluidMixingHandler.shouldReactDownward(
                Fluids.LAVA, FluidDirection.DOWN, FluidState.EMPTY));
    }
}
