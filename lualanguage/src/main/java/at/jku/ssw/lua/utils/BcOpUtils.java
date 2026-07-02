package at.jku.ssw.lua.utils;

import at.jku.ssw.lua.parsing.LuaLexer;
import at.jku.ssw.lua.parsing.LuaParsingException;
import at.jku.ssw.lua.types.LuaFunction;
import at.jku.ssw.lua.types.LuaMetaObject;
import at.jku.ssw.lua.types.LuaTable;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

public class BcOpUtils {
    public static Object resolveMetaUnary(String opMetaName, Object obj, DynamicObjectLibrary lib) {
        return obj instanceof LuaMetaObject m && m.hasMetatable() && lib.containsKey(m.getMetatable(), opMetaName)
                ? m.getMetatable().readHashValue(opMetaName, lib) : null;
    }

    public static Object resolveMetaBinary(String opMetaName, Object left, Object right, DynamicObjectLibrary lib) {
        Object callable = null;
        if (left instanceof LuaMetaObject lm && lm.hasMetatable() && lib.containsKey(lm.getMetatable(), opMetaName)) {
            callable = lm.getMetatable().readHashValue(opMetaName, lib);
        } else if (right instanceof LuaMetaObject rm && rm.hasMetatable() && lib.containsKey(rm.getMetatable(), opMetaName)) {
            callable = rm.getMetatable().readHashValue(opMetaName, lib);
        }
        return callable;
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

    public static String luaTypeOf(Object obj) {
        return switch (obj) {
            case null -> "nil";
            case Boolean ignore -> "boolean";
            case Number ignore -> "number";
            case String ignore -> "string";
            case LuaTable ignored -> "table";
            case LuaFunction ignore -> "function";
            // case LuaCoroutine ignored -> "thread";
            case Object[] ignored -> "__multivalue__";
            default -> "__unknown_type_[%s]__".formatted(obj.getClass().getName());
        };
    }

    public static boolean isIntCoercible(Number number) {
        return number != null && (number instanceof Long || number.doubleValue() == number.longValue());
    }

    /*
     * Utility methods
     */
    public static Object tryCoerceKey(Object key) {
        return key instanceof Double d && d.doubleValue() == d.longValue() ? d.longValue() : key;
    }
}
