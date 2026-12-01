package com.dima16263690d.bleckshlng.fluid.interaction;

import net.minecraft.util.math.BlockPos;

import org.junit.Test;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** BucketPickup must be scoped to the exact block selected by the ray trace. */
public class FluidBucketHandlerTest {
    @Test
    public void sourceAtClickedPositionCanBePickedUp() {
        BlockPos clicked = new BlockPos(4, 65, -3);
        assertSame(clicked,
                FluidBucketHandler.selectDirectContainerPickupTarget(clicked, true));
    }

    @Test
    public void sourceAtAnotherPositionIsNeverSelected() {
        BlockPos clicked = new BlockPos(4, 65, -3);
        assertNull(FluidBucketHandler.selectDirectContainerPickupTarget(clicked, false));
    }

    @Test
    public void nullRayTracePositionCannotBePickedUp() {
        assertNull(FluidBucketHandler.selectDirectContainerPickupTarget(null, true));
    }
}
