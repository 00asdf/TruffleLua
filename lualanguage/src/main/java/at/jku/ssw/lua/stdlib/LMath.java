package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaFunction;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeLocal;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;

public class LMath {
    public static Number abs(Object val) {
        if (val instanceof Long l) {
            return Math.abs(l);
        } else if (val instanceof Double d) {
            return Math.abs(d);
        } else {
            throw new LuaError("bad argument #1 to 'abs' (number expected, got %s)".formatted(luaTypeOf(val)));
        }
    }

    public static double cos(Object val) {
        if (val instanceof Number n) {
            return Math.cos(n.doubleValue());
        } else {
            throw new LuaError("bad argument #1 to 'cos' (number expected, got %s)".formatted(luaTypeOf(val)));
        }
    }

    public static long floor(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        } else {
            throw new LuaError("bad argument #1 to 'floor' (number expected, got %s)".formatted(luaTypeOf(val)));
        }
    }

    public static LuaFunction max_(LuaLanguage lang) {
        return createMinMax(lang, false);
    }

    public static LuaFunction min_(LuaLanguage lang) {
        return createMinMax(lang, true);
    }

    public static Number sin(Object val) {
        if (val instanceof Number n) {
            return Math.sin(n.doubleValue());
        } else {
            throw new LuaError("bad argument #1 to 'sin' (number expected, got %s)".formatted(luaTypeOf(val)));
        }
    }

    public static double sqrt(Object x) {
        if (!(x instanceof Number nx)) {
            throw new LuaError("bad argument #1 to 'sqrt' (number expected, got %s)".formatted(luaTypeOf(x)));
        }
        return Math.sqrt(nx.doubleValue());
    }


    private static LuaFunction createMinMax(LuaLanguage lang, boolean isMin) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot(); // function math.{$ min || max $}(x, ...)
            BytecodeLocal len = b.createLocal("len", ""); // local len = #...
            b.beginStoreLocal(len);
            b.beginBuiltinFunction(nums -> nums instanceof Object[] arr ? (long) arr.length : 0L);
            b.emitLoadArgument(1);
            b.endBuiltinFunction();
            b.endStoreLocal();
            BytecodeLocal i = b.createLocal("i", ""); // local i = 0
            b.beginStoreLocal(i);
            b.emitLoadConstant(0L);
            b.endStoreLocal();
            BytecodeLocal acc = b.createLocal("acc", ""); // local acc = x
            b.beginStoreLocal(acc);
            b.emitLoadArgument(0);
            b.endStoreLocal();
            /*-
             * while i < len do
             *   local cur = ...[i]
             *   if {$ acc < cur || cur < acc $} then
             *     acc = cur
             *   end
             *   i += 1
             * end
             */
            b.beginWhile(); // while i < len do --- end
            b.beginLessThan();
            b.emitLoadLocal(i);
            b.emitLoadLocal(len);
            b.endLessThan();
            b.beginBlock();
            BytecodeLocal cur = b.createLocal("cur", ""); // local cur = ...[i]
            b.beginStoreLocal(cur);
            b.beginTryRuntimeExtractSingleFromMultiValue();
            b.emitLoadArgument(1);
            b.emitLoadLocal(i);
            b.endTryRuntimeExtractSingleFromMultiValue();
            b.endStoreLocal();
            b.beginIfThen(); // if {$ cur < acc || acc < cur $} then --- end
            b.beginLessThan();
            if (isMin) {
                // min -> cur < acc
                b.emitLoadLocal(cur);
                b.emitLoadLocal(acc);
            } else {
                // max -> acc < cur
                b.emitLoadLocal(acc);
                b.emitLoadLocal(cur);
            }
            b.endLessThan();
            b.beginStoreLocal(acc); // acc = cur
            b.emitLoadLocal(cur);
            b.endStoreLocal();
            b.endIfThen();
            b.beginStoreLocal(i); // i += 1
            b.beginAdd();
            b.emitLoadLocal(i);
            b.emitLoadConstant(1L);
            b.endAdd();
            b.endStoreLocal();
            b.endBlock();
            b.endWhile();
            b.beginReturn(); // return acc
            b.emitLoadLocal(acc);
            b.endReturn();
            b.endRoot().setConstants(false, 2, true, NIL, isMin ? "math.min" : "math.max");
        }).getNode(0).wrapNoCaptures();
    }
}
