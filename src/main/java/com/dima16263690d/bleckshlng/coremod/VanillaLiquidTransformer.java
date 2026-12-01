package com.dima16263690d.bleckshlng.coremod;

import net.minecraft.launchwrapper.IClassTransformer;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.HashSet;
import java.util.Set;

/**
 * Installs the 1.18.2-style liquid block implementations at the original
 * vanilla registration sites. The four registry names/IDs and the declared
 * Blocks field types remain unchanged; no post-registration field swapping
 * or registry replacement is performed.
 *
 * Registration is located by its four stable registry ID string constants,
 * which are unchanged in MCP, SRG and obfuscated bytecode.
 */
public final class VanillaLiquidTransformer implements IClassTransformer {
    private static final String BLOCK = "net.minecraft.block.Block";
    private static final String FACTORY =
            "com/dima16263690d/bleckshlng/fluid/block/ModernLiquidBlockFactory";
    private static final String HOOK =
            "com/dima16263690d/bleckshlng/fluid/physics/FluidSurfaceCollisionHooks";
    private static final String MATERIAL =
            "Lnet/minecraft/block/material/Material;";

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

    private static final String[] LIQUID_IDS = {
            "flowing_water", "water", "flowing_lava", "lava"
    };

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }

        String target = transformedName != null ? transformedName : name;
        if (!isBlockClass(target)) {
            return basicClass;
        }

        try {
            ClassNode node = new ClassNode();
            new ClassReader(basicClass).accept(node, 0);
            boolean registrationMethodFound = false;
            int changed = 0;

            for (MethodNode method : node.methods) {
                if (containsAllLiquidIds(method)) {
                    registrationMethodFound = true;
                    changed += replaceLiquidRegistration(method);
                }

                if (isCollisionMethod(method)) {
                    changed += injectFluidCollisionGuard(method);
                }
            }

            if (!registrationMethodFound) {
                throw new IllegalStateException(
                        "Could not locate the four vanilla liquid registry ID constants");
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

    private static boolean isBlockClass(String target) {
        if (BLOCK.equals(target)) {
            return true;
        }
        // In an obfuscated launch transformedName is normally the MCP name.
        // This extra check covers launchers that pass only the raw name.
        return target != null && target.endsWith("/Block")
                && target.startsWith("net/minecraft/");
    }

    private static boolean containsAllLiquidIds(MethodNode method) {
        Set<String> found = new HashSet<String>();
        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; instruction = instruction.getNext()) {
            if (instruction instanceof LdcInsnNode) {
                Object value = ((LdcInsnNode) instruction).cst;
                if (value instanceof String) {
                    for (String id : LIQUID_IDS) {
                        if (id.equals(value)) {
                            found.add(id);
                        }
                    }
                }
            }
        }
        return found.size() == LIQUID_IDS.length;
    }

    private static int replaceLiquidRegistration(MethodNode method) {
        Set<String> replaced = new HashSet<String>();

        for (AbstractInsnNode instruction = method.instructions.getFirst();
             instruction != null; ) {
            if (instruction instanceof LdcInsnNode) {
                Object value = ((LdcInsnNode) instruction).cst;
                if (value instanceof String && isLiquidId((String) value)
                        && !replaced.contains((String) value)) {
                    String id = (String) value;
                    MethodInsnNode constructor = findLiquidConstructor(instruction);
                    if (constructor == null) {
                        throw new IllegalStateException(
                                "Could not locate liquid constructor after registry id " + id);
                    }

                    AbstractInsnNode duplicate = previousDup(constructor);
                    AbstractInsnNode allocation = duplicate == null
                            ? null : previousOpcode(duplicate);
                    if (duplicate == null
                            || !(allocation instanceof TypeInsnNode)
                            || allocation.getOpcode() != Opcodes.NEW) {
                        throw new IllegalStateException(
                                "Unexpected NEW/DUP sequence for registry id " + id);
                    }

                    boolean flowing = id.startsWith("flowing_");
                    String factoryMethod = flowing ? "createFlowing" : "createSource";
                    String factoryReturn = flowing
                            ? "Lnet/minecraft/block/BlockDynamicLiquid;"
                            : "Lnet/minecraft/block/BlockStaticLiquid;";

                    method.instructions.remove(allocation);
                    method.instructions.remove(duplicate);
                    method.instructions.set(constructor, new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            FACTORY,
                            factoryMethod,
                            "(" + MATERIAL + ")" + factoryReturn,
                            false));
                    replaced.add(id);
                }
            }

            // Advance from the still-attached current instruction. The old
            // implementation cached instruction.getNext() before removing NEW
            // and DUP; that cached node became detached and stopped the scan
            // after the first liquid registration.
            instruction = instruction.getNext();
        }

        if (replaced.size() != LIQUID_IDS.length) {
            throw new IllegalStateException(
                    "Expected to replace four liquid constructors; replaced " + replaced);
        }
        return replaced.size();
    }

    private static MethodInsnNode findLiquidConstructor(AbstractInsnNode idConstant) {
        int examined = 0;
        for (AbstractInsnNode instruction = idConstant.getNext();
             instruction != null && examined < 40;
             instruction = instruction.getNext(), examined++) {
            if (instruction instanceof LdcInsnNode) {
                Object value = ((LdcInsnNode) instruction).cst;
                if (value instanceof String && isLiquidId((String) value)) {
                    return null;
                }
            }
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.getOpcode() == Opcodes.INVOKESPECIAL
                        && "<init>".equals(call.name)
                        && hasSingleMaterialArgument(call.desc)) {
                    return call;
                }
            }
        }
        return null;
    }

    private static boolean hasSingleMaterialArgument(String descriptor) {
        return ("(" + MATERIAL + ")V").equals(descriptor)
                || descriptor != null && descriptor.startsWith("(L")
                && descriptor.endsWith(")V")
                && descriptor.indexOf(';') == descriptor.lastIndexOf(';');
    }

    private static boolean isLiquidId(String id) {
        for (String candidate : LIQUID_IDS) {
            if (candidate.equals(id)) {
                return true;
            }
        }
        return false;
    }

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

    private static boolean isCollisionMethod(MethodNode method) {
        boolean nameMatches = "addCollisionBoxToList".equals(method.name)
                || "func_185477_a".equals(method.name);
        return nameMatches && (COLLISION_DESC.equals(method.desc)
                || COLLISION_DESC.equals(mapCollisionDescriptor(method.desc)));
    }

    private static String mapCollisionDescriptor(String descriptor) {
        try {
            return net.minecraftforge.fml.common.asm.transformers.deobf
                    .FMLDeobfuscatingRemapper.INSTANCE.mapMethodDesc(descriptor);
        } catch (Throwable ignored) {
            return descriptor;
        }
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
}
