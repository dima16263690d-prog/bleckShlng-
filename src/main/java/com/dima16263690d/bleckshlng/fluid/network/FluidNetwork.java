package com.dima16263690d.bleckshlng.fluid.network;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.block.state.IBlockState;

import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData;

/** Network transport for waterlogged states; world changes remain server-owned. */
public final class FluidNetwork {
    private static final String CHANNEL_NAME = "bleckfluid";
    private static SimpleNetworkWrapper channel;
    private static boolean initialized;

    private FluidNetwork() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        channel = NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL_NAME);
        channel.registerMessage(FluidStateSyncMessage.Handler.class,
                FluidStateSyncMessage.class, 0, Side.CLIENT);
        initialized = true;
    }

    public static void syncState(World world, BlockPos pos, FluidStateBridge state) {
        send(world, pos, state, false);
    }

    public static void removeState(World world, BlockPos pos) {
        send(world, pos, null, true);
    }

    private static FluidStateBridge toBridge(FluidState state) {
        if (state == null || state.isEmpty()) {
            return null;
        }
        if (state.getType().isSame(
                com.dima16263690d.bleckshlng.fluid.core.Fluids.WATER)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.WATER)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.WATER,
                            state.getAmount(), state.isFalling());
        }
        if (state.getType().isSame(
                com.dima16263690d.bleckshlng.fluid.core.Fluids.LAVA)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.LAVA)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.LAVA,
                            state.getAmount(), state.isFalling());
        }
        return null;
    }

    private static void send(World world, BlockPos pos,
                             FluidStateBridge state, boolean removed) {
        if (channel == null || world == null || world.isRemote || pos == null) {
            return;
        }

        FluidStateSyncMessage message = new FluidStateSyncMessage(
                world.provider.getDimension(), pos.toLong(), state, removed);
        NetworkRegistry.TargetPoint target = new NetworkRegistry.TargetPoint(
                world.provider.getDimension(), pos.getX() + 0.5D,
                pos.getY() + 0.5D, pos.getZ() + 0.5D, 128.0D);
        channel.sendToAllAround(message, target);
    }

    public static void syncChunkToPlayer(World world, Chunk chunk, EntityPlayerMP player) {
        if (world == null || chunk == null || player == null || world.isRemote || channel == null) {
            return;
        }
        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null) {
            return;
        }

        for (BlockPos pos : data.getPositionsInChunk(chunk.x, chunk.z)) {
            FluidStateBridge state = data.getFluid(pos);
            if (state != null) {
                IBlockState host = chunk.getBlockState(pos);
                if (!(host.getBlock() instanceof IFluidContainerAdapter)
                        && WaterloggedBlockRegistry.canWaterlog(host.getBlock())) {
                    // Normalize older saves before sending: vanilla-style
                    // WATERLOGGED states are sources in 1.18.2.
                    state = FluidStateMapper.normalizeLegacyWaterloggedFluid(
                            host, state);
                }
                if (state != null) {
                    channel.sendTo(new FluidStateSyncMessage(
                            world.provider.getDimension(), pos.toLong(), state, false), player);
                }
            }
        }

        // Generic LiquidBlockContainer adapters keep their state in the host
        // block/block entity rather than ChunkFluidData. Replicate those fluid
        // states when a player begins tracking the chunk.
        for (ExtendedBlockStorage section : chunk.getBlockStorageArray()) {
            if (section == null) {
                continue;
            }
            int baseY = section.getYLocation();
            for (int localX = 0; localX < 16; localX++) {
                for (int localY = 0; localY < 16; localY++) {
                    for (int localZ = 0; localZ < 16; localZ++) {
                        BlockPos pos = new BlockPos(
                                (chunk.x << 4) + localX,
                                baseY + localY,
                                (chunk.z << 4) + localZ);
                        if (data.getFluid(pos) != null) {
                            continue;
                        }
                        IBlockState host = chunk.getBlockState(pos);
                        if (!(host.getBlock() instanceof IFluidContainerAdapter)) {
                            continue;
                        }
                        FluidState fluid = ((IFluidContainerAdapter) host.getBlock())
                                .getContainedFluidState(world, pos, host);
                        FluidStateBridge state = toBridge(fluid);
                        if (state != null) {
                            channel.sendTo(new FluidStateSyncMessage(
                                    world.provider.getDimension(), pos.toLong(),
                                    state, false), player);
                        }
                    }
                }
            }
        }
    }
}
