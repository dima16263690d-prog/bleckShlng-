package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.launchwrapper.IClassTransformer;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Adds the modern liquid renderer as the first rendering branch of
 * BlockRendererDispatcher.renderBlock.
 *
 * IModernLiquidBlock is rendered directly into the active BufferBuilder.
 * Its branch returns before the legacy LIQUID -> BlockFluidRenderer path.
 * This transformer does not modify BlockFluidRenderer itself.
 */
public final class FluidRenderTransformer implements IClassTransformer {
    private static final String TARGET =
            "net.minecraft.client.renderer.BlockRendererDispatcher";
    private static final String HOOK =
            "com/dima16263690d/bleckshlng/coremod/FluidRenderHooks";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null || transformedName == null
                || !TARGET.equals(transformedName)) {
            return basicClass;
        }

        try {
            ClassNode node = new ClassNode();
            new ClassReader(basicClass).accept(node, 0);
            boolean changed = false;

            for (MethodNode method : node.methods) {
                if (!isRenderBlock(method) || containsHook(method)) {
                    continue;
                }
                injectModernRenderer(method);
                changed = true;
            }

            if (!changed) {
                return basicClass;
            }

            ClassWriter writer = new ClassWriter(
                    ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (Throwable error) {
            System.err.println("[BleckShlng] Could not install native liquid renderer: "
                    + error.getClass().getName() + ": " + error.getMessage());
            return basicClass;
        }
    }

    private static boolean isRenderBlock(MethodNode method) {
        if (method.desc == null
                || !(method.name.equals("renderBlock")
                || method.name.equals("func_175018_a")
                || method.name.equals("a"))) {
            return false;
        }

        // In the deobfuscated development environment the descriptor uses
        // MCP names. In a production launch the method and argument types may
        // already be obfuscated. Its invariant signature is exactly four
        // object arguments and a boolean result.
        org.objectweb.asm.Type[] arguments =
                org.objectweb.asm.Type.getArgumentTypes(method.desc);
        if (!org.objectweb.asm.Type.BOOLEAN_TYPE.equals(
                org.objectweb.asm.Type.getReturnType(method.desc))
                || arguments.length != 4) {
            return false;
        }
        for (org.objectweb.asm.Type argument : arguments) {
            if (argument.getSort() != org.objectweb.asm.Type.OBJECT) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsHook(MethodNode method) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (HOOK.equals(call.owner) && "isModernLiquid".equals(call.name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void injectModernRenderer(MethodNode method) {
        LabelNode vanillaRender = new LabelNode();
        InsnList head = new InsnList();

        head.add(new VarInsnNode(Opcodes.ALOAD, 1));
        head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                "isModernLiquid",
                "(Lnet/minecraft/block/state/IBlockState;)Z", false));
        head.add(new JumpInsnNode(Opcodes.IFEQ, vanillaRender));

        head.add(new VarInsnNode(Opcodes.ALOAD, 1));
        head.add(new VarInsnNode(Opcodes.ALOAD, 2));
        head.add(new VarInsnNode(Opcodes.ALOAD, 3));
        head.add(new VarInsnNode(Opcodes.ALOAD, 4));
        head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                "renderModernLiquid",
                "(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/math/BlockPos;"
                        + "Lnet/minecraft/world/IBlockAccess;"
                        + "Lnet/minecraft/client/renderer/BufferBuilder;)Z", false));
        // A successful modern mesh handles the block. On false (including an
        // exception caught by the hook), continue into vanilla rendering.
        head.add(new JumpInsnNode(Opcodes.IFEQ, vanillaRender));
        head.add(new InsnNode(Opcodes.ICONST_1));
        head.add(new InsnNode(Opcodes.IRETURN));

        head.add(vanillaRender);
        method.instructions.insert(head);
        method.maxStack = Math.max(method.maxStack, 4);
    }
}
