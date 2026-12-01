package com.dima16263690d.bleckshlng.fluid.block;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;

import org.junit.BeforeClass;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import com.dima16263690d.bleckshlng.coremod.FluidCorePlugin;
import com.dima16263690d.bleckshlng.coremod.VanillaLiquidTransformer;
import com.dima16263690d.bleckshlng.fluid.compatibility.IModernLiquidBlock;
import com.dima16263690d.bleckshlng.fluid.core.FluidState;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/** Architecture checks for the native modern liquid blocks and registry hook. */
public class NativeLiquidBlockArchitectureTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        if (!Bootstrap.isRegistered()) {
            Bootstrap.register();
        }
    }

    @Test
    public void vanillaFieldTypesRemainCompatible() {
        assertTrue(Blocks.WATER instanceof BlockStaticLiquid);
        assertTrue(Blocks.LAVA instanceof BlockStaticLiquid);
        assertTrue(Blocks.FLOWING_WATER instanceof BlockDynamicLiquid);
        assertTrue(Blocks.FLOWING_LAVA instanceof BlockDynamicLiquid);
    }

    @Test
    public void factoryCreatesModernBlocksWithModernFluidStates() {
        BlockStaticLiquid water = ModernLiquidBlockFactory.createSource(Material.WATER);
        BlockStaticLiquid lava = ModernLiquidBlockFactory.createSource(Material.LAVA);
        BlockDynamicLiquid flowingWater =
                ModernLiquidBlockFactory.createFlowing(Material.WATER);
        BlockDynamicLiquid flowingLava =
                ModernLiquidBlockFactory.createFlowing(Material.LAVA);

        assertTrue(water instanceof ModernSourceLiquidBlock);
        assertTrue(lava instanceof ModernSourceLiquidBlock);
        assertTrue(flowingWater instanceof ModernFlowingLiquidBlock);
        assertTrue(flowingLava instanceof ModernFlowingLiquidBlock);

        IModernLiquidBlock waterBlock = (IModernLiquidBlock) water;
        IModernLiquidBlock flowingBlock = (IModernLiquidBlock) flowingWater;
        assertEquals(Fluids.WATER, waterBlock.getFluidType());
        assertEquals(Fluids.FLOWING_WATER, flowingBlock.getFluidType());
        assertTrue(waterBlock.getFluidState(water.getDefaultState()).isSource());

        FluidState flowing = flowingBlock.getFluidState(
                flowingWater.getDefaultState().withProperty(
                        BlockLiquid.LEVEL, Integer.valueOf(3)));
        assertFalse(flowing.isSource());
        assertEquals(5, flowing.getAmount());

        FluidState falling = flowingBlock.getFluidState(
                flowingWater.getDefaultState().withProperty(
                        BlockLiquid.LEVEL, Integer.valueOf(8)));
        assertTrue(falling.isFalling());
        assertEquals(8, falling.getAmount());
    }

    @Test
    public void transformerReplacesAllFourConstructorsBeforeRegistryInsertion()
            throws Exception {
        InputStream input = Block.class.getResourceAsStream("Block.class");
        assertNotNull("Could not read Minecraft Block bytecode", input);

        byte[] original;
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            original = output.toByteArray();
        } finally {
            input.close();
        }

        byte[] transformed = new VanillaLiquidTransformer().transform(
                "net.minecraft.block.Block",
                "net.minecraft.block.Block",
                original);
        assertNotNull(transformed);
        assertNotSame("Block.registerBlocks was not transformed",
                original, transformed);

        ClassNode node = new ClassNode();
        new ClassReader(transformed).accept(node, 0);
        int flowingFactories = 0;
        int sourceFactories = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction = method.instructions.getFirst();
                 instruction != null; instruction = instruction.getNext()) {
                if (!(instruction instanceof MethodInsnNode)) {
                    continue;
                }
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (!"com/dima16263690d/bleckshlng/fluid/block/ModernLiquidBlockFactory"
                        .equals(call.owner)) {
                    continue;
                }
                if ("createFlowing".equals(call.name)) {
                    flowingFactories++;
                } else if ("createSource".equals(call.name)) {
                    sourceFactories++;
                }
            }
        }

        assertEquals("Both flowing vanilla IDs must use modern blocks", 2, flowingFactories);
        assertEquals("Both source vanilla IDs must use modern blocks", 2, sourceFactories);
    }

    @Test
    public void corePluginInstallsTheRegistrationTransformerAndRenderHooks() {
        String[] transformers = new FluidCorePlugin().getASMTransformerClass();
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.VanillaLiquidTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.WaterloggedCompatibilityTransformer"));
        assertTrue(Arrays.asList(transformers).contains(
                "com.dima16263690d.bleckshlng.coremod.FluidRenderTransformer"));
    }
}
