package at.jku.ssw.lua.utils;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.object.DynamicObject;

public final class DynObjReflectionHacks {
    private static final Class<?> TRIE_PROPERTY_MAP_CLASS;
    private static final Class<?> SHAPE_IMPL_CLASS;

    private static final MethodHandle MH_MAP_IS_EMPTY;
    private static final MethodHandle MH_MAP_CONTAINS_KEY;
    private static final MethodHandle MH_MAP_HEAD;
    private static final MethodHandle MH_MAP_GET_ENTRY;
    private static final MethodHandle MH_ENTRY_GET_KEY;
    private static final MethodHandle MH_ENTRY_GET_NEXT_KEY;
    private static final MethodHandle MH_SHAPE_IMPL_GET_PROPERTY_MAP;

    static {
        try {
            var ldr = DynObjReflectionHacks.class.getClassLoader();
            TRIE_PROPERTY_MAP_CLASS = ldr.loadClass("com.oracle.truffle.api.object.TriePropertyMap");
            var linkedMapEntryClass = TRIE_PROPERTY_MAP_CLASS.getDeclaredClasses()[0];
            SHAPE_IMPL_CLASS = ldr.loadClass("com.oracle.truffle.api.object.ShapeImpl");
            MethodHandles.Lookup mapLookup = MethodHandles.privateLookupIn(TRIE_PROPERTY_MAP_CLASS, MethodHandles.lookup());
            MethodHandles.Lookup shapeLookup = MethodHandles.privateLookupIn(SHAPE_IMPL_CLASS, MethodHandles.lookup());
            MH_MAP_IS_EMPTY = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("isEmpty"));
            MH_MAP_CONTAINS_KEY = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("containsKey", Object.class));
            MH_MAP_HEAD = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredField("head"));
            MH_MAP_GET_ENTRY = toMethodHandle(mapLookup, TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("getEntry", Object.class));
            MH_ENTRY_GET_KEY = toMethodHandle(mapLookup, linkedMapEntryClass.getDeclaredMethod("getKey"));
            MH_ENTRY_GET_NEXT_KEY = toMethodHandle(mapLookup, linkedMapEntryClass.getDeclaredMethod("getNextKey"));
            MH_SHAPE_IMPL_GET_PROPERTY_MAP = toMethodHandle(shapeLookup, SHAPE_IMPL_CLASS.getDeclaredMethod("getPropertyMap"));
        } catch (ReflectiveOperationException | ArrayIndexOutOfBoundsException e) {
            throw new RuntimeException(e);
        }
    }

    private static MethodHandle toMethodHandle(MethodHandles.Lookup privateLookup, Field f) throws NoSuchFieldException, IllegalAccessException {
        var headHandle = privateLookup.findGetter(
                        f.getDeclaringClass(),
                        f.getName(),
                        f.getType());
        return headHandle.asType(headHandle.type().erase());
    }

    private static MethodHandle toMethodHandle(MethodHandles.Lookup privateLookup, Method m) throws NoSuchMethodException, IllegalAccessException {
        var handle = privateLookup.findVirtual(
                        m.getDeclaringClass(),
                        m.getName(),
                        MethodType.methodType(m.getReturnType(), m.getParameterTypes()));
        return handle.asType(handle.type().erase());
    }

    @CompilerDirectives.TruffleBoundary
    public static DynObjPropertyAccessor accessor(DynamicObject obj) {
        Object shape = obj.getShape();
        if (shape == null || !SHAPE_IMPL_CLASS.isAssignableFrom(shape.getClass())) {
            throw new IllegalStateException("received unknown shape type: " + shape == null ? "null" : shape.getClass().getName());
        }
        final Object map;
        try {
            map = MH_SHAPE_IMPL_GET_PROPERTY_MAP.invokeExact(shape);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
        if (map == null || !TRIE_PROPERTY_MAP_CLASS.isAssignableFrom(map.getClass())) {
            throw new IllegalStateException("received unknown property map type: " + map == null ? "null" : map.getClass().getName());
        }
        return new DynObjPropertyAccessor(map);
    }

    public static final class DynObjPropertyAccessor {
        /**
         * This is the {@link com.oracle.truffle.api.object.TriePropertyMap} this accessor is
         * providing methods for.
         */
        private final Object map;

        private DynObjPropertyAccessor(Object map) {
            this.map = map;
        }

        @CompilerDirectives.TruffleBoundary
        public boolean isEmpty() {
            try {
                return (boolean) MH_MAP_IS_EMPTY.invokeExact(map);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @CompilerDirectives.TruffleBoundary
        public boolean containsKey(Object key) {
            try {
                return (boolean) MH_MAP_CONTAINS_KEY.invokeExact(map, key);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @CompilerDirectives.TruffleBoundary
        public Object getFirstKey() {
            try {
                return MH_ENTRY_GET_KEY.invokeExact(MH_MAP_HEAD.invokeExact(map));
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @CompilerDirectives.TruffleBoundary
        public Object getNextProperty(Object key) {
            try {
                return MH_ENTRY_GET_NEXT_KEY.invokeExact(MH_MAP_GET_ENTRY.invokeExact(map, key));
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }
}
