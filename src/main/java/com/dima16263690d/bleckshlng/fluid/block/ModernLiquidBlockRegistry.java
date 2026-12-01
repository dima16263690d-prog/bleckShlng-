package com.dima16263690d.bleckshlng.fluid.block;

/**
 * Compatibility marker for the modern liquid registration subsystem.
 *
 * The actual native blocks are created by ModernLiquidBlockFactory from
 * Block.registerBlocks() before vanilla attaches the original registry names
 * and IDs. No post-registration registry mutation or Blocks field swapping is
 * required.
 */
@Deprecated
public final class ModernLiquidBlockRegistry {
    private ModernLiquidBlockRegistry() {
    }
}
