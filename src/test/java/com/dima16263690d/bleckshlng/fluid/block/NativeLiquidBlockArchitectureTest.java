package com.dima16263690d.bleckshlng.fluid.block;

import java.util.Arrays;

import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;

import org.junit.BeforeClass;
import org.junit.Test;

import com.dima16263690d.bleckshlng.coremod.FluidCorePlugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Architecture checks for modern fluid hooks over original 1.12.2 blocks. */
public class NativeLiquidBlockArchitectureTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        if (!Bootstrap.isRegistered()) {
            Bootstrap.register();
        }
    }

    @Test
    public void vanillaWaterAndLavaKeepTheirOriginalBlockClasses() {
        assertTrue(Blocks.WATER instanceof BlockStaticLiquid);
        assertTrue(Blocks.LAVA instanceof BlockStaticLiquid);
        assertTrue(Blocks.FLOWING_WATER instanceof BlockDynamicLiquid);
        assertTrue(Blocks.FLOWING_LAVA instanceof BlockDynamicLiquid);
    }

    @Test
    public void corePluginInstallsVanillaLiquidAndCompatibilityHooks() {
        String[] transformers = new FluidCorePlugin().getASMTransformerClass();
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.VanillaLiquidTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.WaterloggedCompatibilityTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.FluidRenderTransformer"));
    }

    @Test
    public void registryCompatibilityMarkerHasNoReplacementCallbacks() {
        assertEquals(0, ModernLiquidBlockRegistry.class.getDeclaredMethods().length);
        assertFalse(ModernLiquidBlockRegistry.class.isAnnotationPresent(
                net.minecraftforge.fml.common.Mod.EventBusSubscriber.class));
    }
}
