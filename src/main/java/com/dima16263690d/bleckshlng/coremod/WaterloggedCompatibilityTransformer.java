package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraftforge.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Compatibility transformer for fluids stored inside non-liquid host blocks.
 *
 * It deliberately does not target BlockStaticLiquid, BlockDynamicLiquid,
 * BlockLiquid, or BlockFluidRenderer. Native water/lava blocks execute their
 * own ModernSourceLiquidBlock / ModernFlowingLiquidBlock methods.
 */
public final class WaterloggedCompatibilityTransformer implements IClassTransformer {
    private static final String WORLD_TARGET = "net.minecraft.world.World";
    private static final String ENTITY_TARGET = "net.minecraft.entity.Entity";
    private static final String FISH_HOOK_TARGET =
            "net.minecraft.entity.projectile.EntityFishHook";
    private static final String HOOK_OWNER =
            "com/dima16263690d/bleckshlng/coremod/FluidCoreHooks";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }

        boolean worldTarget = isTarget(name, transformedName, WORLD_TARGET);
        boolean entityTarget = isTarget(name, transformedName, ENTITY_TARGET);
        boolean fishHookTarget = isTarget(name, transformedName, FISH_HOOK_TARGET);
        if (!worldTarget && !entityTarget && !fishHookTarget) {
            return basicClass;
        }

        try {
            ClassNode classNode = new ClassNode();
            new ClassReader(basicClass).accept(classNode, 0);
            boolean changed = false;

            if (worldTarget) {
                for (MethodNode method : classNode.methods) {
                    if (isSetBlockState(method, classNode.name)
                            && !containsHook(method, "beginWorldBlockSet")) {
                        injectWorldBlockSetHook(method);
                        changed = true;
                        break;
                    }
                }
            }

            if (worldTarget) {
                for (MethodNode method : classNode.methods) {
                    if (isGetBlockState(method, classNode.name)
                            && !containsSnapshotHook(method)) {
                        injectSnapshotGetBlockStateHook(method);
                        changed = true;
                        break;
                    }
                }
            }

            if (entityTarget) {
                for (MethodNode method : classNode.methods) {
                    if (isHandleWaterMovement(method)
                            && !containsHook(method, "applyWaterloggedMovement")) {
                        injectBooleanEntityHook(method, "applyWaterloggedMovement",
                                "(ZLnet/minecraft/entity/Entity;)Z", false);
                        changed = true;
                    } else if (isInWater(method)
                            && !containsHook(method, "applyWaterloggedInWater")) {
                        injectBooleanEntityHook(method, "applyWaterloggedInWater",
                                "(ZLnet/minecraft/entity/Entity;)Z", false);
                        changed = true;
                    } else if (isInsideOfMaterial(method)
                            && !containsHook(method, "applyWaterloggedMaterialCheck")) {
                        injectBooleanEntityHook(method, "applyWaterloggedMaterialCheck",
                                "(ZLnet/minecraft/entity/Entity;Lnet/minecraft/block/material/Material;)Z",
                                true);
                        changed = true;
                    }
                }
            }

            if (fishHookTarget) {
                for (MethodNode method : classNode.methods) {
                    if (isFishHookUpdate(method)
                            && !containsHook(method, "getFishHookFluidState")) {
                        injectFishHookFluidState(method);
                        changed = true;
                        break;
                    }
                }
            }

            if (!changed) {
                return basicClass;
            }

            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            classNode.accept(writer);
            return writer.toByteArray();
        } catch (Throwable error) {
            System.err.println("[BleckShlng] Waterlogged compatibility transformer skipped "
                    + transformedName + ": " + error.getClass().getName()
                    + ": " + error.getMessage());
            return basicClass;
        }
    }

    private static boolean isTarget(String name, String transformedName, String target) {
        return target.equals(name) || target.equals(transformedName);
    }

    private static boolean isSetBlockState(MethodNode method, String owner) {
        String mappedName = mappedMethodName(owner, method);
        String mappedDesc = mappedMethodDesc(method.desc);
        if (!("setBlockState".equals(mappedName)
                || "func_180501_a".equals(method.name)
                || "a".equals(method.name))) {
            return false;
        }
        Type[] args = Type.getArgumentTypes(mappedDesc);
        return Type.BOOLEAN_TYPE.equals(Type.getReturnType(mappedDesc))
                && args.length == 3
                && "net/minecraft/util/math/BlockPos".equals(args[0].getInternalName())
                && "net/minecraft/block/state/IBlockState".equals(args[1].getInternalName())
                && Type.INT_TYPE.equals(args[2]);
    }

    private static boolean isGetBlockState(MethodNode method, String owner) {
        String mappedName = mappedMethodName(owner, method);
        String mappedDesc = mappedMethodDesc(method.desc);
        if (!("getBlockState".equals(mappedName)
                || "func_180495_p".equals(method.name)
                || "a".equals(method.name))) {
            return false;
        }
        Type[] args = Type.getArgumentTypes(mappedDesc);
        Type result = Type.getReturnType(mappedDesc);
        return result.getSort() == Type.OBJECT
                && args.length == 1
                && "net/minecraft/util/math/BlockPos".equals(args[0].getInternalName())
                && "net/minecraft/block/state/IBlockState".equals(result.getInternalName());
    }

    private static String mappedMethodName(String owner, MethodNode method) {
        try {
            return FMLDeobfuscatingRemapper.INSTANCE.mapMethodName(
                    owner, method.name, method.desc);
        } catch (Throwable ignored) {
            return method.name;
        }
    }

    private static String mappedMethodDesc(String descriptor) {
        try {
            return FMLDeobfuscatingRemapper.INSTANCE.mapMethodDesc(descriptor);
        } catch (Throwable ignored) {
            return descriptor;
        }
    }

    private static boolean containsSnapshotHook(MethodNode method) {
        String owner = "com/dima16263690d/bleckshlng/fluid/geometry/FluidShapeCalculator";
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (owner.equals(call.owner)
                        && "resolveSnapshotBlockState".equals(call.name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void injectSnapshotGetBlockStateHook(MethodNode method) {
        int resultLocal = method.maxLocals++;
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; ) {
            AbstractInsnNode next = instruction.getNext();
            if (instruction.getOpcode() == Opcodes.ARETURN) {
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(Opcodes.ASTORE, resultLocal));
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
                hook.add(new VarInsnNode(Opcodes.ALOAD, resultLocal));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "com/dima16263690d/bleckshlng/fluid/geometry/FluidShapeCalculator",
                        "resolveSnapshotBlockState",
                        "(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;"
                                + "Lnet/minecraft/block/state/IBlockState;)"
                                + "Lnet/minecraft/block/state/IBlockState;", false));
                method.instructions.insertBefore(instruction, hook);
                method.maxStack = Math.max(method.maxStack, 3);
            }
            instruction = next;
        }
    }

    private static boolean isHandleWaterMovement(MethodNode method) {
        return (method.name.equals("handleWaterMovement")
                || method.name.equals("func_70072_I"))
                && Type.BOOLEAN_TYPE.equals(Type.getReturnType(method.desc))
                && Type.getArgumentTypes(method.desc).length == 0;
    }

    private static boolean isInWater(MethodNode method) {
        return (method.name.equals("isInWater")
                || method.name.equals("func_70090_H"))
                && Type.BOOLEAN_TYPE.equals(Type.getReturnType(method.desc))
                && Type.getArgumentTypes(method.desc).length == 0;
    }

    private static boolean isInsideOfMaterial(MethodNode method) {
        if (!(method.name.equals("isInsideOfMaterial")
                || method.name.equals("func_70055_a"))) {
            return false;
        }
        Type[] args = Type.getArgumentTypes(method.desc);
        return Type.BOOLEAN_TYPE.equals(Type.getReturnType(method.desc))
                && args.length == 1
                && "net/minecraft/block/material/Material".equals(args[0].getInternalName());
    }

    private static boolean isFishHookUpdate(MethodNode method) {
        return (method.name.equals("onUpdate")
                || method.name.equals("func_70071_h_")
                || method.name.equals("h"))
                && Type.VOID_TYPE.equals(Type.getReturnType(method.desc))
                && Type.getArgumentTypes(method.desc).length == 0;
    }

    private static boolean containsHook(MethodNode method, String hookName) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (HOOK_OWNER.equals(call.owner) && hookName.equals(call.name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void injectBooleanEntityHook(MethodNode method, String hookName,
                                                String descriptor, boolean withMaterial) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; ) {
            AbstractInsnNode next = instruction.getNext();
            if (instruction.getOpcode() == Opcodes.IRETURN) {
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                if (withMaterial) {
                    hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
                }
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        HOOK_OWNER, hookName, descriptor, false));
                method.instructions.insertBefore(instruction, hook);
                method.maxStack = Math.max(method.maxStack, withMaterial ? 3 : 2);
            }
            instruction = next;
        }
    }

    private static void injectWorldBlockSetHook(MethodNode method) {
        InsnList begin = new InsnList();
        begin.add(new VarInsnNode(Opcodes.ALOAD, 0));
        begin.add(new VarInsnNode(Opcodes.ALOAD, 1));
        begin.add(new VarInsnNode(Opcodes.ALOAD, 2));
        begin.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                HOOK_OWNER, "beginWorldBlockSet",
                "(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;"
                        + "Lnet/minecraft/block/state/IBlockState;)V", false));
        method.instructions.insert(begin);
        method.maxStack = Math.max(method.maxStack, 3);

        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; ) {
            AbstractInsnNode next = instruction.getNext();
            if (instruction.getOpcode() == Opcodes.IRETURN) {
                InsnList callback = new InsnList();
                callback.add(new InsnNode(Opcodes.DUP));
                callback.add(new VarInsnNode(Opcodes.ALOAD, 0));
                callback.add(new VarInsnNode(Opcodes.ALOAD, 1));
                callback.add(new VarInsnNode(Opcodes.ALOAD, 2));
                callback.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        HOOK_OWNER, "onWorldBlockSet",
                        "(ZLnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;"
                                + "Lnet/minecraft/block/state/IBlockState;)V", false));
                method.instructions.insertBefore(instruction, callback);
                method.maxStack = Math.max(method.maxStack, 5);
            } else if (instruction.getOpcode() == Opcodes.ATHROW) {
                InsnList cleanup = new InsnList();
                cleanup.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        HOOK_OWNER, "discardWorldBlockSet", "()V", false));
                method.instructions.insertBefore(instruction, cleanup);
                method.maxStack = Math.max(method.maxStack, 1);
            }
            instruction = next;
        }
    }

    private static void injectFishHookFluidState(MethodNode method) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (!(instruction instanceof MethodInsnNode)) {
                continue;
            }

            MethodInsnNode call = (MethodInsnNode) instruction;
            if (!"net/minecraft/world/World".equals(call.owner)
                    || !("getBlockState".equals(call.name)
                    || "func_180495_p".equals(call.name))
                    || !"(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/state/IBlockState;"
                    .equals(call.desc)) {
                continue;
            }

            int posLocal = -1;
            for (AbstractInsnNode previous = instruction.getPrevious();
                 previous != null; previous = previous.getPrevious()) {
                if (previous instanceof VarInsnNode
                        && previous.getOpcode() == Opcodes.ALOAD) {
                    posLocal = ((VarInsnNode) previous).var;
                    break;
                }
            }

            AbstractInsnNode store = instruction.getNext();
            while (store != null && !(store instanceof VarInsnNode
                    && store.getOpcode() == Opcodes.ASTORE)) {
                store = store.getNext();
            }
            if (posLocal < 0 || !(store instanceof VarInsnNode)) {
                return;
            }

            int stateLocal = ((VarInsnNode) store).var;
            InsnList hook = new InsnList();
            hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
            hook.add(new FieldInsnNode(Opcodes.GETFIELD,
                    "net/minecraft/entity/Entity", "world", "Lnet/minecraft/world/World;"));
            hook.add(new VarInsnNode(Opcodes.ALOAD, posLocal));
            hook.add(new VarInsnNode(Opcodes.ALOAD, stateLocal));
            hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                    HOOK_OWNER, "getFishHookFluidState",
                    "(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;"
                            + "Lnet/minecraft/block/state/IBlockState;)"
                            + "Lnet/minecraft/block/state/IBlockState;", false));
            hook.add(new VarInsnNode(Opcodes.ASTORE, stateLocal));
            method.instructions.insert(store, hook);
            method.maxStack = Math.max(method.maxStack, 4);
            return;
        }
    }
}
