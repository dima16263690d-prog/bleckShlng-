package com.dima16263690d.bleckshlng.fluid.waterlogging;

import net.minecraft.block.state.IBlockState;
import net.minecraft.block.material.Material;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;

/**
 * Applies the 1.18.2 placement rule to legacy 1.12.2 blocks.
 *
 * The replaced state must come from Forge's BlockSnapshot: PlaceEvent is
 * posted after ItemBlock has changed the world state, so reading the world
 * at this position can no longer see the water that was replaced.
 */
@Mod.EventBusSubscriber(modid = BleckShlng.MODID)
public final class WaterlogPlacementHandler {
    private WaterlogPlacementHandler() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.PlaceEvent event) {
        if (event == null) {
            return;
        }

        World world = event.getWorld();
        BlockPos pos = event.getPos();
        if (world == null || world.isRemote || pos == null
                || !world.isBlockLoaded(pos)) {
            return;
        }

        BlockSnapshot snapshot = event.getBlockSnapshot();
        if (snapshot == null) {
            return;
        }

        IBlockState replacedState = snapshot.getReplacedBlock();
        IBlockState placedState = world.getBlockState(pos);
        if (replacedState == null || placedState == null) {
            return;
        }

        boolean replacedWater = replacedState.getMaterial() == Material.WATER;
        if (!replacedWater
                && replacedState.getBlock() instanceof IFluidContainerAdapter) {
            com.dima16263690d.bleckshlng.fluid.core.FluidState contained =
                    ((IFluidContainerAdapter) replacedState.getBlock())
                            .getContainedFluidState(world, pos, replacedState);
            replacedWater = contained != null && !contained.isEmpty()
                    && contained.getType() != null
                    && contained.getType().isSame(Fluids.WATER);
        }

        boolean replacedWaterloggedHost =
                WaterloggedBlockRegistry.canWaterlog(replacedState.getBlock())
                || replacedState.getMaterial() == Material.AIR;
        ChunkFluidData data = replacedWaterloggedHost
                ? ChunkFluidData.getIfPresent(world) : null;
        com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge previous =
                data == null ? null : data.getFluid(pos);
        if (!replacedWater && replacedWaterloggedHost && previous != null) {
            replacedWater = previous.getKind()
                    == com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge.FluidKind.WATER;
        }

        if (WaterloggedBlockRegistry.canWaterlog(placedState.getBlock())
                && replacedWater) {
            // 1.18.2 SlabBlock reads the fluid state at the placement position.
            // SimpleWaterloggedBlock then exposes that water as a source,
            // even when the replaced cell held a flowing water state.
            WaterloggedFluidHandler.tryWaterlog(world, pos, placedState, 0);
        } else {
            // Replacing a waterlogged single slab with a double slab (or any
            // other non-waterloggable host) consumes the contained water,
            // exactly like replacing its 1.18.2 BlockState.
            WaterloggedFluidHandler.discardStoredFluid(world, pos);
        }
    }
}
