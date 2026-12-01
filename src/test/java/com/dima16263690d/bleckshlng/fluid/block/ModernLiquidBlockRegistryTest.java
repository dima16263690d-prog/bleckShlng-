package com.dima16263690d.bleckshlng.fluid.block;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.Test;

import static org.junit.Assert.assertSame;

/** Verifies the Java 8 final-field write used during liquid registry bootstrap. */
public class ModernLiquidBlockRegistryTest {
    private static final class StaticFixture {
        private static final Object VALUE = new Object();

        private static Object readValue() {
            return VALUE;
        }
    }

    private static final class InstanceFixture {
        private final Object value = new Object();

        private Object readValue() {
            return value;
        }
    }

    @Test
    public void replacesInitializedStaticFinalReference() throws Exception {
        Field field = StaticFixture.class.getDeclaredField("VALUE");
        field.setAccessible(true);

        Object replacement = new Object();
        writeFinalObjectField(field, null, replacement);

        assertSame(replacement, StaticFixture.readValue());
    }

    @Test
    public void replacesFinalInstanceReference() throws Exception {
        InstanceFixture fixture = new InstanceFixture();
        Field field = InstanceFixture.class.getDeclaredField("value");
        field.setAccessible(true);

        Object replacement = new Object();
        writeFinalObjectField(field, fixture, replacement);

        assertSame(replacement, fixture.readValue());
    }

    private static void writeFinalObjectField(Field field, Object owner,
                                              Object replacement) throws Exception {
        Method writer = ModernLiquidBlockRegistry.class.getDeclaredMethod(
                "writeFinalObjectField", Field.class, Object.class, Object.class);
        writer.setAccessible(true);
        writer.invoke(null, field, owner, replacement);
    }
}
