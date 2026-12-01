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
    private static final int CAPTURED_WATER = 1;
    private static final int TARGET_WATERLOGGABLE = 1 << 1;
    private static final int CANCELLED_STATIC_LIQUID_TICK = 1 << 2;

    private static final ThreadLocal<Deque<Integer>> WORLD_BLOCK_SET_CAPTURE =
            new ThreadLocal<Deque<Integer>>() {
                @Override
                protected Deque<Integer> initialValue() {
                    return new ArrayDeque<Integer>();
                }
            };

    private FluidCoreHooks() {
    }

    /**
     * Captures the fluid that occupies a cell before World#setBlockState.
     *
     * Bit flags retain both facts needed after the mutation:
     * - the old cell contained water;
     * - the requested new block is allowed to retain water.
     *
     * This also covers replacing a wet single slab with a double slab. In
     * 1.18.2 the double slab has no WATERLOGGED property, so its old water is
     * discarded rather than left behind in a sidecar entry.
     */
    public static void beginWorldBlockSet(World world, BlockPos pos,
                                          IBlockState newState) {
        if (world != null && pos != null) {
            com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator
                    .invalidate(world, pos);
        }

        int capture = 0;
        if (world != null && !world.isRemote && pos != null && newState != null
                && world.isBlockLoaded(pos)) {
            try {
                boolean targetCanWaterlog =
                        com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                                .canWaterlog(newState.getBlock());
                IBlockState oldState = world.getBlockState(pos);
                boolean capturedWater = false;

                // Static vanilla source liquids use the persistent sidecar
                // scheduler. Cancel that old source tick before the replacement
                // block's own onBlockAdded hook schedules its next update.
                if (oldState != null
                        && (oldState.getBlock() == Blocks.WATER
                        || oldState.getBlock() == Blocks.LAVA)
                        && oldState.getBlock() != newState.getBlock()) {
                    capture |= CANCELLED_STATIC_LIQUID_TICK;
                    com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler
                            .cancel(world, pos);
                }

                if (oldState != null && oldState.getMaterial() == Material.WATER) {
                    capturedWater = true;
                } else if (oldState != null) {
                    boolean oldHostMayContainFluid =
                            oldState.getMaterial() == Material.AIR
                            || com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                                    .canWaterlog(oldState.getBlock())
                            || oldState.getBlock() instanceof
                                    com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
                    if (oldHostMayContainFluid) {
                        FluidStateBridge existingFluid =
                                com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper
                                        .fromWorld(world, pos, oldState);
                        capturedWater = existingFluid != null
                                && existingFluid.getKind()
                                == FluidStateBridge.FluidKind.WATER;
                    }
                }

                // Changing an adapter from WATERLOGGED=true to false is a
                // pickup/state transition, not replacing a block with water.
                if (capturedWater && targetCanWaterlog && oldState != null
                        && oldState.getBlock() == newState.getBlock()
                        && oldState.getBlock() instanceof
                        com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable) {
                    com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable adapter =
                            (com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable)
                                    oldState.getBlock();
                    if (adapter.isWaterlogged(oldState)
                            && !adapter.isWaterlogged(newState)) {
                        capturedWater = false;
                    }
                }

                if (capturedWater) {
                    capture |= CAPTURED_WATER;
                }
                if (targetCanWaterlog) {
                    capture |= TARGET_WATERLOGGABLE;
                }
            } catch (Throwable error) {
                LOGGER.error("Could not inspect fluid before changing block at {}", pos, error);
            }
        }

        WORLD_BLOCK_SET_CAPTURE.get().push(Integer.valueOf(capture));
    }

    /**
     * Completes the capture after World#setBlockState. The original boolean
     * return value is preserved by the transformer.
     */
    public static void onWorldBlockSet(boolean setSucceeded, World world,
                                       BlockPos pos, IBlockState placedState) {
        Deque<Integer> captures = WORLD_BLOCK_SET_CAPTURE.get();
        if (captures.isEmpty()) {
            WORLD_BLOCK_SET_CAPTURE.remove();
            return;
        }
        int capture = captures.pop().intValue();
        if (captures.isEmpty()) {
            WORLD_BLOCK_SET_CAPTURE.remove();
        }

        boolean capturedWater = (capture & CAPTURED_WATER) != 0;
        boolean targetCanWaterlog = (capture & TARGET_WATERLOGGABLE) != 0;
        boolean staticTickCancelled = (capture & CANCELLED_STATIC_LIQUID_TICK) != 0;

        if (!setSucceeded && staticTickCancelled && world != null && !world.isRemote
                && pos != null && world.isBlockLoaded(pos)) {
            // A rejected replacement leaves the original static source in
            // place, so restore its pending modern update.
            IBlockState unchanged = world.getBlockState(pos);
            if (unchanged.getBlock() == Blocks.WATER || unchanged.getBlock() == Blocks.LAVA) {
                com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine
                        .scheduleFluidTick(world, pos);
            }
        }

        if (!setSucceeded || !capturedWater || world == null || world.isRemote
                || pos == null || placedState == null || !world.isBlockLoaded(pos)) {
            return;
        }

        try {
            IBlockState actualState = world.getBlockState(pos);
            if (actualState == null
                    || actualState.getBlock() != placedState.getBlock()) {
                return;
            }

            boolean actualCanWaterlog =
                    com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry
                            .canWaterlog(actualState.getBlock());
            if (!targetCanWaterlog || !actualCanWaterlog) {
                // Breaking a waterlogged block exposes its hosted water to
                // the now-empty cell. The scheduler releases that fluid on
                // the next tick, matching the 1.18.2 block-removal behavior.
                // Replacing it with a solid/non-waterloggable block instead
                // consumes the hosted fluid (for example single -> double slab).
                if (actualState.getMaterial() != Material.AIR) {
                    com.dima16263690d.bleckshlng.fluid.waterlogging.WaterloggedFluidHandler
                            .discardStoredFluid(world, pos);

                    // discardStoredFluid also cancels the previous hosted
                    // update. If this replacement itself is one of the four
                    // vanilla liquids, restore the new block's first modern
                    // tick after that cleanup (e.g. FLOWING_WATER -> WATER).
                    if (actualState.getBlock() == Blocks.WATER
                            || actualState.getBlock() == Blocks.FLOWING_WATER
                            || actualState.getBlock() == Blocks.LAVA
                            || actualState.getBlock() == Blocks.FLOWING_LAVA) {
                        com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine
                                .scheduleFluidTick(world, pos);
                    }
                }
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

            FluidStateBridge water =
                    FluidStateBridge.source(FluidStateBridge.FluidKind.WATER);
            FluidStateBridge existing = data.getFluid(pos);
            if (!water.equals(existing)) {
                data.putWater(pos, water);
                com.dima16263690d.bleckshlng.fluid.network.FluidNetwork
                        .syncState(world, pos, water);
                com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator
                        .invalidate(world, pos);
                world.notifyNeighborsOfStateChange(pos, actualState.getBlock(), false);
            }
            com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler
                    .schedule(world, pos,
                            Math.max(1, com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER
                                    .getTickDelay(new com.dima16263690d.bleckshlng.fluid.compatibility
                                            .Minecraft112FluidWorldAdapter(world))));
        } catch (Throwable error) {
            LOGGER.error("Could not transfer source water into placed block at {}", pos, error);
        }
    }

    /** Removes the pending capture when the intercepted method throws. */
    public static void discardWorldBlockSet() {
        Deque<Integer> captures = WORLD_BLOCK_SET_CAPTURE.get();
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
