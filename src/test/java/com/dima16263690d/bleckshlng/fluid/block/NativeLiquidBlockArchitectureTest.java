package com.dima16263690d.bleckshlng.fluid.block;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.World;

import org.junit.Test;

import com.dima16263690d.bleckshlng.coremod.FluidCorePlugin;
import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Regression tests proving native liquid behavior is owned by the replacement
 * block classes instead of bytecode interception of the old liquid classes.
 */
public class NativeLiquidBlockArchitectureTest {
    @Test
    public void sourceAndFlowingBlocksAreRegisteredThroughCompatibleTypes() {
        assertTrue(BlockStaticLiquid.class.isAssignableFrom(ModernSourceLiquidBlock.class));
        assertTrue(BlockDynamicLiquid.class.isAssignableFrom(ModernFlowingLiquidBlock.class));
        assertTrue(IModernLiquidBlock.class.isAssignableFrom(ModernSourceLiquidBlock.class));
        assertTrue(IModernLiquidBlock.class.isAssignableFrom(ModernFlowingLiquidBlock.class));
    }

    @Test
    public void sourceBlockDeclaresItsOwnLiquidLifecycle() throws Exception {
        assertDeclared(ModernSourceLiquidBlock.class, "onBlockAdded",
                World.class, BlockPos.class, IBlockState.class);
        assertDeclared(ModernSourceLiquidBlock.class, "neighborChanged",
                IBlockState.class, World.class, BlockPos.class, Block.class, BlockPos.class);
        assertDeclared(ModernSourceLiquidBlock.class, "updateTick",
                World.class, BlockPos.class, IBlockState.class, Random.class);
        assertDeclared(ModernSourceLiquidBlock.class, "randomTick",
                World.class, BlockPos.class, IBlockState.class, Random.class);
        assertDeclared(ModernSourceLiquidBlock.class, "randomDisplayTick",
                IBlockState.class, World.class, BlockPos.class, Random.class);
        assertDeclared(ModernSourceLiquidBlock.class, "modifyAcceleration",
                World.class, BlockPos.class, Entity.class, Vec3d.class);
    }

    @Test
    public void flowingBlockDeclaresItsOwnLiquidLifecycle() throws Exception {
        assertDeclared(ModernFlowingLiquidBlock.class, "onBlockAdded",
                World.class, BlockPos.class, IBlockState.class);
        assertDeclared(ModernFlowingLiquidBlock.class, "neighborChanged",
                IBlockState.class, World.class, BlockPos.class, Block.class, BlockPos.class);
        assertDeclared(ModernFlowingLiquidBlock.class, "updateTick",
                World.class, BlockPos.class, IBlockState.class, Random.class);
        assertDeclared(ModernFlowingLiquidBlock.class, "randomTick",
                World.class, BlockPos.class, IBlockState.class, Random.class);
        assertDeclared(ModernFlowingLiquidBlock.class, "randomDisplayTick",
                IBlockState.class, World.class, BlockPos.class, Random.class);
        assertDeclared(ModernFlowingLiquidBlock.class, "modifyAcceleration",
                World.class, BlockPos.class, Entity.class, Vec3d.class);
    }

    @Test
    public void corePluginDoesNotInstallLegacyLiquidTickTransformer() {
        String[] transformers = new FluidCorePlugin().getASMTransformerClass();
        assertFalse(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.FluidTickTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.WaterloggedCompatibilityTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.FluidRenderTransformer"));
    }

    private static void assertDeclared(Class<?> owner, String method,
                                       Class<?>... parameters) throws Exception {
        Method declared = owner.getDeclaredMethod(method, parameters);
        assertTrue(method + " must be declared by " + owner.getSimpleName(),
                declared.getDeclaringClass() == owner);
    }
}
