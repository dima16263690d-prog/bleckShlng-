package com.dima16263690d.bleckshlng.fluid.block;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Method;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDynamicLiquid;
import net.minecraft.block.BlockStaticLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBucket;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.dima16263690d.bleckshlng.BleckShlng;
import com.dima16263690d.bleckshlng.fluid.core.Fluids;

/**
 * Replaces the four vanilla registry entries with the native modern liquid
 * blocks. The registry names and numeric IDs remain minecraft:water,
 * minecraft:flowing_water, minecraft:lava and minecraft:flowing_lava.
 *
 * The replacement classes extend the corresponding 1.12.2 concrete classes
 * only so old public field signatures and saved block IDs remain compatible.
 * They override the liquid lifecycle and never call the old simulation bodies.
 */
@Mod.EventBusSubscriber(modid = BleckShlng.MODID)
public final class ModernLiquidBlockRegistry {
    private static volatile boolean registered;

    private ModernLiquidBlockRegistry() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void registerVanillaLiquidBlocks(RegistryEvent.Register<Block> event) {
        if (registered) {
            return;
        }

        BlockStaticLiquid oldWater = Blocks.WATER;
        BlockDynamicLiquid oldFlowingWater = Blocks.FLOWING_WATER;
        BlockStaticLiquid oldLava = Blocks.LAVA;
        BlockDynamicLiquid oldFlowingLava = Blocks.FLOWING_LAVA;

        ModernSourceLiquidBlock water = new ModernSourceLiquidBlock(
                Material.WATER, Fluids.WATER, false);
        ModernFlowingLiquidBlock flowingWater = new ModernFlowingLiquidBlock(
                Material.WATER, Fluids.WATER, false);
        ModernSourceLiquidBlock lava = new ModernSourceLiquidBlock(
                Material.LAVA, Fluids.LAVA, true);
        ModernFlowingLiquidBlock flowingLava = new ModernFlowingLiquidBlock(
                Material.LAVA, Fluids.LAVA, true);

        water.setRegistryName(new ResourceLocation("minecraft", "water"));
        flowingWater.setRegistryName(new ResourceLocation("minecraft", "flowing_water"));
        lava.setRegistryName(new ResourceLocation("minecraft", "lava"));
        flowingLava.setRegistryName(new ResourceLocation("minecraft", "flowing_lava"));

        // Forge 1.12.2 permits registry overrides for vanilla names. The
        // existing entry's numeric ID is retained and BlockCallbacks rebuilds
        // the state-ID map for the replacement's states.
        event.getRegistry().register(water);
        event.getRegistry().register(flowingWater);
        event.getRegistry().register(lava);
        event.getRegistry().register(flowingLava);

        // Verify the registry map before mutating static API references.
        // A registry override rejected by Forge must abort startup here rather
        // than leave different block objects behind registry and Blocks.*.
        requireRegistryEntry(event, "water", water);
        requireRegistryEntry(event, "flowing_water", flowingWater);
        requireRegistryEntry(event, "lava", lava);
        requireRegistryEntry(event, "flowing_lava", flowingLava);

        // Blocks exposes direct static-final references, not registry
        // delegates. Point those four API fields at the newly registered
        // objects so ordinary vanilla call sites receive the replacement.
        replaceStaticBlockReference(oldWater, water);
        replaceStaticBlockReference(oldFlowingWater, flowingWater);
        replaceStaticBlockReference(oldLava, lava);
        replaceStaticBlockReference(oldFlowingLava, flowingLava);

        // Verify the public vanilla API fields now resolve to the exact
        // instances held by the Forge registry.
        if (Blocks.WATER != water || Blocks.FLOWING_WATER != flowingWater
                || Blocks.LAVA != lava || Blocks.FLOWING_LAVA != flowingLava) {
            throw new IllegalStateException(
                    "Vanilla Blocks fields do not reference the registered modern liquid blocks");
        }

        registered = true;
        BleckShlng.LOGGER.info(
                "Installed native modern liquid blocks under the four vanilla water/lava registry names");
    }

    private static void requireRegistryEntry(RegistryEvent.Register<Block> event,
                                             String path, Block expected) {
        ResourceLocation key = new ResourceLocation("minecraft", path);
        Block actual = event.getRegistry().getValue(key);
        if (actual != expected) {
            throw new IllegalStateException(
                    "Registry entry " + key + " does not reference the modern liquid block");
        }
    }

    private static void replaceStaticBlockReference(Block oldBlock, Block replacement) {
        int replaced = 0;
        try {
            for (Field field : Blocks.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())
                        || !field.getType().isAssignableFrom(replacement.getClass())) {
                    continue;
                }

                field.setAccessible(true);
                if (field.get(null) != oldBlock) {
                    continue;
                }

                // These are initialized static-final references. Field.set()
                // throws IllegalAccessException on Java 8 once Blocks.<clinit>
                // has completed, even after setAccessible(true). Use the
                // Java 8 Unsafe field offset so the registry and vanilla API
                // references point at exactly the same replacement instance.
                writeFinalObjectField(field, null, replacement);
                replaced++;
            }
        } catch (Throwable error) {
            throw new IllegalStateException(
                    "Could not replace the vanilla Blocks reference for "
                            + oldBlock.getRegistryName(), error);
        }

        if (replaced == 0) {
            throw new IllegalStateException(
                    "No Blocks static field referenced " + oldBlock.getRegistryName()
                            + "; cannot activate the modern liquid implementation");
        }
    }

    /**
     * ItemBucket stores its liquid block in a final instance field. Items are
     * registered after blocks, so replace those cached references only after
     * the four new blocks have become the active Blocks.* entries.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void replaceVanillaBucketTargets(RegistryEvent.Register<Item> event) {
        if (!registered) {
            throw new IllegalStateException(
                    "Modern liquid block registry must be installed before bucket registration");
        }

        replaceBucketTarget(Items.WATER_BUCKET, Blocks.FLOWING_WATER);
        replaceBucketTarget(Items.LAVA_BUCKET, Blocks.FLOWING_LAVA);
        BleckShlng.LOGGER.info(
                "Updated vanilla water/lava bucket block targets to native modern liquid blocks");
    }

    private static void replaceBucketTarget(Item item, Block replacement) {
        if (!(item instanceof ItemBucket) || replacement == null) {
            throw new IllegalStateException(
                    "Vanilla bucket or modern liquid block is unavailable: " + item);
        }

        int replaced = 0;
        try {
            for (Field field : ItemBucket.class.getDeclaredFields()) {
                if (!Block.class.isAssignableFrom(field.getType())) {
                    continue;
                }

                field.setAccessible(true);
                if (field.get(item) == replacement) {
                    // Already updated by an earlier registry lifecycle pass;
                    // count it so the exactly-one-field invariant is still checked.
                    replaced++;
                    continue;
                }
                Object current = field.get(item);
                if (current instanceof Block
                        && (((Block) current).getDefaultState().getMaterial()
                        == replacement.getDefaultState().getMaterial())) {
                    // ItemBucket.containedBlock is also final. Update the
                    // cached reference before the bucket is used for the
                    // first time, just like the Blocks static references.
                    writeFinalObjectField(field, item, replacement);
                    replaced++;
                }
            }
        } catch (Throwable error) {
            throw new IllegalStateException(
                    "Could not update the contained block in " + item, error);
        }

        if (replaced != 1) {
            throw new IllegalStateException(
                    "Expected one contained liquid block field in " + item
                            + " but found/replaced " + replaced);
        }

        // Final read-back is performed after the write loop, including when
        // the bucket had already been processed by an earlier lifecycle pass.
        boolean verified = false;
        try {
            for (Field field : ItemBucket.class.getDeclaredFields()) {
                if (!Block.class.isAssignableFrom(field.getType())) {
                    continue;
                }

                // getDeclaredFields() returns fresh Field objects. The
                // accessibility override set during the replacement loop
                // does not carry over to this second enumeration.
                field.setAccessible(true);
                if (field.get(item) == replacement) {
                    verified = true;
                    break;
                }
            }
        } catch (Throwable error) {
            throw new IllegalStateException(
                    "Could not verify the contained liquid block in " + item, error);
        }
        if (!verified) {
            throw new IllegalStateException(
                    "Bucket still does not reference the modern liquid block: " + item);
        }
    }

    /**
     * Writes a final object reference using the Java 8 Unsafe offsets.
     *
     * Reflection's Field.set() cannot mutate initialized static-final fields
     * on the Java 8 runtime used by Forge 1.12.2. The same primitive is used
     * for ItemBucket's final instance reference to avoid two different
     * mutation rules during registry bootstrap.
     */
    private static void writeFinalObjectField(Field field, Object owner,
                                              Object replacement) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafeClass.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Object unsafe = singleton.get(null);

        Method putObjectVolatile = unsafeClass.getMethod(
                "putObjectVolatile", Object.class, Long.TYPE, Object.class);

        Object base;
        long offset;
        if (Modifier.isStatic(field.getModifiers())) {
            // Unsafe writes made before <clinit> are overwritten when the
            // class initializes. Force initialization before changing its
            // static-final reference, regardless of the caller's access order.
            Class<?> declaringClass = field.getDeclaringClass();
            Class.forName(declaringClass.getName(), true,
                    declaringClass.getClassLoader());

            base = unsafeClass.getMethod("staticFieldBase", Field.class)
                    .invoke(unsafe, field);
            offset = ((Long) unsafeClass.getMethod("staticFieldOffset", Field.class)
                    .invoke(unsafe, field)).longValue();
        } else {
            base = owner;
            offset = ((Long) unsafeClass.getMethod("objectFieldOffset", Field.class)
                    .invoke(unsafe, field)).longValue();
        }

        putObjectVolatile.invoke(unsafe, base, Long.valueOf(offset), replacement);

        // Verify the physical field storage through Unsafe itself. Field.get()
        // may use a cached reflection accessor for a final field and is not a
        // reliable read-back after low-level mutation on every Java 8 build.
        Object actual = unsafeClass.getMethod("getObjectVolatile",
                Object.class, Long.TYPE).invoke(unsafe, base, Long.valueOf(offset));
        if (actual != replacement) {
            throw new IllegalStateException(
                    "Unsafe write did not update final field storage "
                            + field.getDeclaringClass().getName() + "." + field.getName());
        }
    }

    public static boolean isRegistered() {
        return registered;
    }
}
