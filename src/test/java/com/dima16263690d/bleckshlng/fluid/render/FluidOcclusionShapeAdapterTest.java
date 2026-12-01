package com.dima16263690d.bleckshlng.fluid.render;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FluidOcclusionShapeAdapterTest {
    @Test
    public void complementaryHalfFacesOccludeTheMergedFace() {
        FluidOcclusionShape first = new FluidOcclusionShape(Arrays.asList(
                new FluidOcclusionRect(0.0D, 0.5D, 0.0D, 1.0D)));
        FluidOcclusionShape second = new FluidOcclusionShape(Arrays.asList(
                new FluidOcclusionRect(0.5D, 1.0D, 0.0D, 1.0D)));

        assertTrue(FluidOcclusionShapeAdapter.isMergedFaceCovered(first, second));
    }

    @Test
    public void gapBetweenOpposingShapesKeepsTheFluidPathOpen() {
        FluidOcclusionShape first = new FluidOcclusionShape(Arrays.asList(
                new FluidOcclusionRect(0.0D, 0.45D, 0.0D, 1.0D)));
        FluidOcclusionShape second = new FluidOcclusionShape(Arrays.asList(
                new FluidOcclusionRect(0.55D, 1.0D, 0.0D, 1.0D)));

        assertFalse(FluidOcclusionShapeAdapter.isMergedFaceCovered(first, second));
    }

    @Test
    public void aSingleFullFaceOccludesTheMergedFace() {
        assertTrue(FluidOcclusionShapeAdapter.isMergedFaceCovered(
                FluidOcclusionShape.FULL, FluidOcclusionShape.EMPTY));
    }

    @Test
    public void twoEmptyFacesDoNotOccludeTheMergedFace() {
        FluidOcclusionShape empty =
                new FluidOcclusionShape(Collections.<FluidOcclusionRect>emptyList());

        assertFalse(FluidOcclusionShapeAdapter.isMergedFaceCovered(empty, empty));
    }
}
