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
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.FlowingFluid;
import com.dima16263690d.bleckshlng.fluid.state.FluidLevelMapper;

/**
 * Flowing LiquidBlock adapter. The superclass is retained only for the
 * Minecraft 1.12.2 Blocks.FLOWING_* field signatures. Its old simulation
 * methods are overridden and never drive the liquid.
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
    public FluidState getFluidState(IBlockState state) {
        if (!(fluid instanceof FlowingFluid) || state == null) {
            return FluidState.EMPTY;
        }

        int metadata = state.getValue(LEVEL).intValue();
        FlowingFluid flowing = (FlowingFluid) fluid;
        if (metadata == FluidLevelMapper.SOURCE_METADATA) {
            // ItemBucket in 1.12.2 first places FLOWING_* with level zero.
            // That temporary state represents the modern source fluid.
            return flowing.getSource().sourceState();
        }

        return flowing.flowingState(
                FluidLevelMapper.amountFromMetadata(metadata),
                FluidLevelMapper.isFallingMetadata(metadata));
    }

    @Override
    public boolean isSourceBlock() {
        return false;
    }

    @Override
    public void onBlockAdded(World world, BlockPos pos, IBlockState state) {
        // Bucket placement uses FLOWING_* at metadata zero in 1.12.2.
        // Normalize it to the modern source block before the first fluid tick.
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
        return hitIfLiquid && state.getValue(LEVEL).intValue() == 0;
    }

    public boolean isLavaBlock() {
        return lava;
    }
}
