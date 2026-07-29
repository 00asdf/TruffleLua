package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.LuaBytecodeParser;
import at.jku.ssw.lua.parsing.LuaParsingException;
import at.jku.ssw.lua.types.*;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleStackTrace;
import com.oracle.truffle.api.TruffleStackTraceElement;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeLocal;
import com.oracle.truffle.api.object.DynamicObjectLibrary;
import com.oracle.truffle.object.PropertyMap;
import com.oracle.truffle.object.ShapeBasic;

import java.io.IOException;
import java.lang.invoke.*;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.*;

public class LGlobals {

    public static LuaFunction pcall_(LuaLanguage lang, Object env) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginTryCatch();
            // try: return true, arg0(...)
            b.beginReturn();
            b.beginPackAsMultivalue();
            b.emitLoadConstant(true);
            b.beginFunctionCall("call.pcallFunc");
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endFunctionCall();
            b.endPackAsMultivalue();
            b.endReturn();
            // catch: return false, objectOf(currentError)
            b.beginBlock();
            b.beginReturn();
            b.beginPackAsMultivalue();
            b.emitLoadConstant(false);
            b.beginGetErrorObject();
            b.emitLoadException();
            b.endGetErrorObject();
            b.endPackAsMultivalue();
            b.endReturn();
            b.endBlock();
            b.endTryCatch();
            b.endRoot().setConstants(false, 2, true, env, "pcall");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction rawget_(LuaLanguage lang, Object env) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginRawTableAccess("bad argument #1 to 'rawget' (table expected, got %s)");
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endRawTableAccess();
            b.endRoot().setConstants(false, 2, false, env, "rawget");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction rawset_(LuaLanguage lang, Object env) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginRawTableStore("bad argument #1 to 'rawset' (table expected, got %s)");
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.endRawTableStore();
            b.endRoot().setConstants(false, 3, false, env, "rawset");
        }).getNode(0).wrapNoCaptures();
    }

    public static Object select(Object idx, Object[] target) {
        if ("#".equals(idx)) {
            return (long) target.length;
        }
        long i = extractIntegerArg(idx, 1, "select");
        if (i < 1 || i > target.length) {
            return NIL;
        }
        return target[(int) (i - 1)];
    }

    public static Object getmetatable(Object obj, DynamicObjectLibrary lib) {
        if (!(obj instanceof LuaMetaObject mobj)) {
            return NIL;
        }
        LuaTable mtbl = mobj.getMetatable();
        Object metameta = mtbl.readHashValue("__metatable", lib);
        return metameta == NIL ? mtbl : metameta;
    }

    public static LuaFunction ipairs_(LuaLanguage lang) {
        var inext = LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            var nuKey = b.createLocal(); // local nuKey = lastKey + 1
            b.beginStoreLocal(nuKey);
            b.beginAdd();
            b.emitLoadArgument(1);
            b.emitLoadConstant(1L);
            b.endAdd();
            b.endStoreLocal();
            var nuVal = b.createLocal(); // local nuVal = tbl[nuKey]
            b.beginStoreLocal(nuVal);
            b.beginIndexedAccess(true);
            b.emitLoadArgument(0);
            b.emitLoadLocal(nuKey);
            b.endIndexedAccess();
            b.endStoreLocal();
            b.beginIfThen(); // if nuVal == nil then return nil end
            b.beginEquals();
            b.emitLoadLocal(nuVal);
            b.emitLoadConstant(NIL);
            b.endEquals();
            b.beginReturn();
            b.emitLoadConstant(NIL);
            b.endReturn();
            b.endIfThen();
            b.beginReturn(); // return nuKey, nuVal
            b.beginPackAsMultivalue();
            b.emitLoadLocal(nuKey);
            b.emitLoadLocal(nuVal);
            b.endPackAsMultivalue();
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, NIL, "inext");
        }).getNode(0).wrapNoCaptures();

        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginPackAsMultivalue();
            b.emitLoadConstant(inext);
            b.emitLoadArgument(0);
            b.emitLoadConstant(0L);
            b.endPackAsMultivalue();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, NIL, "pairs");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaTable setmetatable(Object obj, Object meta) {
        if (!(obj instanceof LuaTable tbl)) {
            throw new LuaError("bad argument #1 to 'setmetatable' (table expected, got %s)".formatted(luaTypeOf(obj)));
        }
        if (!(meta instanceof LuaTable mtbl)) {
            throw new LuaError("bad argument #2 to 'setmetatable' (nil or table expected, got %s)".formatted(luaTypeOf(meta)));
        }
        tbl.metatable = mtbl;
        return tbl;
    }

    public static String tostring(Object obj) {
        // TODO enable meta
        return switch (obj) {
            case LuaNil ignored -> "nil";
            case String s -> s;
            case Long l -> l.toString();
            case Double d -> doubleToString(d);
            case Boolean b -> b.toString();
            case null, default -> luaTypeOf(obj) + ": 0x" + Integer.toHexString(obj.hashCode());
        };
    }

    @TruffleBoundary
    private static String doubleToString(double d) {
        return Double.toString(d);
    }

    public static Object tonumber(Object obj) {
        return switch (obj) {
            case Number n -> n;
            case String s -> {
                var coercionRes = coerceStringToNumber(s);
                yield coercionRes == null ? NIL : coercionRes;
            }
            case null, default -> NIL;
        };
    }

    @TruffleBoundary
    public static void print(Object... elements) {
        if (elements.length == 0) {
            System.out.println();
        } else if (elements.length == 1) {
            System.out.println(elements[0]);
        } else {
            System.out.println(Arrays.stream(elements).map(LGlobals::tostring).collect(Collectors.joining("\t")));
        }
    }

    // ((LuaTable) elements[1]).getShape().getKeyList().stream().map(k -> "k=%s, v.key#=%s".formatted(k, ((LuaTable) ((LuaTable) elements[1]).readHashValue(k, DynamicObjectLibrary.getUncached())).readHashValue("key", DynamicObjectLibrary.getUncached()))).toList()
    public static List<String> keyValString(LuaTable tbl) {
        return tbl.getShape().getKeyList().stream().map(k -> "k=%s, v=%s".formatted(k, tbl.readHashValue(k, DynamicObjectLibrary.getUncached()))).toList();
    }

    public static String type(Object elem) {
        return luaTypeOf(elem);
    }

    public static void error(Object msg) {
        throw new LuaError(msg);
    }

    // TODO add chunkname and mode
    public static LuaFunction load_(LuaLanguage lang, Object env) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinLanguageQuintFunction(lang, LGlobals::__internalLoad__);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.emitLoadArgument(3);
            b.endBuiltinLanguageQuintFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 4, false, env, "load");
        }).getNode(0).wrapNoCaptures();
    }


    public static Object[] next(Object objTable, Object objKey) {
        if (!(objTable instanceof LuaTable tbl)) {
            throw new LuaError("bad argument #1 to 'next' (table expected, got %s)".formatted(luaTypeOf(objTable)));
        }
        if (!(tbl.getShape() instanceof ShapeBasic shape)) {
            throw new RuntimeException("unexpected type " + tbl.getShape().getClass().getName());
        }
        PropertyMap propertyMap = shape.getPropertyMap();
        if (propertyMap.isEmpty()) {
            return new Object[]{NIL, NIL};
        }
        Object nextKey;
        if (objKey == NIL) {
            nextKey = DynObjReflectionHacks.getFirstKey(propertyMap);
        } else {
            if (!propertyMap.containsKey(objKey)) {
                // TODO look up the correct error behavior here!!!
                throw new LuaError("bad argument #2 to 'next' (the given table does not contain the key '%s')"
                        .formatted(tostring(objKey)));
            }
            nextKey = DynObjReflectionHacks.getNextProperty(propertyMap, objKey);
        }
        nextKey = nextKey == null ? NIL : nextKey;
        var nextVal = nextKey != NIL && propertyMap.containsKey(nextKey)
                ? propertyMap.get(nextKey).get(tbl, shape) : NIL;
        return new Object[]{nextKey, nextVal};
    }

    public static LuaFunction pairs_(LuaLanguage lang, LuaFunction next) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(tbl -> {
                if (tbl instanceof LuaMetaObject metaObj && metaObj.hasMetatable() &&
                        DynamicObjectLibrary.getUncached().containsKey(metaObj.getMetatable(), "__pairs")) {
                    Object result = LuaBytecodeRootNode.FunctionCall.doGeneral(
                            DynamicObjectLibrary.getUncached().getOrDefault(metaObj.getMetatable(), "__pairs", NIL),
                            tbl
                    );
                    if (result instanceof Object[] arr) {
                        return new Object[]{
                                arr.length > 0 ? arr[0] : NIL,
                                arr.length > 1 ? arr[1] : NIL,
                                arr.length > 2 ? arr[2] : NIL
                        };
                    } else {
                        return new Object[]{result, NIL, NIL};
                    }
                } else {
                    return new Object[]{next, tbl, NIL};
                }
            });
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, NIL, "pairs");
        }).getNode(0).wrapNoCaptures();
    }

    public static Object[] luaAssert(Object[] params) {
        if (params.length == 0) {
            throw new LuaError("bad argument #1 to 'assert' (value expected)");
        }
        Object truthyness = params[0];
        if (truthyness == NIL || truthyness instanceof Boolean b && !b) {
            throw new LuaError(params.length > 1 ? tostring(params[1]) : "assertion failed!");
        }
        return params;
    }

    public static boolean rawequal(Object x, Object y) {
        return switch (x) {
            case Long lx -> y instanceof Long ly
                    ? lx.longValue() == ly.longValue()
                    : y instanceof Double dy
                      ? lx.doubleValue() == dy.doubleValue()
                      : false;
            case Double dx -> y instanceof Number ny
                    ? dx.doubleValue() == ny.doubleValue()
                    : false;
            case String sx -> y instanceof String sy
                    ? sx.equals(sy)
                    : false;
            case null, default -> x == y;
        };
    }

    // TODO use loadfile instead
    public static LuaFunction dofile_(LuaLanguage lang) {
        // take the env of the calling function
        final Object upEnv;
        List<TruffleStackTraceElement> luaTrace = TruffleStackTrace.getStackTrace(new LuaError(NIL));
        if (luaTrace.size() > 1 && luaTrace.get(luaTrace.size() - 2).getTarget().getRootNode() instanceof LuaBytecodeRootNode caller) {
            upEnv = caller.getEnv();
        } else {
            upEnv = NIL;
        }
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            BytecodeLocal ldRes = b.createLocal();
            b.beginStoreLocal(ldRes); // local ldRes = asArray(load(READFILE(filename)))
            b.beginPackAsMultivalue();
            b.beginBuiltinBiFunction((filename, code) -> __internalLoad__(lang, code, filename, NIL, upEnv));
            b.emitLoadArgument(0);
            b.beginBuiltinFunction(filename -> {
                if (!(filename instanceof String s)) {
                    // TODO execute stdin if no filename
                    throw new LuaError("bad argument #1 to 'dofile' (String expected, got '%s')".formatted(luaTypeOf(filename)));
                }
                try {
                    return Files.readString(Path.of(s));
                } catch (IOException e) {
                    throw new LuaError("error reading file '%s'".formatted(s));
                }
            });
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endBuiltinBiFunction();
            b.endPackAsMultivalue();
            b.endStoreLocal();

            b.beginIfThen(); // if not ldRes[0] then error(ldRes[1]) end
            b.beginNot();
            b.beginTryExtractSingleFromMultiValue(0);
            b.emitLoadLocal(ldRes);
            b.endTryExtractSingleFromMultiValue();
            b.endNot();
            b.beginThrowLuaError();
            b.beginTryExtractSingleFromMultiValue(1);
            b.emitLoadLocal(ldRes);
            b.endTryExtractSingleFromMultiValue();
            b.endThrowLuaError();
            b.endIfThen();

            b.beginReturn(); // return ldRes[0]()
            b.beginFunctionCall("call.load");
            b.beginTryExtractSingleFromMultiValue(0);
            b.emitLoadLocal(ldRes);
            b.endTryExtractSingleFromMultiValue();
            b.endFunctionCall();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, upEnv, "dofile");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction require_(LuaLanguage lang, LuaTable env, DynamicObjectLibrary lib) {
        LuaTable customEnv = lang.createTable();
        customEnv.writeHashEntry("loaded", ((LuaTable) env.readHashValue("package", lib)).readHashValue("loaded", lib), lib);
        customEnv.writeHashEntry("searchers", ((LuaTable) env.readHashValue("package", lib)).readHashValue("searchers", lib), lib);
        customEnv.writeHashEntry("pairs", env.readHashValue("pairs", lib), lib);
        customEnv.writeHashEntry("print", env.readHashValue("print", lib), lib);
        // TODO for-loop
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, new LuaBytecodeParser(lang, "require.lua", """
                        local function internalRequire(modname)
                            local pkg = loaded[modname]
                            if pkg ~= nil then
                                return pkg
                            end
                            for i = 1, #searchers do
                                local loader, ldrData = searchers[i](modname)
                                if loader ~= nil then
                                    pkg = loader(modname, ldrData)
                                    if pkg == nil then
                                        loaded[modname] = true
                                        return true
                                    else
                                        loaded[modname] = pkg
                                        return pkg
                                    end
                                end
                            end
                            error("could not find module "..modname)
                        end
                        """, customEnv)).getNode(1)
                .setConstants(false, 1, false, customEnv, "require")
                .wrapNoCaptures();
    }


    private static class DynObjReflectionHacks {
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

    public static Object __internalLoad__(Object pLang, Object chunk, Object chunkname, Object mode, Object env) {
        assert env != null;
        if (!(pLang instanceof LuaLanguage lang)) {
            throw new IllegalStateException("this should be impossible");
        }
        if (!(chunk instanceof String s)) {
            // TODO allow chunk to be a function that incrementally loads the code
            throw new LuaError("bad argument #1 to 'load' (string expected, got %s)".formatted(luaTypeOf(chunk)));
        }
        if (env == NIL) {
            // take the env of the calling function if no env was provided
            List<TruffleStackTraceElement> luaTrace = TruffleStackTrace.getStackTrace(new LuaError(NIL));
            if (luaTrace.size() > 1 && luaTrace.get(luaTrace.size() - 2).getTarget().getRootNode() instanceof LuaBytecodeRootNode caller) {
                env = caller.getEnv();
            }
        }
        try {
            return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, new LuaBytecodeParser(lang, "__load(" + chunkname + ")__", s, env)).getNode(0)
                    .setConstants(false, 1, true, env, "load")
                    .wrapNoCaptures();
        } catch (LuaParsingException e) {
            return new Object[]{false, e.getMessage()};
        }
    }
}
