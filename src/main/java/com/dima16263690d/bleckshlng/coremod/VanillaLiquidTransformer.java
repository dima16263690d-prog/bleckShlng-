package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraftforge.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Redirects the lifecycle methods of the existing 1.12.2 vanilla liquids to
 * the portable 1.18.2 fluid engine. The vanilla registry objects and IDs are
 * never replaced.
 */
public final class VanillaLiquidTransformer implements IClassTransformer {
    private static final String BLOCK_BASE = "net.minecraft.block.Block";
    private static final String BLOCK_LIQUID = "net.minecraft.block.BlockLiquid";
    private static final String BLOCK_DYNAMIC = "net.minecraft.block.BlockDynamicLiquid";
    private static final String BLOCK_STATIC = "net.minecraft.block.BlockStaticLiquid";
    private static final String HOOK = "com/dima16263690d/bleckshlng/coremod/VanillaLiquidHooks";

    private static final String WORLD = "Lnet/minecraft/world/World;";
    private static final String POS = "Lnet/minecraft/util/math/BlockPos;";
    private static final String STATE = "Lnet/minecraft/block/state/IBlockState;";
    private static final String RANDOM = "Ljava/util/Random;";
    private static final String BLOCK = "Lnet/minecraft/block/Block;";
    private static final String ENTITY = "Lnet/minecraft/entity/Entity;";
    private static final String VEC3D = "Lnet/minecraft/util/math/Vec3d;";
    private static final String ACCESS = "Lnet/minecraft/world/IBlockAccess;";

    private static final String TICK_DESC = "(" + WORLD + POS + STATE + RANDOM + ")V";
    private static final String COLLISION_DESC = "(" + STATE + WORLD + POS
            + "Lnet/minecraft/util/math/AxisAlignedBB;Ljava/util/List;" + ENTITY + "Z)V";
    private static final String COLLISION_HOOK_DESC =
            "(Lnet/minecraft/block/Block;" + STATE + WORLD + POS
                    + "Lnet/minecraft/util/math/AxisAlignedBB;Ljava/util/List;" + ENTITY + "Z)Z";
    private static final String PLACED_DESC = "(" + WORLD + POS + STATE + ")V";
    private static final String NEIGHBOR_DESC = "(" + STATE + WORLD + POS + BLOCK + POS + ")V";
    private static final String FLOW_DESC = "(" + ACCESS + POS + STATE + ")" + VEC3D;
    private static final String ACCELERATION_DESC = "(" + WORLD + POS + ENTITY + VEC3D + ")" + VEC3D;

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }

        String target = transformedName != null ? transformedName : name;
        boolean base = BLOCK_BASE.equals(target);
        boolean liquid = BLOCK_LIQUID.equals(target);
        boolean dynamic = BLOCK_DYNAMIC.equals(target);
        boolean statik = BLOCK_STATIC.equals(target);
        if (!base && !liquid && !dynamic && !statik) {
            return basicClass;
        }

        try {
            ClassNode node = new ClassNode();
            new ClassReader(basicClass).accept(node, 0);
            int changed = 0;

            for (MethodNode method : node.methods) {
                String mappedDesc = mapMethodDesc(method.desc);
                String mappedName = mapMethodName(node.name, method);

                if (base && COLLISION_DESC.equals(mappedDesc)
                        && "addCollisionBoxToList".equals(mappedName)) {
                    changed += injectFluidCollisionGuard(method);
                } else if ((liquid || dynamic || statik) && TICK_DESC.equals(mappedDesc)
                        && "randomDisplayTick".equals(mappedName)) {
                    changed += replace(method, "onAnimateTick",
                            "(Lnet/minecraft/block/BlockLiquid;" + WORLD + POS + STATE + RANDOM + ")V");
                } else if (dynamic && TICK_DESC.equals(mappedDesc)) {
                    changed += replace(method, "onDynamicTick",
                            "(Lnet/minecraft/block/BlockDynamicLiquid;" + WORLD + POS + STATE + RANDOM + ")V");
                } else if (statik && TICK_DESC.equals(mappedDesc)) {
                    changed += replace(method, "onStaticTick",
                            "(Lnet/minecraft/block/BlockStaticLiquid;" + WORLD + POS + STATE + RANDOM + ")V");
                } else if (base && TICK_DESC.equals(mappedDesc)
                        && "randomTick".equals(mappedName)) {
                    changed += replace(method, "onRandomTick",
                            "(Lnet/minecraft/block/Block;" + WORLD + POS + STATE + RANDOM + ")V");
                } else if ((liquid || dynamic) && PLACED_DESC.equals(mappedDesc)
                        && "onBlockAdded".equals(mappedName)) {
                    changed += replace(method, "onBlockAdded",
                            "(Lnet/minecraft/block/BlockLiquid;" + WORLD + POS + STATE + ")V");
                } else if ((liquid || statik) && NEIGHBOR_DESC.equals(mappedDesc)
                        && "neighborChanged".equals(mappedName)) {
                    changed += replace(method, "onNeighborChanged",
                            "(Lnet/minecraft/block/BlockLiquid;" + STATE + WORLD + POS + BLOCK + POS + ")V");
                } else if (liquid && FLOW_DESC.equals(mappedDesc)
                        && "getFlow".equals(mappedName)) {
                    changed += replace(method, "getFlow",
                            "(Lnet/minecraft/block/BlockLiquid;" + ACCESS + POS + STATE + ")" + VEC3D,
                            Opcodes.ARETURN);
                } else if (liquid && ACCELERATION_DESC.equals(mappedDesc)
                        && "modifyAcceleration".equals(mappedName)) {
                    changed += replace(method, "modifyAcceleration",
                            "(Lnet/minecraft/block/BlockLiquid;" + WORLD + POS + ENTITY + VEC3D + ")" + VEC3D,
                            Opcodes.ARETURN);
                }
            }

            if (changed == 0) {
                return basicClass;
            }
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (Throwable error) {
            System.err.println("[BleckShlng] Vanilla liquid transformer failed for "
                    + target + ": " + error.getClass().getName() + ": " + error.getMessage());
            return basicClass;
        }
    }

    private static int injectFluidCollisionGuard(MethodNode method) {
        for (AbstractInsnNode instruction = method.instructions.getFirst(); instruction != null;
             instruction = instruction.getNext()) {
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (HOOK.equals(call.owner) && "tryAddFluidSurface".equals(call.name)) return 0;
            }
        }
        LabelNode vanilla = new LabelNode();
        InsnList guard = new InsnList();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 2));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 3));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 4));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 5));
        guard.add(new VarInsnNode(Opcodes.ALOAD, 6));
        guard.add(new VarInsnNode(Opcodes.ILOAD, 7));
        guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "tryAddFluidSurface",
                COLLISION_HOOK_DESC, false));
        guard.add(new org.objectweb.asm.tree.JumpInsnNode(Opcodes.IFEQ, vanilla));
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(vanilla);
        // The new branch target is the original method entry. Emit its initial
        // locals frame because this transformer computes maxs but preserves
        // the existing StackMapTable rather than recomputing class hierarchy.
        guard.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(guard);
        method.maxStack = Math.max(method.maxStack, 8);
        return 1;
    }

    private static String mapMethodName(String owner, MethodNode method) {
        try {
            return FMLDeobfuscatingRemapper.INSTANCE.mapMethodName(
                    owner, method.name, method.desc);
        } catch (Throwable ignored) {
            return method.name;
        }
    }

    private static String mapMethodDesc(String descriptor) {
        try {
            return FMLDeobfuscatingRemapper.INSTANCE.mapMethodDesc(descriptor);
        } catch (Throwable ignored) {
            return descriptor;
        }
    }

    /**
     * Replaces one instance method with a static bridge call. All intercepted
     * method parameters are object references, so local slots are consecutive.
     */
    private static int replace(MethodNode method, String hookName,
                               String hookDescriptor) {
        return replace(method, hookName, hookDescriptor, Opcodes.RETURN);
    }

    private static int replace(MethodNode method, String hookName,
                               String hookDescriptor, int returnOpcode) {
        InsnList body = new InsnList();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));

        int local = 1;
        for (Type argument : Type.getArgumentTypes(method.desc)) {
            body.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
            local += argument.getSize();
        }

        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                HOOK, hookName, hookDescriptor, false));
        body.add(new InsnNode(returnOpcode));

        method.instructions.clear();
        method.instructions.add(body);
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.maxStack = Math.max(2, Type.getArgumentTypes(method.desc).length + 1);
        method.maxLocals = Math.max(method.maxLocals, local);
        return 1;
    }
}
