package com.dima16263690d.bleckshlng.fluid.geometry;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

import org.junit.Test;

import static org.junit.Assert.assertSame;

/** Verifies the scoped resolver redirects nested shape reads to one snapshot. */
public class FluidShapeSnapshotTest {
    @Test
    public void nestedWorldStateReadUsesTheActiveChunkSnapshot() {
        final IBlockState snapshotState = proxy(IBlockState.class);
        IBlockAccess snapshot = (IBlockAccess) Proxy.newProxyInstance(
                IBlockAccess.class.getClassLoader(),
                new Class<?>[] { IBlockAccess.class },
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        return "getBlockState".equals(method.getName())
                                ? snapshotState : null;
                    }
                });
        IBlockState liveState = proxy(IBlockState.class);

        FluidShapeCalculator.beginCollisionSnapshot(null, snapshot);
        try {
            assertSame(snapshotState, FluidShapeCalculator.resolveSnapshotBlockState(
                    null, BlockPos.ORIGIN, liveState));
        } finally {
            FluidShapeCalculator.endCollisionSnapshot(null);
        }

        assertSame(liveState, FluidShapeCalculator.resolveSnapshotBlockState(
                null, BlockPos.ORIGIN, liveState));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[] { type }, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        return null;
                    }
                });
    }
}
