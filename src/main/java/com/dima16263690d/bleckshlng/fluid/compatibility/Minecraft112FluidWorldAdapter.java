package com.dima16263690d.bleckshlng.fluid.compatibility;

import java.util.Random;

import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidDirection;
import com.dima16263690d.bleckshlng.fluid.core.FluidParticle;
import com.dima16263690d.bleckshlng.fluid.core.FluidPos;
import com.dima16263690d.bleckshlng.fluid.core.FluidSound;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.FluidWorld;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.geometry.BlockGeometryAdapter;
import com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.network.FluidNetwork;
import com.dima16263690d.bleckshlng.fluid.state.FluidLevelMapper;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;
import com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData;
import com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler;
import com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;

/**
 * The only world/block integration point used by the portable 1.18.2 fluid
 * domain. Fluid algorithms do not depend on World, IBlockState or metadata.
 */
public final class Minecraft112FluidWorldAdapter implements FluidWorld {
    private final World world;

    public Minecraft112FluidWorldAdapter(World world) {
        if (world == null) {
            throw new IllegalArgumentException("World cannot be null");
        }
        this.world = world;
    }

    public World getWorld() {
        return world;
    }

    @Override
    public boolean isLoaded(FluidPos pos) {
        return pos != null && world.isBlockLoaded(toBlockPos(pos));
    }

    @Override
    public FluidState getFluidState(FluidPos pos) {
        if (!isLoaded(pos)) {
            return FluidState.EMPTY;
        }

        BlockPos blockPos = toBlockPos(pos);
        IBlockState host = world.getBlockState(blockPos);
        FluidStateBridge state = FluidStateMapper.fromWorld(world, blockPos, host);
        if (state == null) {
            return FluidState.EMPTY;
        }

        if (state.getKind() == FluidStateBridge.FluidKind.WATER) {
            return state.isSource()
                    ? Fluids.waterSource()
                    : Fluids.WATER.flowingState(state.getAmount(), state.isFalling());
        }
        return state.isSource()
                ? Fluids.lavaSource()
                : Fluids.LAVA.flowingState(state.getAmount(), state.isFalling());
    }

    @Override
    public boolean blocksMotion(FluidPos pos) {
        return !isLoaded(pos) || world.getBlockState(toBlockPos(pos))
                .getMaterial().blocksMovement();
    }

    @Override
    public boolean isSolidMaterial(FluidPos pos) {
        return isLoaded(pos) && world.getBlockState(toBlockPos(pos))
                .getMaterial().isSolid();
    }

    @Override
    public boolean isAir(FluidPos pos) {
        return isLoaded(pos) && world.isAirBlock(toBlockPos(pos));
    }

    @Override
    public boolean isSolidRender(FluidPos pos) {
        return isLoaded(pos) && world.getBlockState(toBlockPos(pos)).isOpaqueCube();
    }

    @Override
    public boolean isIce(FluidPos pos) {
        return isLoaded(pos) && world.getBlockState(toBlockPos(pos))
                .getMaterial() == Material.ICE;
    }

    @Override
    public boolean isFaceSturdy(FluidPos pos, FluidDirection face) {
        if (!isLoaded(pos)) {
            return true;
        }
        BlockPos blockPos = toBlockPos(pos);
        return world.getBlockState(blockPos).isSideSolid(
                world, blockPos, toFacing(face));
    }

    @Override
    public boolean canPassThroughWall(FluidPos from, FluidDirection direction) {
        if (!isLoaded(from)) {
            return false;
        }
        return FluidShapeCalculator.canPassThroughWall(
                world, toBlockPos(from), toFacing(direction));
    }

    @Override
    public boolean canHoldFluid(FluidPos target, Fluid fluid) {
        if (!isLoaded(target) || fluid == null) {
            return false;
        }
        BlockPos blockPos = toBlockPos(target);
        IBlockState state = world.getBlockState(blockPos);

        // Do not take over third-party Forge fluid blocks.
        if (ForgeFluidCompatibility.isForgeFluidBlock(state)) {
            return false;
        }

        // 1.18.2 FlowingFluid#canHoldFluid first delegates to
        // LiquidBlockContainer. The Forge adapter exposes the same contract.
        if (state.getBlock() instanceof IFluidContainerAdapter) {
            return ((IFluidContainerAdapter) state.getBlock())
                    .canPlaceFluid(world, blockPos, state, fluid);
        }

        Material material = toMaterial(fluid);
        if (state.getBlock() instanceof BlockLiquid) {
            return true;
        }
        if (material == Material.WATER
                && WaterloggedBlockRegistry.canWaterlog(state.getBlock())) {
            return BlockGeometryAdapter.canHoldFluid(
                    world, blockPos, state, material);
        }
        return BlockGeometryAdapter.canHoldFluid(
                world, blockPos, state, material);
    }

    @Override
    public boolean canReplaceFluid(FluidPos target, Fluid incoming,
                                   FluidDirection direction) {
        if (!isLoaded(target) || incoming == null) {
            return false;
        }
        BlockPos blockPos = toBlockPos(target);
        IBlockState state = world.getBlockState(blockPos);
        if (ForgeFluidCompatibility.isForgeFluidBlock(state)) {
            return false;
        }

        FluidState existing = getFluidState(target);
        if (!existing.isEmpty()) {
            return existing.getType().canBeReplacedWith(
                    existing, this, target, incoming, direction);
        }

        // FlowingFluid#canSpreadTo delegates replaceability to FluidState and
        // canHoldFluid. Empty fluid states accept any destination that the
        // container contract can hold, including non-motion-blocking blocks
        // that are not marked replaceable by the legacy Block API.
        return canHoldFluid(target, incoming);
    }

    @Override
    public boolean canCreateFluidSource(FluidPos target, Fluid fluid) {
        if (!isLoaded(target) || fluid == null || !fluid.isSame(Fluids.WATER)) {
            return false;
        }
        return ForgeEventFactory.canCreateFluidSource(
                world, toBlockPos(target), Blocks.FLOWING_WATER.getDefaultState(), true);
    }

    @Override
    public void setFluidState(FluidPos pos, FluidState state) {
        if (!isLoaded(pos) || state == null || state.isEmpty()) {
            return;
        }

        BlockPos blockPos = toBlockPos(pos);
        IBlockState host = world.getBlockState(blockPos);

        if (host.getBlock() instanceof IFluidContainerAdapter) {
            IFluidContainerAdapter container =
                    (IFluidContainerAdapter) host.getBlock();
            FluidState existing = getFluidState(pos);
            boolean changed;
            if (existing != null && !existing.isEmpty()) {
                changed = container.setContainedFluidState(
                        world, blockPos, host, state);
            } else if (container.canPlaceFluid(
                    world, blockPos, host, state.getType())) {
                changed = container.placeFluid(world, blockPos, host, state);
            } else {
                changed = false;
            }
            if (changed) {
                FluidNetwork.syncState(world, blockPos, toBridge(state));
                FluidShapeCalculator.invalidate(world, blockPos);
                scheduleFluidTick(pos, state.getType(),
                        state.getType().getTickDelay(this));
            }
            // A LiquidBlockContainer owns its host block. If it rejects the
            // update, never replace that host with a native LiquidBlock.
            return;
        }

        if (state.getType().isSame(Fluids.WATER)
                && WaterloggedBlockRegistry.canWaterlog(host.getBlock())
                && host.getMaterial() != Material.WATER
                && host.getMaterial() != Material.LAVA) {
            storeWaterlogged(blockPos, host, state);
            return;
        }

        world.setBlockState(blockPos, toLegacyState(state), 2);
        FluidShapeCalculator.invalidate(world, blockPos);
    }

    @Override
    public void removeFluid(FluidPos pos) {
        if (!isLoaded(pos)) {
            return;
        }

        BlockPos blockPos = toBlockPos(pos);
        IBlockState host = world.getBlockState(blockPos);
        if (world.isRemote) {
            return;
        }

        if (host.getBlock() instanceof IFluidContainerAdapter) {
            IFluidContainerAdapter container =
                    (IFluidContainerAdapter) host.getBlock();
            if (container.drainFluid(world, blockPos, host)) {
                FluidTickScheduler.cancel(world, blockPos);
                FluidNetwork.removeState(world, blockPos);
                FluidShapeCalculator.invalidate(world, blockPos);
                world.notifyNeighborsOfStateChange(blockPos, host.getBlock(), false);
                return;
            }
        }

        ChunkFluidData data = ChunkFluidData.get(world);
        boolean removedSidecar = data != null && data.remove(blockPos);
        if (removedSidecar) {
            FluidNetwork.removeState(world, blockPos);
        }

        if (host.getBlock() instanceof BlockLiquid) {
            world.setBlockToAir(blockPos);
        } else if (host.getBlock() instanceof IFluidWaterloggable) {
            IFluidWaterloggable container = (IFluidWaterloggable) host.getBlock();
            if (container.isWaterlogged(host)) {
                IBlockState dry = container.withWaterlogged(host, false);
                if (dry != null) {
                    world.setBlockState(blockPos, dry, 3);
                }
            }
        }
        FluidShapeCalculator.invalidate(world, blockPos);
        world.notifyNeighborsOfStateChange(blockPos, host.getBlock(), false);
    }

    @Override
    public void spreadFluidTo(FluidPos target, FluidState incoming,
                              FluidDirection direction) {
        if (!isLoaded(target) || incoming == null || incoming.isEmpty()) {
            return;
        }

        BlockPos blockPos = toBlockPos(target);
        IBlockState host = world.getBlockState(blockPos);
        Material incomingMaterial = toMaterial(incoming.getType());

        // LiquidBlockContainer equivalent. Existing hosted fluids are
        // updated through setContainedFluidState; empty containers receive a
        // new fluid through placeFluid. The adapter retains ownership of host.
        if (host.getBlock() instanceof IFluidContainerAdapter) {
            IFluidContainerAdapter container =
                    (IFluidContainerAdapter) host.getBlock();
            FluidState existing = getFluidState(target);
            boolean changed;
            if (existing != null && !existing.isEmpty()) {
                changed = container.setContainedFluidState(
                        world, blockPos, host, incoming);
            } else if (container.canPlaceFluid(
                    world, blockPos, host, incoming.getType())) {
                changed = container.placeFluid(world, blockPos, host, incoming);
            } else {
                changed = false;
            }
            if (changed) {
                FluidNetwork.syncState(world, blockPos, toBridge(incoming));
                FluidShapeCalculator.invalidate(world, blockPos);
                scheduleFluidTick(target, incoming.getType(),
                        incoming.getType().getTickDelay(this));
            }
            return;
        }

        if (incomingMaterial == Material.WATER
                && host.getMaterial() == Material.LAVA
                && host.getBlock() instanceof BlockLiquid) {
            com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler
                    .reactWaterIntoLava(world, blockPos, host);
            return;
        }

        if (incomingMaterial == Material.LAVA
                && direction == FluidDirection.DOWN) {
            FluidState targetFluid = getFluidState(target);
            if (targetFluid != null && !targetFluid.isEmpty()
                    && targetFluid.getType().isSame(Fluids.WATER)) {
                // LavaFluid#spreadTo checks the destination FluidState, not
                // the host Material. Waterlogged containers fizz but retain
                // their host block; native LiquidBlocks become stone.
                com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler
                        .reactDownward(world, blockPos, host);
                return;
            }
        }

        if (incomingMaterial == Material.WATER
                && host.getMaterial() != Material.WATER
                && WaterloggedBlockRegistry.canWaterlog(host.getBlock())) {
            storeWaterlogged(blockPos, host, incoming);
            return;
        }

        if (ForgeFluidCompatibility.isForgeFluidBlock(host)) {
            return;
        }

        if (host.getMaterial() != Material.AIR
                && host.getMaterial() != Material.WATER
                && host.getMaterial() != Material.LAVA) {
            if (incomingMaterial == Material.LAVA) {
                // LavaFluid#beforeDestroyingBlock emits fizz but does not
                // drop the replaced block in 1.18.2.
                world.playEvent(1501, blockPos, 0);
            } else {
                // WaterFluid#beforeDestroyingBlock delegates to dropResources,
                // including a block entity's inventory. destroyBlock is the
                // 1.12.2 world-level equivalent; dropBlockAsItem alone omits it.
                world.destroyBlock(blockPos, true);
            }
        }

        world.setBlockState(blockPos, toLegacyState(incoming), 3);
        FluidShapeCalculator.invalidate(world, blockPos);
        if (incomingMaterial == Material.LAVA) {
            com.dima16263690d.bleckshlng.fluid.engine.FluidMixingHandler
                    .reactAt(world, blockPos, world.getBlockState(blockPos));
        }

        // 1.18.2 schedules every successfully placed fluid state itself.
        // In 1.12.2 the adapter owns the scheduled update for native blocks.
        if (!getFluidState(target).isEmpty()) {
            scheduleFluidTick(target, incoming.getType(),
                    incoming.getType().getTickDelay(this));
        }
    }

    @Override
    public void scheduleFluidTick(FluidPos pos, Fluid fluid, int delay) {
        if (!isLoaded(pos) || fluid == null || world.isRemote) {
            return;
        }

        BlockPos blockPos = toBlockPos(pos);
        IBlockState host = world.getBlockState(blockPos);
        int safeDelay = Math.max(1, delay);

        // Native water/lava blocks keep their registry IDs and metadata for
        // old-world compatibility. They are only scheduler handles: their
        // updateTick methods are transformed to call ModernFluidEngine.
        if (host.getBlock() == Blocks.WATER || host.getBlock() == Blocks.LAVA) {
            FluidTickScheduler.schedule(world, blockPos, safeDelay);
            return;
        }
        if (host.getBlock() instanceof BlockLiquid) {
            world.scheduleUpdate(blockPos, host.getBlock(), safeDelay);
            return;
        }

        // A fluid inside a container has no native LiquidBlock callback.
        // Persist its tick through the sidecar scheduler just like legacy
        // waterlogged hosts, but query the container's actual FluidState.
        ChunkFluidData data = ChunkFluidData.get(world);
        boolean hasContainedFluid = data != null && data.getWater(blockPos) != null;
        if (!hasContainedFluid && host.getBlock() instanceof IFluidContainerAdapter) {
            FluidState contained = ((IFluidContainerAdapter) host.getBlock())
                    .getContainedFluidState(world, blockPos, host);
            hasContainedFluid = contained != null && !contained.isEmpty();
        }
        if (hasContainedFluid) {
            FluidTickScheduler.schedule(world, blockPos, safeDelay);
        }
    }

    @Override
    public void notifyFluidNeighbors(FluidPos pos, Fluid fluid) {
        if (!isLoaded(pos)) {
            return;
        }
        world.notifyNeighborsOfStateChange(
                toBlockPos(pos), flowingBlock(fluid), false);
    }

    @Override
    public boolean isUltraWarm() {
        return world.provider.doesWaterVaporize();
    }

    @Override
    public boolean isFireTickEnabled() {
        return world.getGameRules().getBoolean("doFireTick");
    }

    @Override
    public boolean hasFlammableNeighbor(FluidPos pos) {
        if (pos == null) {
            return false;
        }
        for (FluidDirection direction : FluidDirection.values()) {
            FluidPos neighbor = pos.offset(direction);
            if (isFlammable(neighbor)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isFlammable(FluidPos pos) {
        if (!isLoaded(pos)) {
            return false;
        }
        BlockPos blockPos = toBlockPos(pos);
        IBlockState state = world.getBlockState(blockPos);
        // LavaFluid#isFlammable in 1.18.2 queries Material.isFlammable(),
        // not Block#isFlammable(face), so keep the same material-level rule.
        return state.getMaterial().getCanBurn();
    }

    @Override
    public void setFire(FluidPos pos) {
        if (isLoaded(pos) && world.isAirBlock(toBlockPos(pos))) {
            world.setBlockState(toBlockPos(pos), Blocks.FIRE.getDefaultState(), 3);
        }
    }

    @Override
    public Random getRandom() {
        return world.rand;
    }

    @Override
    public void playSound(FluidSound sound, double x, double y, double z,
                          float volume, float pitch) {
        if (sound == null) {
            return;
        }
        net.minecraft.util.SoundEvent event;
        switch (sound) {
            case WATER_AMBIENT:
                event = SoundEvents.BLOCK_WATER_AMBIENT;
                break;
            case LAVA_AMBIENT:
                event = SoundEvents.BLOCK_LAVA_AMBIENT;
                break;
            case LAVA_POP:
                event = SoundEvents.BLOCK_LAVA_POP;
                break;
            case FLUID_FIZZ:
                event = SoundEvents.BLOCK_LAVA_EXTINGUISH;
                break;
            case BUCKET_FILL_WATER:
                event = SoundEvents.ITEM_BUCKET_FILL;
                break;
            case BUCKET_FILL_LAVA:
                event = SoundEvents.ITEM_BUCKET_FILL_LAVA;
                break;
            default:
                return;
        }

        if (world.isRemote) {
            world.playSound(x, y, z, event, SoundCategory.BLOCKS,
                    volume, pitch, false);
        } else {
            BlockPos soundPos = new BlockPos(
                    net.minecraft.util.math.MathHelper.floor(x),
                    net.minecraft.util.math.MathHelper.floor(y),
                    net.minecraft.util.math.MathHelper.floor(z));
            world.playSound((net.minecraft.entity.player.EntityPlayer) null,
                    soundPos, event, SoundCategory.BLOCKS, volume, pitch);
        }
    }

    @Override
    public void spawnParticle(FluidParticle particle, double x, double y, double z,
                              double velocityX, double velocityY, double velocityZ) {
        if (!world.isRemote || particle == null) {
            return;
        }
        EnumParticleTypes type;
        switch (particle) {
            case UNDERWATER:
                type = EnumParticleTypes.SUSPENDED;
                break;
            case LAVA:
                type = EnumParticleTypes.LAVA;
                break;
            case DRIPPING_WATER:
                type = EnumParticleTypes.DRIP_WATER;
                break;
            case DRIPPING_LAVA:
                type = EnumParticleTypes.DRIP_LAVA;
                break;
            default:
                return;
        }
        world.spawnParticle(type, x, y, z, velocityX, velocityY, velocityZ);
    }

    @Override
    public void levelEvent(int eventId, FluidPos pos, int data) {
        if (isLoaded(pos)) {
            world.playEvent(eventId, toBlockPos(pos), data);
        }
    }

    private void storeWaterlogged(BlockPos pos, IBlockState host,
                                  FluidState fluid) {
        if (world.isRemote) {
            return;
        }

        if (host.getBlock() instanceof IFluidWaterloggable) {
            IFluidWaterloggable container = (IFluidWaterloggable) host.getBlock();
            if (!container.isWaterlogged(host)) {
                IBlockState wet = container.withWaterlogged(host, true);
                if (wet != null && !wet.equals(host)) {
                    world.setBlockState(pos, wet, 3);
                }
            }
        }

        // Legacy vanilla waterloggable blocks model SimpleWaterloggedBlock:
        // once water enters the host, its FluidState is always a source.
        FluidStateBridge stored = FluidStateBridge.source(
                FluidStateBridge.FluidKind.WATER);
        ChunkFluidData data = ChunkFluidData.get(world);
        if (data != null) {
            if (data.putWater(pos, stored)) {
                FluidNetwork.syncState(world, pos, stored);
                FluidShapeCalculator.invalidate(world, pos);
                world.notifyNeighborsOfStateChange(pos, host.getBlock(), false);
            }
            FluidTickScheduler.schedule(world, pos,
                    fluid.getType().getTickDelay(this));
        }
    }

    private static IBlockState toLegacyState(FluidState state) {
        boolean water = state.getType().isSame(Fluids.WATER);
        int metadata = FluidLevelMapper.toMetadata(
                state.getAmount(), state.isFalling(), state.isSource());
        BlockLiquid block;
        if (water) {
            block = state.isSource()
                    ? (BlockLiquid) Blocks.WATER
                    : (BlockLiquid) Blocks.FLOWING_WATER;
        } else {
            block = state.isSource()
                    ? (BlockLiquid) Blocks.LAVA
                    : (BlockLiquid) Blocks.FLOWING_LAVA;
        }
        return block.getDefaultState().withProperty(
                BlockLiquid.LEVEL, Integer.valueOf(metadata));
    }

    private static Block flowingBlock(Fluid fluid) {
        if (fluid != null && fluid.isSame(Fluids.WATER)) {
            return Blocks.FLOWING_WATER;
        }
        return Blocks.FLOWING_LAVA;
    }

    private static FluidStateBridge toBridge(FluidState state) {
        FluidStateBridge.FluidKind kind = state.getType().isSame(Fluids.WATER)
                ? FluidStateBridge.FluidKind.WATER
                : FluidStateBridge.FluidKind.LAVA;
        return state.isSource()
                ? FluidStateBridge.source(kind)
                : FluidStateBridge.flowing(kind, state.getAmount(), state.isFalling());
    }

    private static Material toMaterial(Fluid fluid) {
        return fluid != null && fluid.isSame(Fluids.WATER)
                ? Material.WATER : Material.LAVA;
    }

    private static BlockPos toBlockPos(FluidPos pos) {
        return new BlockPos(pos.getX(), pos.getY(), pos.getZ());
    }

    private static EnumFacing toFacing(FluidDirection direction) {
        switch (direction) {
            case DOWN: return EnumFacing.DOWN;
            case UP: return EnumFacing.UP;
            case NORTH: return EnumFacing.NORTH;
            case SOUTH: return EnumFacing.SOUTH;
            case WEST: return EnumFacing.WEST;
            case EAST: return EnumFacing.EAST;
            default: throw new IllegalArgumentException("Unknown direction: " + direction);
        }
    }
}
