package com.kuronami.guide.api;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * API boundary: public signatures of the API packages must not mention internal
 * {@code com.kuronami.guide} types outside {@code .api} (the "no internal types"
 * rule, checked by reflection). Covers every public member of every class found by
 * scanning {@code com.kuronami.guide.api} (including {@code api.client} and nested
 * classes), including nested generic arguments — so a new API class is checked
 * without anyone remembering to list it here.
 */
class GuideApiBoundaryTest {

    /** Every class on the classpath under {@code com.kuronami.guide.api}, loaded without initializing it. */
    private static List<Class<?>> scanApiTypes() {
        String pkg = "com.kuronami.guide.api";
        String path = pkg.replace('.', '/');
        Set<String> names = new TreeSet<>();
        try {
            Enumeration<URL> roots = Thread.currentThread().getContextClassLoader().getResources(path);
            while (roots.hasMoreElements()) {
                URL url = roots.nextElement();
                if ("file".equals(url.getProtocol())) {
                    collectFromDir(new File(url.toURI()), pkg, names);
                } else if ("jar".equals(url.getProtocol())) {
                    collectFromJar(url, path, names);
                }
            }
        } catch (Exception ex) {
            fail("the api package could not be scanned: " + ex);
        }
        if (!names.contains("com.kuronami.guide.api.GuideApi") || names.size() < 10) {
            fail("the api package scan found too little to check (a vacuous pass proves nothing): " + names);
        }
        List<Class<?>> types = new ArrayList<>();
        for (String name : names) {
            try {
                types.add(Class.forName(name, false, GuideApiBoundaryTest.class.getClassLoader()));
            } catch (ClassNotFoundException | LinkageError ex) {
                fail("api class " + name + " could not be loaded: " + ex);
            }
        }
        return types;
    }

    private static void collectFromDir(File dir, String pkg, Set<String> names) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                collectFromDir(file, pkg + "." + file.getName(), names);
            } else if (file.getName().endsWith(".class")) {
                names.add(pkg + "." + file.getName().substring(0, file.getName().length() - ".class".length()));
            }
        }
    }

    private static void collectFromJar(URL url, String path, Set<String> names) throws Exception {
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String entry = entries.nextElement().getName();
                if (entry.startsWith(path + "/") && entry.endsWith(".class")) {
                    names.add(entry.substring(0, entry.length() - ".class".length()).replace('/', '.'));
                }
            }
        }
    }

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
        for (Class<?> cls : scanApiTypes()) {
            checkClass(cls);
        }
    }
}
