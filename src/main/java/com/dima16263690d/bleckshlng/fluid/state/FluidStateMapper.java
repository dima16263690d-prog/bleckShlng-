package com.dima16263690d.bleckshlng.fluid.state;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.material.Material;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.state.FluidLevelMapper;
import com.dima16263690d.bleckshlng.fluid.network.ClientFluidStateCache;

/**
 * Reads a fluid state from either the legacy BlockLiquid metadata or the
 * persistent waterlogged-state sidecar.
 */
public final class FluidStateMapper {
    private FluidStateMapper() {
    }

    public static FluidStateBridge fromBlockState(IBlockState state) {
        if (state == null || !(state.getBlock() instanceof BlockLiquid)) {
            return null;
        }

        if (state.getBlock() instanceof IModernLiquidBlock) {
            IModernLiquidBlock liquid =
                    (IModernLiquidBlock) state.getBlock();
            FluidStateBridge.FluidKind kind = liquid.getFluidType().isSame(Fluids.WATER)
                    ? FluidStateBridge.FluidKind.WATER
                    : FluidStateBridge.FluidKind.LAVA;
            int metadata = state.getValue(BlockLiquid.LEVEL).intValue();
            if (liquid.isSourceBlock() || metadata == FluidLevelMapper.SOURCE_METADATA) {
                // In 1.12.2 ItemBucket writes the flowing block at metadata
                // zero; its old first tick promoted that value to the static
                // block. Modern LiquidBlock semantics represent the placed
                // cell as a source immediately.
                return FluidStateBridge.source(kind);
            }

            int amount = FluidLevelMapper.amountFromMetadata(metadata);
            boolean falling = FluidLevelMapper.isFallingMetadata(metadata);
            return FluidStateBridge.flowing(kind, amount, falling);
        }

        Material material = state.getMaterial();
        FluidStateBridge.FluidKind kind;
        if (material == Material.WATER) {
            kind = FluidStateBridge.FluidKind.WATER;
        } else if (material == Material.LAVA) {
            kind = FluidStateBridge.FluidKind.LAVA;
        } else {
            return null;
        }

        return FluidStateBridge.fromLegacyMetadata(kind,
                state.getValue(BlockLiquid.LEVEL).intValue());
    }

    public static FluidStateBridge fromWorld(World world, BlockPos pos,
                                             IBlockState state) {
        FluidStateBridge blockState = fromBlockState(state);
        if (blockState != null) {
            return blockState;
        }

        if (world == null || pos == null || state == null) {
            return null;
        }

        // The sidecar is authoritative when present: it preserves source,
        // amount and falling state. The WATERLOGGED property is only a legacy
        // presence bit and must not overwrite a flowing FluidState.
        if (world.isRemote) {
            FluidStateBridge cached = ClientFluidStateCache.get(
                    world.provider.getDimension(), pos.toLong());
            if (cached != null) {
                return cached;
            }
        } else {
            ChunkFluidData data = ChunkFluidData.get(world);
            FluidStateBridge stored = data == null ? null : data.getFluid(pos);
            if (stored != null) {
                return stored;
            }
        }

        if (state.getBlock() instanceof IFluidContainerAdapter) {
            IFluidContainerAdapter adapter = (IFluidContainerAdapter) state.getBlock();
            FluidState contained = adapter.getContainedFluidState(world, pos, state);
            return toBridge(contained);
        }
        return null;
    }

    private static FluidStateBridge toBridge(FluidState state) {
        if (state == null || state.isEmpty()) {
            return null;
        }
        if (state.getType().isSame(Fluids.WATER)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.WATER)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.WATER,
                            state.getAmount(), state.isFalling());
        }
        if (state.getType().isSame(Fluids.LAVA)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.LAVA)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.LAVA,
                            state.getAmount(), state.isFalling());
        }
        return null;
    }

    public static boolean isSameFluid(FluidStateBridge first, FluidStateBridge second) {
        return first != null && second != null && first.isSameKind(second);
    }
}
