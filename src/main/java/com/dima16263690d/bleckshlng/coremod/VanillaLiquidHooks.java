package com.dima16263690d.bleckshlng.coremod;

import java.util.Random;
import java.lang.reflect.Method;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter;
import com.dima16263690d.bleckshlng.fluid.core.FluidPos;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.ModernFluidEngine;
import com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler;
import com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler;

/**
 * Lifecycle adapter for the four original vanilla water/lava block instances.
 * Static source blocks use FluidTickScheduler because BlockStaticLiquid's
 * updateTick remains the independent random-tick callback for lava fire.
 */
public final class VanillaLiquidHooks {
    private static final Logger LOGGER = LogManager.getLogger("BleckShlng/VanillaFluid");
    private static volatile Method dripParticleMethod;
    private static volatile boolean dripParticleMethodResolved;
    private static volatile boolean dripParticleWarningLogged;

    private VanillaLiquidHooks() {
    }

    public static void onBlockAdded(BlockLiquid block, World world,
                                    BlockPos pos, IBlockState state) {
        if (!isCurrent(block, world, pos, state)) {
            return;
        }

        // ItemBucket in 1.12.2 initially writes FLOWING_WATER/FLOWING_LAVA at
        // metadata zero. Modern source semantics require this to become the
        // corresponding static source block immediately.
        if (block instanceof BlockDynamicLiquid
                && state.getValue(BlockLiquid.LEVEL).intValue() == 0) {
            Block staticBlock = state.getMaterial() == Material.LAVA
                    ? Blocks.LAVA : Blocks.WATER;
            IBlockState source = staticBlock.getDefaultState();
            if (world.setBlockState(pos, source, 2)) {
                IBlockState actual = world.getBlockState(pos);
                if (actual.getBlock() instanceof BlockLiquid) {
                    scheduleFromLifecycle((BlockLiquid) actual.getBlock(),
                            world, pos, actual);
                }
                return;
            }
        }

        scheduleFromLifecycle(block, world, pos, state);
    }

    public static void onNeighborChanged(BlockLiquid block, IBlockState state,
                                         World world, BlockPos pos,
                                         Block neighborBlock, BlockPos neighborPos) {
        if (!isCurrent(block, world, pos, state)) {
            return;
        }
        scheduleFromLifecycle(block, world, pos, world.getBlockState(pos));
    }

    private static void scheduleFromLifecycle(BlockLiquid block, World world,
                                              BlockPos pos, IBlockState state) {
        if (!isCurrent(block, world, pos, state)) {
            return;
        }

        try {
            if (state.getMaterial() == Material.LAVA
                    && FluidMixingHandler.reactAt(world, pos, state)) {
                return;
            }

            if (block instanceof BlockStaticLiquid) {
                FluidTickScheduler.schedule(world, pos, getTickDelay(world, pos));
            } else {
                ModernFluidEngine.scheduleFluidTick(world, pos);
            }
        } catch (Throwable error) {
            LOGGER.error("Could not schedule modern vanilla fluid at {}", pos, error);
            retry(block, world, pos);
        }
    }

    public static void onDynamicTick(BlockDynamicLiquid block, World world,
                                     BlockPos pos, IBlockState state, Random random) {
        if (!isCurrent(block, world, pos, state) || world.isRemote) {
            return;
        }
        try {
            ModernFluidEngine.tick(world, pos);
        } catch (Throwable error) {
            LOGGER.error("Modern dynamic liquid tick failed at {}", pos, error);
            retry(block, world, pos);
        }
    }

    /** Scheduled update callback for a static vanilla source block. */
    public static void onStaticTick(BlockStaticLiquid block, World world,
                                    BlockPos pos, IBlockState state, Random random) {
        if (!isCurrent(block, world, pos, state) || world.isRemote) {
            return;
        }
        runModernTick(world, pos);
    }

    /** Modern client animation for native water and lava blocks. */
    public static void onAnimateTick(BlockLiquid block, World world, BlockPos pos,
                                     IBlockState state, Random random) {
        if (block == null || world == null || !world.isRemote || pos == null
                || state == null || random == null || !world.isBlockLoaded(pos)
                || world.getBlockState(pos).getBlock() != block || !isNativeLiquid(block)) return;
        try {
            if (ModernFluidEngine.animateTick(world, pos, random) && random.nextInt(10) == 0) {
                trySpawnModernDrip(world, pos);
            }
        } catch (Throwable error) {
            LOGGER.error("Modern liquid animation failed at {}", pos, error);
        }
    }

    private static boolean isNativeLiquid(Block block) {
        return block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }

    /** Lazily resolve client-only drip logic to avoid server-side class linking. */
    private static void trySpawnModernDrip(World world, BlockPos pos) {
        Method method = getDripParticleMethod();
        if (method == null) return;
        try { method.invoke(null, world, pos); }
        catch (Throwable error) {
            if (!dripParticleWarningLogged) {
                dripParticleWarningLogged = true;
                LOGGER.warn("Could not spawn modern fluid drip particles", error);
            }
        }
    }

    private static Method getDripParticleMethod() {
        if (dripParticleMethodResolved) return dripParticleMethod;
        synchronized (VanillaLiquidHooks.class) {
            if (dripParticleMethodResolved) return dripParticleMethod;
            try {
                Class<?> handler = Class.forName(
                        "com.dima16263690d.bleckshlng.client.WaterloggedFluidAnimateHandler",
                        false, VanillaLiquidHooks.class.getClassLoader());
                dripParticleMethod = handler.getMethod("trySpawnDrippingFluid", World.class, BlockPos.class);
            } catch (Throwable ignored) {
                // Client helper is intentionally absent on dedicated servers.
            } finally { dripParticleMethodResolved = true; }
            return dripParticleMethod;
        }
    }

    /**
     * Block.randomTick is the shared 1.12.2 random-tick entry point. In 1.18.2
     * water fluids do not randomly tick, while both flowing and source lava
     * delegate random ticks to LavaFluid.randomTick. Other blocks keep the
     * original Block.randomTick -> updateTick behavior.
     */
    public static void onRandomTick(Block block, World world, BlockPos pos,
                                    IBlockState state, Random random) {
        if (block == null || world == null || pos == null || state == null
                || random == null || world.isRemote || !world.isBlockLoaded(pos)
                || world.getBlockState(pos).getBlock() != block) {
            return;
        }
        if (block == Blocks.WATER || block == Blocks.FLOWING_WATER) {
            return;
        }
        if (block == Blocks.LAVA || block == Blocks.FLOWING_LAVA) {
            try {
                ModernFluidEngine.randomTick(world, pos, random);
            } catch (Throwable error) {
                LOGGER.error("Modern lava random tick failed at {}", pos, error);
            }
            return;
        }
        block.updateTick(world, pos, state, random);
    }

    private static void runModernTick(World world, BlockPos pos) {
        try {
            ModernFluidEngine.tick(world, pos);
        } catch (Throwable error) {
            LOGGER.error("Modern static liquid tick failed at {}", pos, error);
        }
    }

    public static void onStaticRandomTick(BlockStaticLiquid block, World world,
                                          BlockPos pos, IBlockState state,
                                          Random random) {
        if (!isCurrent(block, world, pos, state) || world.isRemote
                || random == null || state.getMaterial() != Material.LAVA) {
            return;
        }
        try {
            ModernFluidEngine.randomTick(world, pos, random);
        } catch (Throwable error) {
            LOGGER.error("Modern lava random tick failed at {}", pos, error);
        }
    }

    public static Vec3d getFlow(BlockLiquid block, IBlockAccess access,
                                BlockPos pos, IBlockState state) {
        if (!(access instanceof World) || block == null || pos == null
                || state == null || access.getBlockState(pos).getBlock() != block) {
            return Vec3d.ZERO;
        }
        try {
            com.dima16263690d.bleckshlng.fluid.core.FluidVector flow =
                    ModernFluidEngine.getFlow((World) access, pos);
            return new Vec3d(flow.getX(), flow.getY(), flow.getZ());
        } catch (Throwable error) {
            LOGGER.error("Could not calculate vanilla liquid flow at {}", pos, error);
            return Vec3d.ZERO;
        }
    }

    /**
     * Entity movement is augmented once by FluidEntityHandler after vanilla's
     * water check; retaining this legacy addition would apply water currents
     * twice and would omit the modern lava current.
     */
    public static Vec3d modifyAcceleration(BlockLiquid block, World world,
                                           BlockPos pos, Entity entity,
                                           Vec3d motion) {
        return motion == null ? Vec3d.ZERO : motion;
    }

    private static boolean isCurrent(BlockLiquid block, World world,
                                     BlockPos pos, IBlockState expected) {
        if (block == null || world == null || pos == null || expected == null
                || world.isRemote || !world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState actual = world.getBlockState(pos);
        return actual.getBlock() == block && expected.getBlock() == block;
    }

    private static void retry(BlockLiquid block, World world, BlockPos pos) {
        if (block == null || world == null || pos == null
                || world.isRemote || !world.isBlockLoaded(pos)) {
            return;
        }
        if (block instanceof BlockStaticLiquid) {
            FluidTickScheduler.schedule(world, pos, getTickDelay(world, pos));
        } else {
            world.scheduleUpdate(pos, block, Math.max(1, block.tickRate(world)));
        }
    }

    private static int getTickDelay(World world, BlockPos pos) {
        if (world == null || pos == null) {
            return 5;
        }
        FluidState state = new Minecraft112FluidWorldAdapter(world).getFluidState(
                new FluidPos(pos.getX(), pos.getY(), pos.getZ()));
        if (!state.isEmpty()) {
            return Math.max(1, state.getType().getTickDelay(
                    new Minecraft112FluidWorldAdapter(world)));
        }
        return world.provider.doesWaterVaporize() ? 10 : 30;
    }
}
