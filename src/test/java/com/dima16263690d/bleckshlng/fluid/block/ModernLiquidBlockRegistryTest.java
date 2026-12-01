package com.dima16263690d.bleckshlng.fluid.block;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Guards against reintroducing the old vanilla registry replacement path. */
public class ModernLiquidBlockRegistryTest {
    @Test
    public void compatibilityMarkerDoesNotRegisterOrMutateVanillaReferences() {
        assertEquals(0, ModernLiquidBlockRegistry.class.getDeclaredMethods().length);
        assertFalse(ModernLiquidBlockRegistry.class.isAnnotationPresent(
                net.minecraftforge.fml.common.Mod.EventBusSubscriber.class));
    }
}
