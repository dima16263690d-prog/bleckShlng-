package com.dima16263690d.bleckshlng.fluid.block;

import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;

import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;

/**
 * Constructs the 1.18.2-style water/lava block implementations while keeping
 * the Java field types required by Minecraft 1.12.2's Blocks class.
 *
 * These factories are called from the transformed Block.registerBlocks()
 * method, before the original registry names and numeric IDs are assigned.
 */
public final class ModernLiquidBlockFactory {
    private ModernLiquidBlockFactory() {
    }

    public static BlockDynamicLiquid createFlowing(Material material) {
        if (material == Material.WATER) {
            return new ModernFlowingLiquidBlock(
                    material, Fluids.FLOWING_WATER, false);
        }
        if (material == Material.LAVA) {
            return new ModernFlowingLiquidBlock(
                    material, Fluids.FLOWING_LAVA, true);
        }
        throw new IllegalArgumentException(
                "Modern flowing liquid supports only water and lava: " + material);
    }

    public static BlockStaticLiquid createSource(Material material) {
        if (material == Material.WATER) {
            return new ModernSourceLiquidBlock(
                    material, Fluids.WATER, false);
        }
        if (material == Material.LAVA) {
            return new ModernSourceLiquidBlock(
                    material, Fluids.LAVA, true);
        }
        throw new IllegalArgumentException(
                "Modern source liquid supports only water and lava: " + material);
    }

    /**
     * Fails early instead of silently running the old liquid implementation
     * when another coremod prevented our registration transformer from firing.
     */
    public static void validateVanillaBindings() {
        requireModern(Blocks.FLOWING_WATER, "minecraft:flowing_water");
        requireModern(Blocks.WATER, "minecraft:water");
        requireModern(Blocks.FLOWING_LAVA, "minecraft:flowing_lava");
        requireModern(Blocks.LAVA, "minecraft:lava");
    }

    private static void requireModern(Object block, String id) {
        if (!(block instanceof IModernLiquidBlock)) {
            throw new IllegalStateException(
                    "Modern 1.18.2 liquid block was not installed for " + id
                            + "; check coremod transformer ordering");
        }
    }
}
