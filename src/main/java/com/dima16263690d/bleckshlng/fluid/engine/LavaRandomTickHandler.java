package com.dima16263690d.bleckshlng.fluid.engine;

import java.util.Random;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Legacy helper for metadata-based lava fire propagation.
 *
 * @deprecated Active replacement blocks delegate random ticks to
 * {@link com.dima16263690d.bleckshlng.fluid.core.LavaFluid}.
 */
@Deprecated
public final class LavaRandomTickHandler {
    private LavaRandomTickHandler() { }

    public static void randomTick(World world, BlockPos origin, Random random) {
        if (world == null || world.isRemote || origin == null || random == null
                || !world.getGameRules().getBoolean("doFireTick")
                || !world.isBlockLoaded(origin)) {
            return;
        }

        int attempts = random.nextInt(3);
        if (attempts > 0) {
            BlockPos cursor = origin;
            for (int i = 0; i < attempts; i++) {
                cursor = cursor.add(random.nextInt(3) - 1, 1,
                        random.nextInt(3) - 1);

                if (!world.isBlockLoaded(cursor)) {
                    return;
                }

                IBlockState target = world.getBlockState(cursor);
                if (target.getMaterial() == Material.AIR) {
                    if (hasFlammableNeighbours(world, cursor)) {
                        world.setBlockState(cursor, Blocks.FIRE.getDefaultState(), 3);
                        return;
                    }
                } else if (target.getMaterial().blocksMovement()) {
                    return;
                }
            }
        } else {
            for (int i = 0; i < 3; i++) {
                BlockPos candidate = origin.add(random.nextInt(3) - 1, 0,
                        random.nextInt(3) - 1);
                BlockPos firePos = candidate.up();
                if (!world.isBlockLoaded(candidate) || !world.isBlockLoaded(firePos)) {
                    return;
                }

                if (world.isAirBlock(firePos) && isFlammable(world, candidate)) {
                    world.setBlockState(firePos, Blocks.FIRE.getDefaultState(), 3);
                }
            }
        }
    }

    private static boolean hasFlammableNeighbours(World world, BlockPos pos) {
        for (EnumFacing direction : EnumFacing.values()) {
            if (!world.isBlockLoaded(pos.offset(direction))) {
                continue;
            }
            if (isFlammable(world, pos.offset(direction))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFlammable(World world, BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= 256 || !world.isBlockLoaded(pos)) {
            return false;
        }
        return world.getBlockState(pos).getMaterial().getCanBurn();
    }
}
