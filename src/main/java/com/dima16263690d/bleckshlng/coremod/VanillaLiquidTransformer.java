package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraftforge.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Installs the 1.18.2-style liquid block implementations at the original
 * vanilla registration sites. The four registry names/IDs and the declared
 * Blocks field types remain unchanged; no post-registration field swapping
 * or registry replacement is performed.
 *
 * The only runtime method hook retained here is the entity-aware source
 * liquid collision surface on Block.addCollisionBoxToList.
 */
public final class VanillaLiquidTransformer implements IClassTransformer {
    private static final String BLOCK = "net.minecraft.block.Block";
    private static final String DYNAMIC = "net.minecraft.block.BlockDynamicLiquid";
    private static final String STATIC = "net.minecraft.block.BlockStaticLiquid";
    private static final String MATERIAL =
            "Lnet/minecraft/block/material/Material;";
    private static final String MATERIAL_CONSTRUCTOR =
            "(Lnet/minecraft/block/material/Material;)V";
    private static final String FACTORY =
            "com/dima16263690d/bleckshlng/fluid/block/ModernLiquidBlockFactory";
    private static final String HOOK =
            "com/dima16263690d/bleckshlng/fluid/physics/FluidSurfaceCollisionHooks";

    private static final String COLLISION_DESC =
            "(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/world/World;"
                    + "Lnet/minecraft/util/math/BlockPos;"
                    + "Lnet/minecraft/util/math/AxisAlignedBB;"
                    + "Ljava/util/List;Lnet/minecraft/entity/Entity;Z)V";
    private static final String COLLISION_HOOK_DESC =
            "(Lnet/minecraft/block/Block;Lnet/minecraft/block/state/IBlockState;"
                    + "Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;"
                    + "Lnet/minecraft/util/math/AxisAlignedBB;Ljava/util/List;"
                    + "Lnet/minecraft/entity/Entity;Z)Z";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }

        String target = transformedName != null ? transformedName : name;
        if (!BLOCK.equals(target) && !BLOCK.equals(mapInternalName(target))) {
            return basicClass;
        }

        try {
            ClassNode node = new ClassNode();
            new ClassReader(basicClass).accept(node, 0);
            boolean registrationMethodFound = false;
            int changed = 0;

            for (MethodNode method : node.methods) {
                if (isNoArgumentVoidMethod(method) && hasLiquidRegistration(method)) {
                    registrationMethodFound = true;
                    changed += replaceLiquidRegistration(method);
                }

                String mappedName = mapMethodName(node.name, method);
                if (("addCollisionBoxToList".equals(method.name)
                        || "addCollisionBoxToList".equals(mappedName)
                        || "func_185477_a".equals(method.name)
                        || "func_185477_a".equals(mappedName))
                        && isCollisionDescriptor(method.desc)) {
                    changed += injectFluidCollisionGuard(method);
                }
            }

            if (!registrationMethodFound) {
                throw new IllegalStateException(
                        "Could not locate the vanilla four-liquid registration method");
            }
            if (changed == 0) {
                throw new IllegalStateException(
                        "No liquid registration or collision hook was installed");
            }

            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (Throwable error) {
            System.err.println("[BleckShlng] Could not install modern liquid blocks in "
                    + target + ": " + error.getClass().getName() + ": " + error.getMessage());
            return basicClass;
        }
    }

    private static boolean isNoArgumentVoidMethod(MethodNode method) {
        return "()V".equals(method.desc) || "()V".equals(mapMethodDesc(method.desc));
    }

    private static boolean isCollisionDescriptor(String descriptor) {
        return COLLISION_DESC.equals(descriptor)
                || COLLISION_DESC.equals(mapMethodDesc(descriptor));
    }

    private static boolean hasLiquidRegistration(MethodNode method) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (!(instruction instanceof MethodInsnNode)) {
                continue;
            }

            MethodInsnNode call = (MethodInsnNode) instruction;
            if (call.getOpcode() != Opcodes.INVOKESPECIAL
                    || !isMaterialConstructor(call.desc)) {
                continue;
            }

            if (isDynamicOwner(call.owner) || isSourceOwner(call.owner)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMaterialConstructor(String descriptor) {
        return MATERIAL_CONSTRUCTOR.equals(descriptor)
                || MATERIAL_CONSTRUCTOR.equals(mapMethodDesc(descriptor));
    }

    private static boolean isDynamicOwner(String owner) {
        return DYNAMIC.equals(owner) || DYNAMIC.equals(mapInternalName(owner));
    }

    private static boolean isSourceOwner(String owner) {
        return STATIC.equals(owner) || STATIC.equals(mapInternalName(owner));
    }

    /**
     * Replaces the four constructor expressions inside the vanilla liquid
     * registration method: two flowing blocks and two source blocks. Each
     * replacement has the exact superclass return type expected by vanilla.
     */
    private static int replaceLiquidRegistration(MethodNode method) {
        int flowingCount = 0;
        int sourceCount = 0;

        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; ) {
            AbstractInsnNode next = instruction.getNext();
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;

                if (call.getOpcode() == Opcodes.INVOKESPECIAL
                        && isMaterialConstructor(call.desc)
                        && (isDynamicOwner(call.owner) || isSourceOwner(call.owner))) {
                    AbstractInsnNode duplicate = previousDup(call);
                    AbstractInsnNode allocation = duplicate == null
                            ? null : previousOpcode(duplicate);
                    String owner = isDynamicOwner(call.owner) ? DYNAMIC : STATIC;

                    if (duplicate == null
                            || !(allocation instanceof TypeInsnNode)
                            || allocation.getOpcode() != Opcodes.NEW
                            || !(owner.equals(((TypeInsnNode) allocation).desc)
                            || owner.equals(mapInternalName(((TypeInsnNode) allocation).desc)))) {
                        throw new IllegalStateException(
                                "Unexpected liquid constructor bytecode for " + call.owner);
                    }

                    String factoryMethod;
                    String factoryReturn;
                    if (DYNAMIC.equals(owner)) {
                        factoryMethod = "createFlowing";
                        factoryReturn = "Lnet/minecraft/block/BlockDynamicLiquid;";
                        flowingCount++;
                    } else {
                        factoryMethod = "createSource";
                        factoryReturn = "Lnet/minecraft/block/BlockStaticLiquid;";
                        sourceCount++;
                    }

                    method.instructions.remove(allocation);
                    method.instructions.remove(duplicate);
                    method.instructions.set(call, new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            FACTORY,
                            factoryMethod,
                            "(" + MATERIAL + ")" + factoryReturn,
                            false));
                }
            }
            instruction = next;
        }

        if (flowingCount != 2 || sourceCount != 2) {
            throw new IllegalStateException(
                    "Expected 2 flowing and 2 source liquid registrations, found "
                            + flowingCount + " flowing and " + sourceCount + " source");
        }
        return flowingCount + sourceCount;
    }

    /**
     * The constructor argument (Material.WATER/LAVA) is pushed between DUP
     * and INVOKESPECIAL, so find the allocation DUP by walking backward.
     */
    private static AbstractInsnNode previousDup(AbstractInsnNode instruction) {
        AbstractInsnNode previous = previousOpcode(instruction);
        while (previous != null) {
            if (previous.getOpcode() == Opcodes.DUP) {
                return previous;
            }
            previous = previousOpcode(previous);
        }
        return null;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode instruction) {
        AbstractInsnNode previous = instruction == null ? null : instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) {
            previous = previous.getPrevious();
        }
        return previous;
    }

    private static int injectFluidCollisionGuard(MethodNode method) {
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (HOOK.equals(call.owner) && "tryAddFluidSurface".equals(call.name)) {
                    return 0;
                }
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
        // We compute maxs but preserve existing stack-map frames.
        guard.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(guard);
        method.maxStack = Math.max(method.maxStack, 8);
        return 1;
    }

    private static String mapInternalName(String internalName) {
        if (internalName == null) {
            return null;
        }
        try {
            return FMLDeobfuscatingRemapper.INSTANCE.map(internalName);
        } catch (Throwable ignored) {
            return internalName;
        }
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
}
