package com.dima16263690d.bleckshlng.fluid.interaction;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.PotionUtils;
import net.minecraft.init.PotionTypes;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.geometry.WaterloggedBlockRegistry;
import com.dima16263690d.bleckshlng.fluid.api.FluidAPI;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;
import com.dima16263690d.bleckshlng.fluid.core.Fluid;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.compatibility.IFluidContainerAdapter;
import com.dima16263690d.bleckshlng.fluid.compatibility.Minecraft112FluidWorldAdapter;
import com.dima16263690d.bleckshlng.fluid.core.FluidPos;
import com.dima16263690d.bleckshlng.fluid.waterlogging.FluidTickScheduler;
import com.dima16263690d.bleckshlng.fluid.network.FluidNetwork;
import com.dima16263690d.bleckshlng.fluid.geometry.FluidShapeCalculator;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateBridge;
import com.dima16263690d.bleckshlng.fluid.state.FluidStateMapper;
import com.dima16263690d.bleckshlng.fluid.waterlogging.ChunkFluidData;
import com.dima16263690d.bleckshlng.fluid.waterlogging.WaterloggedFluidHandler;

/**
 * Bucket / bottle interaction with waterlogged hosts.
 *
 * Empty-bucket fill MUST use {@link FillBucketEvent}: ItemBucket does a liquid
 * raytrace and never treats a waterlogged slab as BlockLiquid, so RightClickBlock
 * alone is not enough for pickup.
 */
@Mod.EventBusSubscriber(modid = BleckShlng.MODID)
public final class FluidBucketHandler {
    private FluidBucketHandler() {
    }

    /**
     * Primary empty-bucket path (Forge ItemBucket).
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onFillBucket(FillBucketEvent event) {
        World world = event.getWorld();
        if (world == null || event.getEmptyBucket().isEmpty()) {
            return;
        }
        if (event.getEmptyBucket().getItem() != Items.BUCKET) {
            return;
        }

        RayTraceResult target = event.getTarget();
        if (target == null || target.typeOfHit != RayTraceResult.Type.BLOCK) {
            return;
        }

        BlockPos pos = target.getBlockPos();
        if (!world.isBlockLoaded(pos)) {
            return;
        }

        BlockPos pickPos = findWaterlogSourcePos(world, pos, target.sideHit);
        if (pickPos != null) {
            // Client: allow the action so server applies it.
            if (world.isRemote) {
                event.setResult(Event.Result.ALLOW);
                event.setFilledBucket(new ItemStack(Items.WATER_BUCKET));
                return;
            }

            IBlockState pickState = world.getBlockState(pickPos);
            if (!WaterloggedFluidHandler.pickupWater(world, pickPos, pickState)) {
                return;
            }

            FluidAPI.playPickupSound(world, pickPos, Fluids.WATER);
            event.setFilledBucket(new ItemStack(Items.WATER_BUCKET));
            event.setResult(Event.Result.ALLOW);
            return;
        }

        // Generic LiquidBlockContainer adapters can expose either water or
        // lava. Only source states are bucket-pickable, matching LiquidBlock.
        BlockPos containerPos = findContainerFluidPos(world, pos, target.sideHit);
        if (containerPos == null) {
            return;
        }
        FluidState contained = FluidAPI.getFluidState(world, containerPos);
        if (contained.isEmpty() || !contained.isSource()) {
            return;
        }
        ItemStack filled = bucketFor(contained.getType());
        if (filled.isEmpty()) {
            return;
        }

        if (world.isRemote) {
            event.setResult(Event.Result.ALLOW);
            event.setFilledBucket(filled);
            return;
        }

        IBlockState host = world.getBlockState(containerPos);
        if (!(host.getBlock() instanceof IFluidContainerAdapter)
                || !((IFluidContainerAdapter) host.getBlock())
                .drainFluid(world, containerPos, host)) {
            return;
        }

        FluidNetwork.removeState(world, containerPos);
        FluidShapeCalculator.invalidate(world, containerPos);
        world.notifyNeighborsOfStateChange(containerPos, host.getBlock(), false);
        FluidAPI.playPickupSound(world, containerPos,
                contained.getType());
        event.setFilledBucket(filled);
        event.setResult(Event.Result.ALLOW);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        EntityPlayer player = event.getEntityPlayer();
        World world = event.getWorld();
        if (player == null || world == null) {
            return;
        }

        EnumHand hand = event.getHand();
        ItemStack held = player.getHeldItem(hand);
        if (held.isEmpty()) {
            return;
        }

        BlockPos pos = event.getPos();
        if (!world.isBlockLoaded(pos)) {
            return;
        }

        IBlockState clickedState = world.getBlockState(pos);

        if (world.isRemote) {
            handleClientPredict(event, held, world, pos, clickedState);
            return;
        }

        // Place waterlog with water bucket
        if (held.getItem() == Items.WATER_BUCKET) {
            if (tryWaterlogAt(world, pos, clickedState, player, hand, held, event)) {
                return;
            }
            if (event.getFace() != null) {
                BlockPos placePos = pos.offset(event.getFace());
                if (world.isBlockLoaded(placePos)) {
                    IBlockState placeState = world.getBlockState(placePos);
                    if (tryWaterlogAt(world, placePos, placeState, player, hand, held, event)) {
                        return;
                    }
                }
            }
        }

        Fluid bucketFluid = fluidForBucket(held);
        if (bucketFluid != null) {
            if (tryPlaceIntoContainer(world, pos, bucketFluid, player, hand, held, event)) {
                return;
            }
            if (event.getFace() != null) {
                BlockPos placePos = pos.offset(event.getFace());
                if (world.isBlockLoaded(placePos)
                        && tryPlaceIntoContainer(world, placePos, bucketFluid,
                                player, hand, held, event)) {
                    return;
                }
            }
        }

        if (FluidUtil.interactWithFluidHandler(player, hand, world, pos, event.getFace())) {
            event.setCanceled(true);
            return;
        }

        if (held.getItem() == Items.BUCKET) {
            BlockPos containerPos = findContainerFluidPos(world, pos, event.getFace());
            if (containerPos != null) {
                FluidState contained = FluidAPI.getFluidState(world, containerPos);
                IBlockState host = world.getBlockState(containerPos);
                if (!contained.isEmpty() && contained.isSource()
                        && host.getBlock() instanceof IFluidContainerAdapter
                        && ((IFluidContainerAdapter) host.getBlock())
                        .drainFluid(world, containerPos, host)) {
                    ItemStack filled = bucketFor(contained.getType());
                    if (!filled.isEmpty()) {
                        FluidNetwork.removeState(world, containerPos);
                        FluidShapeCalculator.invalidate(world, containerPos);
                        world.notifyNeighborsOfStateChange(
                                containerPos, host.getBlock(), false);
                        FluidAPI.playPickupSound(world, containerPos, contained.getType());
                        replaceEmptyBucket(player, hand, held, filled);
                        event.setCanceled(true);
                        event.setCancellationResult(
                                net.minecraft.util.EnumActionResult.SUCCESS);
                        return;
                    }
                }
            }
        }

        if (held.getItem() == Items.GLASS_BOTTLE) {
            BlockPos samplePos = findWaterlogSourcePos(world, pos, event.getFace());
            if (samplePos != null) {
                ItemStack waterBottle = PotionUtils.addPotionToItemStack(
                        new ItemStack(Items.POTIONITEM), PotionTypes.WATER);
                if (player.capabilities.isCreativeMode) {
                    if (!player.inventory.addItemStackToInventory(waterBottle)) {
                        player.dropItem(waterBottle, false);
                    }
                } else if (held.getCount() <= 1) {
                    player.setHeldItem(hand, waterBottle);
                } else {
                    held.shrink(1);
                    if (!player.inventory.addItemStackToInventory(waterBottle)) {
                        player.dropItem(waterBottle, false);
                    }
                }
                world.playSound(null, samplePos, SoundEvents.ITEM_BOTTLE_FILL,
                        SoundCategory.BLOCKS, 1.0F, 1.0F);
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
                return;
            }
        }

        FluidStack contained = FluidUtil.getFluidContained(held);
        if (contained != null && contained.amount > 0) {
            BlockPos placeTarget = clickedState.getBlock().isReplaceable(world, pos)
                    ? pos : pos.offset(event.getFace());
            if (world.isBlockLoaded(placeTarget)) {
                FluidActionResult placed = FluidUtil.tryPlaceFluid(
                        player, world, placeTarget, held, contained);
                if (placed.isSuccess()) {
                    replaceFilledBucket(player, hand, held, placed.getResult());
                    event.setCanceled(true);
                    return;
                }
            }
        }

        // Backup empty-bucket path if FillBucketEvent did not run
        if (held.getItem() == Items.BUCKET) {
            BlockPos pickPos = findWaterlogSourcePos(world, pos, event.getFace());
            if (pickPos != null) {
                IBlockState pickState = world.getBlockState(pickPos);
                if (WaterloggedFluidHandler.pickupWater(world, pickPos, pickState)) {
                    FluidAPI.playPickupSound(world, pickPos, Fluids.WATER);
                    replaceEmptyBucket(player, hand, held, new ItemStack(Items.WATER_BUCKET));
                    event.setCanceled(true);
                    event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
                }
            }
        }
    }

    private static void handleClientPredict(PlayerInteractEvent.RightClickBlock event,
                                            ItemStack held, World world, BlockPos pos,
                                            IBlockState clickedState) {
        if (held.getItem() == Items.WATER_BUCKET) {
            boolean host = WaterloggedBlockRegistry.canWaterlog(clickedState.getBlock())
                    && !hasWaterlog(world, pos);
            boolean alongFace = false;
            if (event.getFace() != null) {
                BlockPos placePos = pos.offset(event.getFace());
                if (world.isBlockLoaded(placePos)) {
                    alongFace = WaterloggedBlockRegistry.canWaterlog(
                            world.getBlockState(placePos).getBlock())
                            && !hasWaterlog(world, placePos);
                }
            }
            if (host || alongFace) {
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
            }
        } else if (held.getItem() == Items.BUCKET || held.getItem() == Items.GLASS_BOTTLE) {
            if (findWaterlogSourcePos(world, pos, event.getFace()) != null) {
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
                return;
            }
            BlockPos containerPos = findContainerFluidPos(world, pos, event.getFace());
            if (containerPos != null) {
                FluidState contained = FluidAPI.getFluidState(world, containerPos);
                ItemStack filled = contained.isEmpty() || !contained.isSource()
                        ? ItemStack.EMPTY : bucketFor(contained.getType());
                if (!filled.isEmpty() && held.getItem() == Items.BUCKET) {
                    event.setCanceled(true);
                    event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
                }
            }
        }

        Fluid incoming = fluidForBucket(held);
        if (incoming != null) {
            if (canPlaceIntoContainer(world, pos, incoming)) {
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
                return;
            }
            if (event.getFace() != null
                    && canPlaceIntoContainer(world, pos.offset(event.getFace()), incoming)) {
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
            }
        }
    }

    private static boolean tryWaterlogAt(World world, BlockPos pos, IBlockState state,
                                         EntityPlayer player, EnumHand hand,
                                         ItemStack held,
                                         PlayerInteractEvent.RightClickBlock event) {
        if (state == null || !WaterloggedBlockRegistry.canWaterlog(state.getBlock())) {
            return false;
        }
        if (hasWaterlog(world, pos)) {
            return false;
        }

        // Match ItemBucket.tryPlaceContainedLiquid in Forge 1.12.2:
        // water vaporizes in ultra-warm dimensions instead of being stored
        // inside a waterloggable host.
        if (world.provider.doesWaterVaporize()) {
            world.playSound(player, pos, SoundEvents.BLOCK_FIRE_EXTINGUISH,
                    SoundCategory.BLOCKS, 0.5F,
                    2.6F + (world.rand.nextFloat() - world.rand.nextFloat()) * 0.8F);
            for (int i = 0; i < 8; i++) {
                world.spawnParticle(EnumParticleTypes.SMOKE_LARGE,
                        pos.getX() + world.rand.nextDouble(),
                        pos.getY() + world.rand.nextDouble(),
                        pos.getZ() + world.rand.nextDouble(),
                        0.0D, 0.0D, 0.0D);
            }
            replaceFilledBucket(player, hand, held, new ItemStack(Items.BUCKET));
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
            return true;
        }

        if (!WaterloggedFluidHandler.tryWaterlog(world, pos, state, 0)) {
            return false;
        }
        world.playSound(null, pos, SoundEvents.ITEM_BUCKET_EMPTY,
                SoundCategory.BLOCKS, 1.0F, 1.0F);
        replaceFilledBucket(player, hand, held, new ItemStack(Items.BUCKET));
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
        return true;
    }

    private static FluidStateBridge toBridge(FluidState state) {
        if (state == null || state.isEmpty()) {
            return null;
        }
        if (state.getType().isSame(Fluids.WATER)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.WATER)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.WATER,
                            state.getAmount(), state.isFalling());
        }
        if (state.getType().isSame(Fluids.LAVA)) {
            return state.isSource()
                    ? FluidStateBridge.source(FluidStateBridge.FluidKind.LAVA)
                    : FluidStateBridge.flowing(FluidStateBridge.FluidKind.LAVA,
                            state.getAmount(), state.isFalling());
        }
        return null;
    }

    private static Fluid fluidForBucket(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (stack.getItem() == Items.WATER_BUCKET) {
            return Fluids.WATER;
        }
        if (stack.getItem() == Items.LAVA_BUCKET) {
            return Fluids.LAVA;
        }
        return null;
    }

    private static ItemStack bucketFor(Fluid fluid) {
        if (fluid == null) {
            return ItemStack.EMPTY;
        }
        if (fluid.isSame(Fluids.WATER)) {
            return new ItemStack(Items.WATER_BUCKET);
        }
        if (fluid.isSame(Fluids.LAVA)) {
            return new ItemStack(Items.LAVA_BUCKET);
        }
        return ItemStack.EMPTY;
    }

    private static boolean canPlaceIntoContainer(World world, BlockPos pos,
                                                 Fluid incoming) {
        if (world == null || pos == null || incoming == null
                || !world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState host = world.getBlockState(pos);
        if (!(host.getBlock() instanceof IFluidContainerAdapter)
                || host.getBlock() instanceof com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable) {
            return false;
        }
        return ((IFluidContainerAdapter) host.getBlock())
                .canPlaceFluid(world, pos, host, incoming);
    }

    private static boolean tryPlaceIntoContainer(World world, BlockPos pos,
                                                 Fluid incoming, EntityPlayer player,
                                                 EnumHand hand, ItemStack held,
                                                 PlayerInteractEvent.RightClickBlock event) {
        if (!canPlaceIntoContainer(world, pos, incoming)) {
            return false;
        }
        IBlockState host = world.getBlockState(pos);
        IFluidContainerAdapter container =
                (IFluidContainerAdapter) host.getBlock();
        FluidState placed = incoming.isSame(Fluids.WATER)
                ? Fluids.waterSource() : Fluids.lavaSource();
        if (!container.placeFluid(world, pos, host, placed)) {
            return false;
        }
        FluidNetwork.syncState(world, pos, toBridge(placed));
        FluidShapeCalculator.invalidate(world, pos);
        world.notifyNeighborsOfStateChange(pos, host.getBlock(), false);
        // Bucket placement must enqueue the first modern fluid tick even for
        // adapters whose own placeFluid implementation only changes blockstate.
        FluidTickScheduler.schedule(world, pos,
                Math.max(1, incoming.getTickDelay(
                        new Minecraft112FluidWorldAdapter(world))));

        world.playSound(null, pos,
                incoming.isSame(Fluids.WATER)
                        ? SoundEvents.ITEM_BUCKET_EMPTY
                        : SoundEvents.ITEM_BUCKET_EMPTY_LAVA,
                SoundCategory.BLOCKS, 1.0F, 1.0F);
        replaceFilledBucket(player, hand, held, new ItemStack(Items.BUCKET));
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.util.EnumActionResult.SUCCESS);
        return true;
    }

    private static BlockPos findContainerFluidPos(World world, BlockPos pos,
                                                   EnumFacing face) {
        if (isContainerFluidSource(world, pos)) {
            return pos;
        }
        if (face != null) {
            BlockPos other = pos.offset(face);
            if (world.isBlockLoaded(other) && isContainerFluidSource(world, other)) {
                return other;
            }
        }
        for (EnumFacing direction : EnumFacing.VALUES) {
            BlockPos neighbor = pos.offset(direction);
            if (world.isBlockLoaded(neighbor)
                    && isContainerFluidSource(world, neighbor)) {
                return neighbor;
            }
        }
        return null;
    }

    private static boolean isContainerFluidSource(World world, BlockPos pos) {
        if (world == null || pos == null || !world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof IFluidContainerAdapter)
                || state.getBlock() instanceof com.dima16263690d.bleckshlng.fluid.waterlogging.IFluidWaterloggable) {
            return false;
        }
        FluidState fluid = FluidAPI.getFluidState(world, pos);
        return !fluid.isEmpty() && fluid.isSource()
                && bucketFor(fluid.getType()) != ItemStack.EMPTY;
    }

    private static BlockPos findWaterlogSourcePos(World world, BlockPos pos,
                                                  EnumFacing face) {
        if (isWaterlogSource(world, pos)) {
            return pos;
        }
        if (face != null) {
            BlockPos other = pos.offset(face);
            if (world.isBlockLoaded(other) && isWaterlogSource(world, other)) {
                return other;
            }
        }
        for (EnumFacing d : EnumFacing.VALUES) {
            BlockPos n = pos.offset(d);
            if (!world.isBlockLoaded(n)) {
                continue;
            }
            IBlockState st = world.getBlockState(n);
            if (st.getBlock() instanceof BlockLiquid) {
                continue;
            }
            if (isWaterlogSource(world, n)
                    && WaterloggedBlockRegistry.canWaterlog(st.getBlock())) {
                return n;
            }
        }
        return null;
    }

    private static boolean hasWaterlog(World world, BlockPos pos) {
        if (world.isRemote) {
            FluidStateBridge fluid = FluidStateMapper.fromWorld(
                    world, pos, world.getBlockState(pos));
            return fluid != null && fluid.getKind() == FluidStateBridge.FluidKind.WATER;
        }
        ChunkFluidData data = ChunkFluidData.get(world);
        return data != null && data.getWater(pos) != null;
    }

    private static boolean isWaterlogSource(World world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof BlockLiquid) {
            return false;
        }
        if (world.isRemote) {
            FluidStateBridge fluid = FluidStateMapper.fromWorld(world, pos, state);
            return fluid != null
                    && fluid.getKind() == FluidStateBridge.FluidKind.WATER
                    && fluid.isSource();
        }
        ChunkFluidData data = ChunkFluidData.get(world);
        if (data == null) {
            return false;
        }
        FluidStateBridge stored = data.getWater(pos);
        return stored != null
                && stored.getKind() == FluidStateBridge.FluidKind.WATER
                && stored.isSource();
    }

    private static void replaceFilledBucket(EntityPlayer player, EnumHand hand,
                                            ItemStack held, ItemStack emptyBucket) {
        if (player.capabilities.isCreativeMode) {
            return;
        }
        if (held.getCount() <= 1) {
            player.setHeldItem(hand, emptyBucket);
        } else {
            held.shrink(1);
            if (!player.inventory.addItemStackToInventory(emptyBucket)) {
                player.dropItem(emptyBucket, false);
            }
        }
    }

    private static void replaceEmptyBucket(EntityPlayer player, EnumHand hand,
                                           ItemStack held, ItemStack filledBucket) {
        if (player.capabilities.isCreativeMode) {
            return;
        }
        if (held.getCount() <= 1) {
            player.setHeldItem(hand, filledBucket);
        } else {
            held.shrink(1);
            if (!player.inventory.addItemStackToInventory(filledBucket)) {
                player.dropItem(filledBucket, false);
            }
        }
    }
}
