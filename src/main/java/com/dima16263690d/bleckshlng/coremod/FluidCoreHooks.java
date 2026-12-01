package com.dima16263690d.bleckshlng.coremod;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.physics.FluidEntityHandler;

/**
 * Runtime bridge called by the guarded coremod transformers.
 * Returning false/null leaves the original vanilla implementation active.
 */
public final class FluidCoreHooks {
    private static final Logger LOGGER = LogManager.getLogger("BleckShlng/Fluid");
    private static final ThreadLocal<Deque<Boolean>> WORLD_BLOCK_SET_CAPTURE =
            new ThreadLocal<Deque<Boolean>>() {
                @Override
                protected Deque<Boolean> initialValue() {
                    return new ArrayDeque<Boolean>();
                }
            };

    private FluidCoreHooks() {
    }

    /**
     * Records whether this invocation replaces source water with a block
     * supported by the 1.13/1.18 waterlogging rules.
     *
     * A ThreadLocal stack is used instead of an injected bytecode local so
     * existing StackMapTable frames remain untouched. It also supports nested
     * World.setBlockState calls.
     */
    public static void beginWorldBlockSet(World world, BlockPos pos,
                                          IBlockState newState) {
        // Collision boxes are cached on both logical sides. Any block-state
        // replacement invalidates this position before the new shape is read.
        if (world != null && pos != null) {
            com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator
                    .invalidate(world, pos);
        }

        boolean captured = false;
        if (world != null && !world.isRemote && pos != null && newState != null
                && world.isBlockLoaded(pos)) {
            try {
                if (com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                        .canWaterlog(newState.getBlock())) {
                    IBlockState oldState = world.getBlockState(pos);
                    if (oldState != null && oldState.getMaterial() == Material.WATER) {
                        captured = true;
                    } else if (oldState != null) {
                        // The previous host may already contain water in the
                        // persistent sidecar or in its own WATERLOGGED state.
                        FluidStateBridge existingFluid =
                                com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper
                                        .fromWorld(world, pos, oldState);
                        captured = existingFluid != null
                                && existingFluid.getKind()
                                == FluidStateBridge.FluidKind.WATER;

                        // A native adapter changing WATERLOGGED=true to false
                        // is an intentional pickup/state transition, not a
                        // placement into an existing water source.
                        if (captured && oldState.getBlock() == newState.getBlock()
                                && oldState.getBlock() instanceof
                                com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable) {
                            com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable adapter =
                                    (com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable)
                                            oldState.getBlock();
                            if (adapter.isWaterlogged(oldState)
                                    && !adapter.isWaterlogged(newState)) {
                                captured = false;
                            }
                        }
                    }
                }
            } catch (Throwable error) {
                LOGGER.error("Could not inspect water before placing waterloggable block at {}", pos, error);
            }
        }

        WORLD_BLOCK_SET_CAPTURE.get().push(Boolean.valueOf(captured));
    }

    /**
     * Completes the capture after World.setBlockState. The original boolean
     * return value is preserved by the transformer.
     */
    public static void onWorldBlockSet(boolean setSucceeded, World world,
                                       BlockPos pos, IBlockState placedState) {
        Deque<Boolean> captures = WORLD_BLOCK_SET_CAPTURE.get();
        if (captures.isEmpty()) {
            WORLD_BLOCK_SET_CAPTURE.remove();
            return;
        }
        boolean capturedWater = captures.pop().booleanValue();
        if (captures.isEmpty()) {
            WORLD_BLOCK_SET_CAPTURE.remove();
        }

        if (!setSucceeded || !capturedWater || world == null || world.isRemote
                || pos == null || placedState == null || !world.isBlockLoaded(pos)) {
            return;
        }

        try {
            IBlockState actualState = world.getBlockState(pos);
            if (actualState == null || actualState.getBlock() != placedState.getBlock()
                    || !com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                    .canWaterlog(actualState.getBlock())) {
                return;
            }

            if (actualState.getBlock() instanceof
                    com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable) {
                com.dima16263690d.bleckshlng.fluid.waterlogging.WaterloggedFluidHandler
                        .tryWaterlog(world, pos, actualState, 0);
                return;
            }

            com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData data =
                    com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData.get(world);
            if (data == null) {
                return;
            }

            FluidStateBridge water = FluidStateBridge.source(FluidStateBridge.FluidKind.WATER);
            if (data.putWater(pos, water)) {
                com.dima16263690d.bleckshlng.fluid.network.FluidNetwork
                        .syncState(world, pos, water);
                com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler
                        .schedule(world, pos, 5);
                com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator
                        .invalidate(world, pos);
                world.notifyNeighborsOfStateChange(pos, actualState.getBlock(), false);
            }
        } catch (Throwable error) {
            LOGGER.error("Could not transfer source water into placed block at {}", pos, error);
        }
    }

    /** Removes the pending capture when the intercepted method throws. */
    public static void discardWorldBlockSet() {
        Deque<Boolean> captures = WORLD_BLOCK_SET_CAPTURE.get();
        if (!captures.isEmpty()) {
            captures.pop();
        }
        if (captures.isEmpty()) {
            WORLD_BLOCK_SET_CAPTURE.remove();
        }
    }

    /**
     * EntityFishHook checks Material.WATER and BlockLiquid.LEVEL directly
     * instead of using Entity's generic water checks. Expose a waterlogged
     * source as a temporary vanilla water state for the bobber's local test.
     * The world block itself is never changed.
     */
    public static IBlockState getFishHookFluidState(World world, BlockPos pos,
                                                    IBlockState originalState) {
        if (world == null || pos == null || originalState == null) {
            return originalState;
        }

        try {
            FluidStateBridge fluid = com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper
                    .fromWorld(world, pos, originalState);
            if (fluid == null
                    || fluid.getKind() != FluidStateBridge.FluidKind.WATER) {
                return originalState;
            }

            int metadata = fluid.toLegacyMetadata();
            return Blocks.WATER.getDefaultState()
                    .withProperty(BlockLiquid.LEVEL, Integer.valueOf(metadata));
        } catch (Throwable error) {
            LOGGER.error("Fishing bobber waterlogged-state check failed at {}", pos, error);
            return originalState;
        }
    }

    public static boolean applyWaterloggedMovement(boolean vanillaResult, Entity entity) {
        try {
            // Do not skip the sidecar scan when the entity is also touching
            // ordinary water. Both fluid contributions must be applied.
            boolean waterloggedResult =
                    FluidEntityHandler.updateWaterloggedMovement(entity);
            return vanillaResult || waterloggedResult;
        } catch (Throwable error) {
            LOGGER.error("Waterlogged entity movement check failed; keeping vanilla result", error);
            return vanillaResult;
        }
    }

    public static boolean applyWaterloggedInWater(boolean vanillaResult, Entity entity) {
        if (vanillaResult) {
            return true;
        }
        try {
            return FluidEntityHandler.isInWaterloggedFluid(entity);
        } catch (Throwable error) {
            LOGGER.error("Waterlogged isInWater check failed; keeping vanilla result", error);
            return false;
        }
    }

    public static boolean applyWaterloggedMaterialCheck(boolean vanillaResult,
                                                        Entity entity, Material material) {
        if (vanillaResult || material != Material.WATER) {
            return vanillaResult;
        }
        try {
            return FluidEntityHandler.isEyeInWaterloggedFluid(entity);
        } catch (Throwable error) {
            LOGGER.error("Waterlogged eye-fluid check failed; keeping vanilla result", error);
            return false;
        }
    }


}
