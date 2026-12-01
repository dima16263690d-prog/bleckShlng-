package com.dima16263690d.bleckshlng.fluid.waterlogging;

import net.minecraft.block.BlockSlab;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

import org.junit.BeforeClass;
import org.junit.Test;

import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Regression coverage for the real vanilla 1.12.2 slab states used by the
 * backport. No live World is required: these tests validate the host block's
 * actual slab shape and the 1.18.2 waterlogged-source mapping.
 */
public class WaterloggedSlabSemanticsTest {
    private static final BlockPos ORIGIN = BlockPos.ORIGIN;

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        if (!Bootstrap.isRegistered()) {
            Bootstrap.register();
        }
    }

    @Test
    public void bottomSlabUsesTheLowerHalfShapeAndCanBeWaterlogged() {
        IBlockState state = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.BOTTOM);
        AxisAlignedBB shape = state.getBlock().getBoundingBox(state, null, ORIGIN);

        assertTrue(WaterloggedBlockRegistry.canWaterlog(state.getBlock()));
        assertTrue(WaterloggedBlockRegistry.isSingleSlab(state));
        assertEquals(0.0D, shape.minY, 1.0E-7D);
        assertEquals(0.5D, shape.maxY, 1.0E-7D);
    }

    @Test
    public void topSlabUsesTheUpperHalfShapeAndCanBeWaterlogged() {
        IBlockState state = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.TOP);
        AxisAlignedBB shape = state.getBlock().getBoundingBox(state, null, ORIGIN);

        assertTrue(WaterloggedBlockRegistry.canWaterlog(state.getBlock()));
        assertTrue(WaterloggedBlockRegistry.isSingleSlab(state));
        assertEquals(0.5D, shape.minY, 1.0E-7D);
        assertEquals(1.0D, shape.maxY, 1.0E-7D);
    }

    @Test
    public void doubleSlabIsFullAndCannotBeWaterlogged() {
        IBlockState state = Blocks.DOUBLE_STONE_SLAB.getDefaultState();
        AxisAlignedBB shape = state.getBlock().getBoundingBox(state, null, ORIGIN);

        assertFalse(WaterloggedBlockRegistry.canWaterlog(state.getBlock()));
        assertFalse(WaterloggedBlockRegistry.isSingleSlab(state));
        assertEquals(0.0D, shape.minY, 1.0E-7D);
        assertEquals(1.0D, shape.maxY, 1.0E-7D);
    }

    @Test
    public void flowingWaterInsideEitherSingleSlabMapsToASource() {
        IBlockState bottom = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.BOTTOM);
        IBlockState top = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.TOP);
        FluidStateBridge flowing = FluidStateBridge.flowing(
                FluidStateBridge.FluidKind.WATER, 3, true);
        FluidStateBridge source = FluidStateBridge.source(
                FluidStateBridge.FluidKind.WATER);

        assertEquals(source,
                FluidStateMapper.normalizeLegacyWaterloggedFluid(bottom, flowing));
        assertEquals(source,
                FluidStateMapper.normalizeLegacyWaterloggedFluid(top, flowing));
    }

    @Test
    public void doubleSlabCannotExposeAStaleWaterloggedSidecar() {
        IBlockState doubleSlab = Blocks.DOUBLE_STONE_SLAB.getDefaultState();
        FluidStateBridge flowing = FluidStateBridge.flowing(
                FluidStateBridge.FluidKind.WATER, 4, false);

        assertNull(FluidStateMapper.normalizeLegacyWaterloggedFluid(
                doubleSlab, flowing));
    }

    @Test
    public void normalizedWaterloggedStateIsAlwaysAFullSource() {
        IBlockState slab = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.BOTTOM);
        FluidStateBridge normalized = FluidStateMapper.normalizeLegacyWaterloggedFluid(
                slab, FluidStateBridge.flowing(
                        FluidStateBridge.FluidKind.WATER, 1, false));

        assertNotNull(normalized);
        assertTrue(normalized.isSource());
        assertEquals(8, normalized.getAmount());
        assertFalse(normalized.isFalling());
    }
}
