package com.dima16263690d.bleckshlng.fluid.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Integration-style test of FlowingFluid against the platform/container
 * contract used by Minecraft112FluidWorldAdapter.
 */
public class FluidContainerFlowIntegrationTest {
    @Test
    public void downwardWaterFlowWaterlogsHostAndSchedulesItsFirstTick() {
        TestFluidWorld world = new TestFluidWorld();
        FluidPos sourcePos = new FluidPos(4, 20, 4);
        FluidPos hostPos = sourcePos.below();

        world.fluid.put(sourcePos, Fluids.waterSource());
        world.hostBlocks.add(hostPos);
        world.waterloggable.add(hostPos);

        Fluids.WATER.tick(world, sourcePos, world.getFluidState(sourcePos));

        assertTrue("the original container block must remain",
                world.hostBlocks.contains(hostPos));
        FluidState stored = world.getFluidState(hostPos);
        assertFalse("the host must now contain water", stored.isEmpty());
        assertTrue("legacy WATERLOGGED semantics expose a full source", stored.isSource());
        assertEquals(5, world.scheduled.get(hostPos).intValue());
    }

    @Test
    public void downwardLavaContactReachesWaterloggedHostBeforeCanHoldRejectsLava() {
        TestFluidWorld world = new TestFluidWorld();
        FluidPos sourcePos = new FluidPos(8, 30, 8);
        FluidPos hostPos = sourcePos.below();
        world.fluid.put(sourcePos, Fluids.lavaSource());
        world.hostBlocks.add(hostPos);
        world.waterloggable.add(hostPos);
        world.contained.put(hostPos, FluidState.source(Fluids.WATER));

        Fluids.LAVA.tick(world, sourcePos, world.getFluidState(sourcePos));

        assertEquals("the downward water reaction must be reached", 1,
                world.downwardWaterReactions);
        assertTrue("the waterlogged host block must remain",
                world.hostBlocks.contains(hostPos));
        assertTrue("the stored water state remains with its host",
                world.getFluidState(hostPos).getType().isSame(Fluids.WATER));
    }

    private static final class TestFluidWorld implements FluidWorld {
        private final Map<FluidPos, FluidState> fluid = new HashMap<FluidPos, FluidState>();
        private final Map<FluidPos, FluidState> contained = new HashMap<FluidPos, FluidState>();
        private final Map<FluidPos, Integer> scheduled = new HashMap<FluidPos, Integer>();
        private final Set<FluidPos> solid = new HashSet<FluidPos>();
        private final Set<FluidPos> hostBlocks = new HashSet<FluidPos>();
        private final Set<FluidPos> waterloggable = new HashSet<FluidPos>();
        private final Random random = new Random(2L);
        private int downwardWaterReactions;

        @Override public boolean isLoaded(FluidPos pos) { return pos != null; }
        @Override public FluidState getFluidState(FluidPos pos) {
            FluidState stored = contained.get(pos);
            if (stored != null) return stored;
            FluidState state = fluid.get(pos);
            return state == null ? FluidState.EMPTY : state;
        }
        @Override public boolean blocksMotion(FluidPos pos) { return solid.contains(pos); }
        @Override public boolean isSolidMaterial(FluidPos pos) { return solid.contains(pos); }
        @Override public boolean isAir(FluidPos pos) {
            return !solid.contains(pos) && !hostBlocks.contains(pos) && getFluidState(pos).isEmpty();
        }
        @Override public boolean isSolidRender(FluidPos pos) { return solid.contains(pos); }
        @Override public boolean isIce(FluidPos pos) { return false; }
        @Override public boolean isFaceSturdy(FluidPos pos, FluidDirection face) {
            return solid.contains(pos);
        }
        @Override public boolean canPassThroughWall(FluidPos from, FluidDirection direction) {
            return true;
        }
        @Override public boolean canHoldFluid(FluidPos target, Fluid incoming) {
            if (solid.contains(target)) return false;
            if (waterloggable.contains(target)) {
                return incoming != null && incoming.isSame(Fluids.WATER)
                        && !contained.containsKey(target);
            }
            return true;
        }
        @Override public boolean canReplaceFluid(FluidPos target, Fluid incoming,
                                                 FluidDirection direction) {
            FluidState current = getFluidState(target);
            return current.isEmpty() || current.getType().canBeReplacedWith(
                    current, this, target, incoming, direction);
        }
        @Override public boolean canCreateFluidSource(FluidPos target, Fluid incoming) { return true; }
        @Override public void setFluidState(FluidPos pos, FluidState state) { fluid.put(pos, state); }
        @Override public void removeFluid(FluidPos pos) {
            fluid.remove(pos);
            contained.remove(pos);
        }
        @Override public void spreadFluidTo(FluidPos target, FluidState incoming,
                                           FluidDirection direction) {
            FluidState existing = getFluidState(target);
            if (incoming.getType().isSame(Fluids.LAVA)
                    && direction == FluidDirection.DOWN
                    && !existing.isEmpty()
                    && existing.getType().isSame(Fluids.WATER)) {
                downwardWaterReactions++;
                return;
            }
            if (waterloggable.contains(target) && incoming.getType().isSame(Fluids.WATER)) {
                contained.put(target, FluidState.source(Fluids.WATER));
                scheduleFluidTick(target, Fluids.WATER, 5);
                return;
            }
            fluid.put(target, incoming);
            scheduleFluidTick(target, incoming.getType(),
                    incoming.getType().getTickDelay(this));
        }
        @Override public void scheduleFluidTick(FluidPos pos, Fluid type, int delay) {
            scheduled.put(pos, Integer.valueOf(delay));
        }
        @Override public void notifyFluidNeighbors(FluidPos pos, Fluid type) { }
        @Override public boolean isUltraWarm() { return false; }
        @Override public boolean isFireTickEnabled() { return true; }
        @Override public boolean hasFlammableNeighbor(FluidPos pos) { return false; }
        @Override public boolean isFlammable(FluidPos pos) { return false; }
        @Override public void setFire(FluidPos pos) { }
        @Override public Random getRandom() { return random; }
        @Override public void playSound(FluidSound sound, double x, double y, double z,
                                        float volume, float pitch) { }
        @Override public void spawnParticle(FluidParticle particle, double x, double y,
                                            double z, double velocityX, double velocityY,
                                            double velocityZ) { }
        @Override public void levelEvent(int eventId, FluidPos pos, int data) { }
    }
}
