package at.jku.ssw.lua.utils;

import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import at.jku.ssw.lua.parsing.LuaLexer;
import at.jku.ssw.lua.parsing.LuaParsingException;
import at.jku.ssw.lua.types.*;

public class BcOpUtils {
    public static Object resolveMetaUnary(String opMetaName, Object obj, DynamicObjectLibrary lib) {
        return obj instanceof LuaMetaObject m && m.hasMetatable() && m.getMetatable().containsKey(opMetaName, lib)
                        ? m.getMetatable().readHashValue(opMetaName, lib)
                        : null;
    }

    public static Object resolveMetaBinary(String opMetaName, Object left, Object right, DynamicObjectLibrary lib) {
        Object callable = null;
        if (left instanceof LuaTable lm && lm.hasMetatable() && lm.getMetatable().containsKey(opMetaName, lib)) {
            callable = lm.getMetatable().readHashValue(opMetaName, lib);
        } else if (hasMeta(opMetaName, left, lib)) {
            callable = ((LuaMetaObject) left).getMetatable().readHashValue(opMetaName, lib);
        } else if (right instanceof LuaTable rm && rm.hasMetatable() && rm.getMetatable().containsKey(opMetaName, lib)) {
            callable = rm.getMetatable().readHashValue(opMetaName, lib);
        } else if (hasMeta(opMetaName, right, lib)) {
            callable = ((LuaMetaObject) right).getMetatable().readHashValue(opMetaName, lib);
        }
        return callable;
    }

    @CompilerDirectives.TruffleBoundary
    private static boolean hasMeta(String opMetaName, Object val, DynamicObjectLibrary lib) {
        return val instanceof LuaMetaObject v && LuaMetaObject.hasMetatable(v) && LuaMetaObject.getMetatable(v).containsKey(opMetaName, lib);
    }

    public static Object adjustToOneValue(Object multival) {
        return multival instanceof Object[] arr
                        ? arr.length > 0 ? arr[0] : null
                        : multival;
    }

    public static boolean isTruthy(Object value) {
        return value != null || !(value instanceof Boolean b) || b.booleanValue();
    }

    public static boolean possiblyNumCoercibleBinary(Object left, Object right) {
        return (left instanceof Number || left instanceof String) && (right instanceof Number || right instanceof String);
    }

    public static Number tryCoerceToNumber(Object maybeNum) {
        return maybeNum instanceof Number n ? n
                        : maybeNum instanceof String s ? coerceStringToNumber(s)
                                        : null;
    }

    @CompilerDirectives.TruffleBoundary
    public static Number coerceStringToNumber(String maybeNum) {
        try {
            if (maybeNum.startsWith("-")) {
                LuaLexer.NumberParseResult res = LuaLexer.parseNumber(maybeNum.substring(1));
                return res.lVal() == -1
                                ? -res.dVal() // this is a double
                                : -res.lVal(); // this is a long
            } else {
                LuaLexer.NumberParseResult res = LuaLexer.parseNumber(maybeNum);
                return res.lVal() == -1
                                ? res.dVal() // this is a double
                                : res.lVal(); // this is a long
            }
        } catch (LuaParsingException ignore) {
            return null;
        }
    }

    @CompilerDirectives.TruffleBoundary
    public static String luaTypeOf(Object obj) {
        return switch (obj) {
            case null -> "__java_null__";
            case LuaNil ignore -> "nil";
            case Boolean ignore -> "boolean";
            case Long ignore -> "number";
            case Double ignore -> "number";
            case String ignore -> "string";
            case LuaTable ignored -> "table";
            case LuaFunction ignore -> "function";
            // case LuaCoroutine ignored -> "thread";
            case Object[] ignored -> "__multivalue__";
            default -> unknownTypeOf(obj);
        };
    }

    @CompilerDirectives.TruffleBoundary
    private static String unknownTypeOf(Object obj) {
        return "__unknown_type_[%s]__".formatted(obj.getClass().getName());
    }

    public static boolean isIntCoercible(Number number) {
        return number != null && (number instanceof Long || number instanceof Double d && d.doubleValue() == d.longValue());
    }

    public static boolean isIntCoercible(double number) {
        return number == (long) number;
    }

    /*
     * Utility methods
     */
    public static Object tryCoerceKey(Object key) {
        return key instanceof Double d && d.doubleValue() == d.longValue() ? d.longValue() : key;
    }

    public static long extractIntegerArg(Object arg, int argNo, String funcName) {
        return extractIntegerArg(arg, null, argNo, funcName);
    }

    public static long extractIntegerArg(Object arg, long defaultVal, int argNo, String funcName) {
        return extractIntegerArg(arg, () -> defaultVal, argNo, funcName);
    }

    public static long extractIntegerArg(Object arg, LongSupplier defaultVal, int argNo, String funcName) {
        return switch (arg) {
            case Long l -> l;
            case Double d -> {
                if (d.longValue() != d.doubleValue()) {
                    throw LuaError.argumentError(argNo, funcName, "number has no integer representation");
                }
                yield d.longValue();
            }
            case String s -> switch (tryCoerceToNumber(s)) {
                case Long l -> l;
                case Double d -> {
                    if (d.longValue() != d.doubleValue()) {
                        throw LuaError.argumentError(argNo, funcName, "number has no integer representation");
                    }
                    yield d.longValue();
                }
                case null, default ->
                    throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
            };
            case LuaNil ignored -> {
                if (defaultVal == null) {
                    throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
                }
                yield defaultVal.getAsLong();
            }
            default ->
                throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
        };
    }

    public static double extractDoubleArg(Object arg, int argNo, String funcName) {
        return extractDoubleArg(arg, null, argNo, funcName);
    }

    public static double extractDoubleArg(Object arg, double defaultVal, int argNo, String funcName) {
        return extractDoubleArg(arg, () -> defaultVal, argNo, funcName);
    }

    public static double extractDoubleArg(Object arg, DoubleSupplier defaultVal, int argNo, String funcName) {
        return switch (arg) {
            case Long l -> l;
            case Double d -> d;
            case String s -> switch (tryCoerceToNumber(s)) {
                case Long l -> l;
                case Double d -> d;
                case null, default ->
                    throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
            };
            case LuaNil ignored -> {
                if (defaultVal == null) {
                    throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
                }
                yield defaultVal.getAsDouble();
            }
            default ->
                throw LuaError.argumentError(argNo, funcName, "number expected, got %s".formatted(luaTypeOf(arg)));
        };
    }

    @CompilerDirectives.TruffleBoundary
    public static LuaError lError(String fmt, Object... args) throws LuaError {
        throw new LuaError(fmt.formatted(args));
    }

    @CompilerDirectives.TruffleBoundary
    public static LuaError lError(String msg) throws LuaError {
        throw new LuaError(msg);
    }
}
