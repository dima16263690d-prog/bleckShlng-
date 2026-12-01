package com.dima16263690d.bleckshlng.fluid.block;

import java.util.Random;

import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.material.Material;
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
 * Registered source-liquid block. Its parent type is retained solely because
 * the public Blocks.WATER / Blocks.LAVA fields in 1.12.2 are typed as
 * BlockStaticLiquid. All inherited liquid lifecycle bodies are overridden.
 */
public final class ModernSourceLiquidBlock extends BlockStaticLiquid
        implements IModernLiquidBlock {
    private final Fluid fluid;
    private final boolean lava;

    public ModernSourceLiquidBlock(Material material, Fluid fluid,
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
        return true;
    }

    @Override
    public void onBlockAdded(World world, BlockPos pos, IBlockState state) {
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
        return hitIfLiquid && isSourceBlock()
                && state.getValue(LEVEL).intValue() == 0;
    }

    public boolean isLavaBlock() {
        return lava;
    }
}
