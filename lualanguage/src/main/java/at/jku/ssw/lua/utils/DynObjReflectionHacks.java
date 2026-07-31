package at.jku.ssw.lua.utils;

import com.oracle.truffle.object.PropertyMap;

import java.lang.invoke.*;
import java.lang.reflect.Field;
import java.util.function.BiFunction;
import java.util.function.Function;

public final class DynObjReflectionHacks {
    private static Class<?> TRIE_PROPERTY_MAP_CLASS;

    private static Field HEAD_FIELD;

    // private static Function<Object, Object> GET_MAP_HEAD;
    private static Function<Object, Object> GET_KEY;
    private static BiFunction<PropertyMap, Object, Object> GET_ENTRY;
    private static Function<Object, Object> GET_NEXT_KEY;

    static {
        try {
            // do the reflection
            TRIE_PROPERTY_MAP_CLASS = DynObjReflectionHacks.class.getClassLoader().loadClass("com.oracle.truffle.object.TriePropertyMap");
            HEAD_FIELD = TRIE_PROPERTY_MAP_CLASS.getDeclaredField("head");
            HEAD_FIELD.setAccessible(true);
            var getEntryMethod = TRIE_PROPERTY_MAP_CLASS.getDeclaredMethod("getEntry", Object.class);
            getEntryMethod.setAccessible(true);
            var linkedMapEntryClass = TRIE_PROPERTY_MAP_CLASS.getDeclaredClasses()[0];
            var getKeyMethod = linkedMapEntryClass.getDeclaredMethod("getKey");
            getKeyMethod.setAccessible(true);
            var getNextKeyMethod = linkedMapEntryClass.getDeclaredMethod("getNextKey");
            getNextKeyMethod.setAccessible(true);

            // cook the lambdas
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(TRIE_PROPERTY_MAP_CLASS, MethodHandles.lookup());
            // TODO lambdafy field access
            // GET_MAP_HEAD = createGetter(lookup, lookup.unreflectGetter(HEAD_FIELD));
            GET_ENTRY = createMethodCall(lookup, lookup.unreflect(getEntryMethod));
            GET_KEY = createGetter(lookup, lookup.unreflect(getKeyMethod));
            GET_NEXT_KEY = createGetter(lookup, lookup.unreflect(getNextKeyMethod));
        } catch (ReflectiveOperationException | ArrayIndexOutOfBoundsException e) {
            throw new RuntimeException(e);
        }
    }

    public static Object getFirstKey(PropertyMap map) {
        assertType(map);
        try {
            return GET_KEY.apply(HEAD_FIELD.get(map));
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        // return GET_KEY.apply(GET_MAP_HEAD.apply(map));
    }

    public static Object getNextProperty(PropertyMap map, Object key) {
        assert map.containsKey(key);
        assertType(map);
        return GET_NEXT_KEY.apply(GET_ENTRY.apply(map, key));
    }

    private static void assertType(PropertyMap map) {
        if (!TRIE_PROPERTY_MAP_CLASS.isAssignableFrom(map.getClass())) {
            throw new RuntimeException("unexpected map type " + map.getClass().getName());
        }
    }

    private static <P, R> Function<P, R> createGetter(final MethodHandles.Lookup lookup, final MethodHandle getter) {
        try {
            final CallSite site = LambdaMetafactory.metafactory(lookup, // MethodHandles.Lookup
                    "apply", // Name of lambda method from interface
                    // (Function.class) in our case
                    MethodType.methodType(Function.class), // MethodType of interface
                    getter.type().erase(), // Signature of method Function.apply after type erasure
                    getter, // MethodHandle
                    getter.type()); //Actual signature of getter
            return (Function<P, R>) site.getTarget().invokeExact();
        } catch (final Exception e) {
            throw new RuntimeException(e);
        } catch (final Throwable e) {
            throw new Error(e);
        }
    }

    private static <P1, P2, R> BiFunction<P1, P2, R> createMethodCall(final MethodHandles.Lookup lookup, final MethodHandle method) {
        try {
            final CallSite site = LambdaMetafactory.metafactory(lookup, // MethodHandles.Lookup
                    "apply", // Name of lambda method from interface
                    // (BiFunction.class) in our case
                    MethodType.methodType(BiFunction.class), // MethodType of interface
                    method.type().erase(), //Signature of method Function.apply after type erasure
                    method, // MethodHandle
                    method.type()); //Actual signature of method
            return (BiFunction<P1, P2, R>) site.getTarget().invokeExact();
        } catch (final Exception e) {
            throw new RuntimeException(e);
        } catch (final Throwable e) {
            throw new Error(e);
        }
    }
}
