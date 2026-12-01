package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

import com.dima16263690d.bleckshlng.client.render.WaterloggedChunkMesher;
import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;

/**
 * Entry point for the modern liquid renderer injected at the head of
 * BlockRendererDispatcher.renderBlock.
 *
 * Native replacement liquids are rendered here before the dispatcher can
 * enter its legacy LIQUID -> BlockFluidRenderer path. The old renderer is
 * never invoked for an IModernLiquidBlock.
 */
public final class FluidRenderHooks {
    private FluidRenderHooks() {
    }

    public static boolean isModernLiquid(IBlockState state) {
        if (state == null) {
            return false;
        }
        net.minecraft.block.Block block = state.getBlock();
        return block instanceof IModernLiquidBlock
                || block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }

    public static boolean renderModernLiquid(IBlockState state, BlockPos pos,
                                             IBlockAccess access,
                                             BufferBuilder buffer) {
        if (!isModernLiquid(state) || pos == null || access == null || buffer == null) {
            return false;
        }
        try {
            return WaterloggedChunkMesher.tessellateFluid(access, state, pos, buffer);
        } catch (Throwable error) {
            if (com.dima16263690d.bleckshlng.BleckShlng.LOGGER != null) {
                com.dima16263690d.bleckshlng.BleckShlng.LOGGER.error(
                        "Modern liquid tessellation failed at {}; trying vanilla liquid rendering",
                        pos, error);
            } else {
                System.err.println("[BleckShlng] Modern liquid tessellation failed at " + pos
                        + ": " + error.getClass().getName() + ": " + error.getMessage());
            }
            // false means "not handled": the transformer continues into the
            // original BlockRendererDispatcher path as a visible fallback.
            return false;
        }
    }

}
