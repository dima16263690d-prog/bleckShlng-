package com.dima16263690d.bleckshlng.fluid.block;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;
import com.dima16263690d.bleckshlng.fluid.compatibility.ModernLiquidBlockBehavior;
import com.dima16263690d.bleckshlng.fluid.core.Fluid;

/**
 * Registered flowing-liquid block. Its parent type exists only to preserve the
 * 1.12.2 Blocks.FLOWING_* field signatures. The old updateTick, random tick,
 * placement and neighbor simulation bodies are never called.
 */
public final class ModernFlowingLiquidBlock extends BlockDynamicLiquid
        implements IModernLiquidBlock {
    private final Fluid fluid;
    private final boolean lava;

    public ModernFlowingLiquidBlock(Material material, Fluid fluid,
                                    boolean lava) {
        super(material);
        this.fluid = fluid;
        this.lava = lava;
        setTickRandomly(lava);
    }

    @Override
    public Fluid getFluidType() {
        return fluid;
    }

    @Override
    public boolean isSourceBlock() {
        return false;
    }

    @Override
    public void onBlockAdded(World world, BlockPos pos, IBlockState state) {
        // Vanilla ItemBucket places FLOWING_WATER/FLOWING_LAVA at metadata 0.
        // In the old engine that state was immediately promoted to the static
        // source block. Preserve that placement contract explicitly: the
        // modern FluidState must be a source before the first fluid tick.
        if (state.getValue(LEVEL).intValue() == 0) {
            Block sourceBlock = lava ? Blocks.LAVA : Blocks.WATER;
            IBlockState sourceState = sourceBlock.getDefaultState();
            if (world.setBlockState(pos, sourceState, 2)
                    && sourceBlock instanceof IModernLiquidBlock) {
                ModernLiquidBlockBehavior.onPlaced(
                        (IModernLiquidBlock) sourceBlock, world, pos, sourceState);
            }
            return;
        }

        ModernLiquidBlockBehavior.onPlaced(this, world, pos, state);
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos,
                                net.minecraft.block.Block neighborBlock,
                                BlockPos neighborPos) {
        ModernLiquidBlockBehavior.onNeighborChanged(this, world, pos, state);
    }

    @Override
    public void updateTick(World world, BlockPos pos, IBlockState state,
                           Random random) {
        ModernLiquidBlockBehavior.updateTick(this, world, pos, state, random);
    }

    @Override
    public void randomTick(World world, BlockPos pos, IBlockState state,
                           Random random) {
        ModernLiquidBlockBehavior.randomTick(this, world, pos, state, random);
    }

    @Override
    public void randomDisplayTick(IBlockState state, World world, BlockPos pos,
                                  Random random) {
        ModernLiquidBlockBehavior.animateTick(this, world, pos, random);
    }

    @Override
    protected Vec3d getFlow(IBlockAccess access, BlockPos pos,
                            IBlockState state) {
        return ModernLiquidBlockBehavior.getFlow(this, access, pos, state);
    }

    @Override
    public Vec3d modifyAcceleration(World world, BlockPos pos, Entity entity,
                                    Vec3d motion) {
        return ModernLiquidBlockBehavior.modifyAcceleration(
                this, world, pos, entity, motion);
    }

    @Override
    public int tickRate(World world) {
        return ModernLiquidBlockBehavior.tickRate(this, world);
    }

    @Override
    public boolean canCollideCheck(IBlockState state, boolean hitIfLiquid) {
        // A metadata-zero flowing state is the legacy bucket-placement token
        // and is normalized to the source block from onBlockAdded.
        return hitIfLiquid && state.getValue(LEVEL).intValue() == 0;
    }

    public boolean isLavaBlock() {
        return lava;
    }
}
