package at.jku.ssw.lua.utils;

import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.object.PropertyMap;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class DynObjReflectionHacks {
    private static Class<?> TRIE_PROPERTY_MAP_CLASS;

    private static final MethodHandle MH_MAP_HEAD;
    private static final MethodHandle MH_GET_ENTRY;
    private static final MethodHandle MH_GET_KEY;
    private static final MethodHandle MH_GET_NEXT_KEY;

    /*-
    private static final Field MAP_HEAD;
    private static final Method GET_ENTRY;
    private static final Method GET_KEY;
    private static final Method GET_NEXT_KEY;
     */

    static {
        try {
            TRIE_PROPERTY_MAP_CLASS = DynObjReflectionHacks.class.getClassLoader().loadClass("com.oracle.truffle.object.TriePropertyMap");
            var linkedMapEntryClass = TRIE_PROPERTY_MAP_CLASS.getDeclaredClasses()[0];
            MethodHandles.Lookup mapLookup = MethodHandles.privateLookupIn(TRIE_PROPERTY_MAP_CLASS, MethodHandles.lookup());
            MH_MAP_HEAD = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredField("head"));
            MH_GET_ENTRY = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("getEntry", Object.class));
            MH_GET_KEY = toMethodHandle(mapLookup, linkedMapEntryClass.getDeclaredMethod("getKey"));
            MH_GET_NEXT_KEY = toMethodHandle(mapLookup, linkedMapEntryClass.getDeclaredMethod("getNextKey"));

            /*-
            MAP_HEAD = TRIE_PROPERTY_MAP_CLASS.getDeclaredField("head");
            GET_ENTRY = TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("getEntry", Object.class);
            GET_KEY = linkedMapEntryClass.getDeclaredMethod("getKey");
            GET_NEXT_KEY = linkedMapEntryClass.getDeclaredMethod("getNextKey");
             */
        } catch (ReflectiveOperationException | ArrayIndexOutOfBoundsException e) {
            throw new RuntimeException(e);
        }
    }

    private static MethodHandle toMethodHandle(MethodHandles.Lookup privateLookup, Field f) throws NoSuchFieldException, IllegalAccessException {
        var headHandle = privateLookup.findGetter(
                f.getDeclaringClass(),
                f.getName(),
                f.getType()
        );
        return headHandle.asType(headHandle.type().erase());
    }

    private static MethodHandle toMethodHandle(MethodHandles.Lookup privateLookup, Method m) throws NoSuchMethodException, IllegalAccessException {
        var handle = privateLookup.findVirtual(
                m.getDeclaringClass(),
                m.getName(),
                MethodType.methodType(m.getReturnType(), m.getParameterTypes())
        );
        return handle.asType(handle.type().erase());
    }

    @CompilerDirectives.TruffleBoundary
    public static Object getFirstKey(PropertyMap map) {
        assertMapType(map);
        try {
            // return GET_KEY.invoke(MAP_HEAD.get(map));
            return MH_GET_KEY.invokeExact(MH_MAP_HEAD.invokeExact((Object) map));
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    @CompilerDirectives.TruffleBoundary
    public static Object getNextProperty(PropertyMap map, Object key) {
        assert map.containsKey(key);
        assertMapType(map);
        try {
            // return GET_NEXT_KEY.invoke(GET_ENTRY.invoke(map, key));
            return MH_GET_NEXT_KEY.invokeExact(MH_GET_ENTRY.invokeExact((Object) map, key));
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    private static void assertMapType(PropertyMap map) {
        if (!TRIE_PROPERTY_MAP_CLASS.isAssignableFrom(map.getClass())) {
            throw new RuntimeException("unexpected map type " + map.getClass().getName());
        }
    }
}
