package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.block.state.IBlockState;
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
        return state != null && state.getBlock() instanceof IModernLiquidBlock;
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
            // The liquid is still considered handled. Returning false lets the
            // dispatcher report no emitted vertices without falling back into
            // the old BlockFluidRenderer implementation.
            return false;
        }
    }

    public static void afterRenderBlock(IBlockState state, BlockPos pos,
                                        IBlockAccess access, BufferBuilder buffer) {
        // Waterlogged host fluids are emitted by RenderChunkWaterloggedMixin.
    }
}
