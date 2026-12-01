package com.dima16263690d.bleckshlng.fluid.physics;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import com.dima16263690d.bleckshlng.fluid.api.FluidAPI;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.FluidVector;
import com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;

/**
 * Shared entity/fluid movement bridge.
 *
 * Native replacement liquids and fluids stored in waterlogged/container blocks
 * are sampled through the same FluidState API. The 1.12.2 BlockLiquid callback
 * deliberately contributes no current; this class applies the 1.18.2-style
 * fluid-specific coefficients exactly once after Entity.handleWaterMovement.
 */
public final class FluidEntityHandler {
    private static final double WATER_PUSH = 0.014D;
    private static final double LAVA_PUSH_NORMAL = 0.0023333333333333335D;
    private static final double LAVA_PUSH_ULTRA_WARM = 0.007D;
    private static final double MIN_HORIZONTAL_MOTION = 0.003D;
    private static final double MIN_PUSH = 0.0045D;
    private static final double EPSILON = 0.001D;

    private FluidEntityHandler() {
    }

    /**
     * Kept as the transformer-facing entry point for compatibility. Despite
     * the historical name, the pass now handles native water/lava and fluids
     * held by supported containers.
     *
     * @return true only when the entity is intersecting water, preserving the
     * vanilla meaning of Entity.handleWaterMovement().
     */
    public static boolean updateWaterloggedMovement(Entity entity) {
        return updateFluidMovement(entity);
    }

    public static boolean updateFluidMovement(Entity entity) {
        if (entity == null || entity.world == null
                || entity.getRidingEntity() instanceof EntityBoat) {
            return false;
        }

        World world = entity.world;
        AxisAlignedBB bounds = entity.getEntityBoundingBox().shrink(EPSILON);
        int minX = MathHelper.floor(bounds.minX);
        int maxX = MathHelper.ceil(bounds.maxX);
        int minY = MathHelper.floor(bounds.minY);
        int maxY = MathHelper.ceil(bounds.maxY);
        int minZ = MathHelper.floor(bounds.minZ);
        int maxZ = MathHelper.ceil(bounds.maxZ);

        // Do not infer a partial current from an entity volume crossing an
        // unloaded chunk. This matches the modern loaded-area safety rule.
        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    if (!world.isBlockLoaded(new BlockPos(x, y, z))) {
                        return false;
                    }
                }
            }
        }

        boolean touchingWater = false;
        Vec3d waterFlow = Vec3d.ZERO;
        Vec3d lavaFlow = Vec3d.ZERO;
        int waterSamples = 0;
        int lavaSamples = 0;

        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    IBlockState blockState = world.getBlockState(pos);
                    boolean nativeLiquid = blockState.getBlock() instanceof BlockLiquid;
                    boolean fluidContainer = blockState.getBlock() instanceof IFluidContainerAdapter
                            || WaterloggedBlockRegistry.canWaterlog(blockState.getBlock());
                    if (!nativeLiquid && !fluidContainer) {
                        continue;
                    }

                    FluidStateBridge fluid = FluidStateMapper.fromWorld(world, pos, blockState);
                    if (fluid == null) {
                        continue;
                    }

                    float height = FluidAPI.getFluidHeight(world, pos);
                    if (height <= 0.0F) {
                        continue;
                    }

                    // Native liquid blocks occupy their full fluid column.
                    // Container fluid is clipped to the free volume left by
                    // the host collision shape (slabs, stairs, panes, etc.).
                    if (!nativeLiquid) {
                        height = FluidShapeCalculator.getMaxFluidColumnHeight(
                                world, pos, blockState, bounds, height);
                    }

                    double surfaceY = pos.getY() + (double) height;
                    if (height <= 0.0F || surfaceY <= bounds.minY) {
                        continue;
                    }

                    double localFluidDepth = surfaceY - bounds.minY;
                    FluidVector modernFlow = FluidAPI.getFlow(world, pos);
                    Vec3d localFlow = new Vec3d(
                            modernFlow.getX(), modernFlow.getY(), modernFlow.getZ());
                    if (localFluidDepth < 0.4D) {
                        localFlow = localFlow.scale(localFluidDepth);
                    }

                    if (fluid.getKind() == FluidStateBridge.FluidKind.WATER) {
                        touchingWater = true;
                        waterFlow = waterFlow.add(localFlow);
                        waterSamples++;
                    } else {
                        lavaFlow = lavaFlow.add(localFlow);
                        lavaSamples++;
                    }
                }
            }
        }

        if (touchingWater) {
            entity.fallDistance = 0.0F;
            entity.extinguish();
        }

        applyPush(entity, waterFlow, waterSamples, WATER_PUSH, true);
        double lavaPush = world.provider.doesWaterVaporize()
                ? LAVA_PUSH_ULTRA_WARM : LAVA_PUSH_NORMAL;
        applyPush(entity, lavaFlow, lavaSamples, lavaPush, false);

        return touchingWater;
    }

    private static void applyPush(Entity entity, Vec3d flow, int samples,
                                  double coefficient, boolean minimumPush) {
        if (entity == null || flow == null || samples <= 0
                || flow.lengthVector() <= 0.0D) {
            return;
        }

        flow = flow.scale(1.0D / (double) samples);
        if (!(entity instanceof EntityPlayer)) {
            flow = flow.normalize();
        }
        flow = flow.scale(coefficient);

        if (minimumPush
                && Math.abs(entity.motionX) < MIN_HORIZONTAL_MOTION
                && Math.abs(entity.motionZ) < MIN_HORIZONTAL_MOTION
                && flow.lengthVector() < MIN_PUSH) {
            flow = flow.normalize().scale(MIN_PUSH);
        }

        entity.motionX += flow.x;
        entity.motionY += flow.y;
        entity.motionZ += flow.z;
    }

    public static boolean isInWaterloggedFluid(Entity entity) {
        if (entity == null || entity.world == null
                || entity.getRidingEntity() instanceof EntityBoat) {
            return false;
        }

        AxisAlignedBB bounds = entity.getEntityBoundingBox().shrink(EPSILON);
        int minX = MathHelper.floor(bounds.minX);
        int maxX = MathHelper.ceil(bounds.maxX);
        int minY = MathHelper.floor(bounds.minY);
        int maxY = MathHelper.ceil(bounds.maxY);
        int minZ = MathHelper.floor(bounds.minZ);
        int maxZ = MathHelper.ceil(bounds.maxZ);

        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!entity.world.isBlockLoaded(pos)) {
                        continue;
                    }
                    IBlockState blockState = entity.world.getBlockState(pos);
                    if (blockState.getBlock() instanceof BlockLiquid) {
                        continue;
                    }
                    FluidStateBridge fluid = FluidStateMapper.fromWorld(
                            entity.world, pos, blockState);
                    if (fluid == null
                            || fluid.getKind() != FluidStateBridge.FluidKind.WATER) {
                        continue;
                    }
                    float height = FluidAPI.getFluidHeight(entity.world, pos);
                    if (FluidShapeCalculator.intersectsFluidSpace(
                            entity.world, pos, blockState, bounds, height)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isEyeInWaterloggedFluid(Entity entity) {
        if (entity == null || entity.world == null) {
            return false;
        }

        double eyeY = entity.posY + (double) entity.getEyeHeight() - 0.11111111D;
        BlockPos pos = new BlockPos(entity.posX, eyeY, entity.posZ);
        if (!entity.world.isBlockLoaded(pos)) {
            return false;
        }

        IBlockState state = entity.world.getBlockState(pos);
        if (state.getBlock() instanceof BlockLiquid
                || !WaterloggedBlockRegistry.canWaterlog(state.getBlock())) {
            return false;
        }
        FluidStateBridge fluid = FluidStateMapper.fromWorld(entity.world, pos, state);
        if (fluid == null || fluid.getKind() != FluidStateBridge.FluidKind.WATER) {
            return false;
        }

        float height = FluidAPI.getFluidHeight(entity.world, pos);
        return FluidShapeCalculator.containsFluidPoint(entity.world, pos,
                state, entity.posX, eyeY, entity.posZ, height);
    }
}
