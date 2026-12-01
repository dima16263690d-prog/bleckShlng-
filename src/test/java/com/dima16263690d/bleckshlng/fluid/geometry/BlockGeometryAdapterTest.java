package com.dima16263690d.bleckshlng.fluid.geometry;

import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;

import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BlockGeometryAdapterTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        if (!Bootstrap.isRegistered()) Bootstrap.register();
    }

    @Test
    public void legacyDoorSignLadderAndSugarCaneStayExcluded() {
        assertTrue(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.OAK_DOOR, Material.WOOD));
        assertTrue(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.STANDING_SIGN, Material.WOOD));
        assertTrue(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.LADDER, Material.WOOD));
        assertTrue(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.REEDS, Material.PLANTS));
    }

    @Test
    public void ordinaryNonMotionBlockingBlocksRemainEligible() {
        assertFalse(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.AIR, Material.AIR));
        assertFalse(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.GLASS, Material.GLASS));
    }

    @Test
    public void legacyWaterLilyBehaviorRemainsUnchanged() {
        assertTrue(BlockGeometryAdapter.isExcludedFromGenericFluidStorage(
                Blocks.WATERLILY, Material.PLANTS));
    }
}
