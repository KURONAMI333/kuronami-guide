package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * L8: JSON to NBT conversion must stop at the depth cap instead of recursing until the stack blows.
 * Lives in the neoforge test source set because the common tests run without the game on the classpath.
 */
class ClientModelTagTest {

    private static Tag tagOf(JsonElement element) throws Exception {
        Class<?> node = Class.forName("com.kuronami.guide.client.ClientModel$Node");
        Method method = node.getDeclaredMethod("tagOf", JsonElement.class);
        method.setAccessible(true);
        try {
            return (Tag) method.invoke(null, element);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception exception) {
                throw exception;
            }
            throw e;
        }
    }

    @Test
    void shallowJsonStillConvertsToItsTagKind() throws Exception {
        Tag tag = tagOf(new JsonPrimitive(42));
        assertInstanceOf(IntTag.class, tag);
        assertEquals(42, ((IntTag) tag).getAsInt());
    }

    @Test
    void deeplyNestedJsonStopsAtTheDepthCapWithoutOverflowing() throws Exception {
        JsonElement element = new JsonPrimitive("leaf");
        for (int i = 0; i < 2000; i++) {
            JsonObject object = new JsonObject();
            object.add("a", element);
            element = object;
        }

        Tag tag = tagOf(element);

        int steps = 0;
        while (tag instanceof CompoundTag compound) {
            tag = compound.get("a");
            steps++;
            if (steps > 100) {
                fail("nesting was not capped");
            }
        }
        assertNotNull(tag);
        assertInstanceOf(StringTag.class, tag);
        assertEquals("", ((StringTag) tag).getAsString());
        assertTrue(steps >= 32 && steps <= 33, "cap should stop near depth 32, walked " + steps);
    }
}
