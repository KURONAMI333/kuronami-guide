package com.kuronami.guide.api;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.Deque;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * API boundary: public signatures of the API packages must not mention internal
 * {@code com.kuronami.guide} types outside {@code .api} (the "no internal types"
 * rule, checked by reflection). Covers every public member of every public class
 * in {@code com.kuronami.guide.api} and {@code api.client}, including nested
 * generic arguments.
 */
class GuideApiBoundaryTest {

    private static final Class<?>[] API_TYPES = {
        GuideApi.class,
        EventSpec.class,
        GuideConditionType.class,
        GuideField.class,
        GuideProgress.class,
        GuideRewardType.class,
        GuideTaskType.class,
        GuideTypeFields.class,
        PartDataProvider.class,
        PartDataContext.class,
        ProgressEvent.class,
        ReaderSpec.class,
        StageView.class,
        StateContext.class,
        StateReader.class,
        com.kuronami.guide.api.client.GuideClientApi.class,
        com.kuronami.guide.api.client.PagePart.class,
        com.kuronami.guide.api.client.PartContext.class,
    };

    private static boolean isForbidden(Type type) {
        if (type instanceof Class<?> cls) {
            if (cls.isArray()) {
                return isForbidden(cls.getComponentType());
            }
            return cls.getName().startsWith("com.kuronami.guide.")
                && !cls.getName().startsWith("com.kuronami.guide.api.");
        }
        if (type instanceof ParameterizedType pt) {
            if (isForbidden(pt.getRawType())) {
                return true;
            }
            for (Type arg : pt.getActualTypeArguments()) {
                if (isForbidden(arg)) {
                    return true;
                }
            }
            return false;
        }
        if (type instanceof WildcardType wt) {
            for (Type bound : wt.getUpperBounds()) {
                if (isForbidden(bound)) {
                    return true;
                }
            }
            for (Type bound : wt.getLowerBounds()) {
                if (isForbidden(bound)) {
                    return true;
                }
            }
            return false;
        }
        if (type instanceof TypeVariable<?> tv) {
            for (Type bound : tv.getBounds()) {
                if (isForbidden(bound)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void checkType(Type type, String where) {
        if (isForbidden(type)) {
            fail("Internal type leaks into the API: " + where + " -> " + type.getTypeName());
        }
    }

    private static void checkClass(Class<?> cls) {
        Deque<Type> targets = new ArrayDeque<>();
        targets.add(cls);
        while (!targets.isEmpty()) {
            Type current = targets.poll();
            Class<?> raw = current instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> c
                ? c
                : (current instanceof Class<?> c ? c : null);
            if (raw == null || !raw.getName().startsWith("com.kuronami.guide.api.")) {
                continue;
            }
            for (Method m : raw.getDeclaredMethods()) {
                if (!Modifier.isPublic(m.getModifiers())) {
                    continue;
                }
                checkType(m.getReturnType(), raw.getSimpleName() + "." + m.getName() + " return");
                for (Type p : m.getGenericParameterTypes()) {
                    checkType(p, raw.getSimpleName() + "." + m.getName() + " parameter");
                }
                for (Type e : m.getGenericExceptionTypes()) {
                    checkType(e, raw.getSimpleName() + "." + m.getName() + " throws");
                }
            }
            for (Field f : raw.getDeclaredFields()) {
                if (!Modifier.isPublic(f.getModifiers())) {
                    continue;
                }
                checkType(f.getGenericType(), raw.getSimpleName() + "." + f.getName() + " field");
            }
            for (Constructor<?> c : raw.getDeclaredConstructors()) {
                if (!Modifier.isPublic(c.getModifiers())) {
                    continue;
                }
                for (Type p : c.getGenericParameterTypes()) {
                    checkType(p, raw.getSimpleName() + " constructor parameter");
                }
            }
            for (Type iface : raw.getGenericInterfaces()) {
                checkType(iface, raw.getSimpleName() + " implements");
                targets.add(iface);
            }
            Type sup = raw.getGenericSuperclass();
            if (sup != null) {
                checkType(sup, raw.getSimpleName() + " extends");
                targets.add(sup);
            }
            for (Class<?> nested : raw.getDeclaredClasses()) {
                if (nested.getName().startsWith("com.kuronami.guide.api.")) {
                    targets.add(nested);
                }
            }
        }
    }

    @Test
    void noInternalTypeInApiSignatures() {
        for (Class<?> cls : API_TYPES) {
            checkClass(cls);
        }
    }
}
