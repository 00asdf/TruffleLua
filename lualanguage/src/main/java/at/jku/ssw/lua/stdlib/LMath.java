package at.jku.ssw.lua.stdlib;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.extractDoubleArg;
import static at.jku.ssw.lua.utils.BcOpUtils.extractIntegerArg;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;

import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import org.apache.commons.rng.core.source64.XoShiRo256StarStar;

import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeLocal;

import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaFunction;

public class LMath {

    public static Number abs(Object val) {
        return val instanceof Long l ? Math.abs(l) : Math.abs(extractDoubleArg(val, 1, "cos"));
    }

    public static double cos(Object val) {
        return Math.cos(extractDoubleArg(val, 1, "cos"));
    }

    public static double exp(Object val) {
        return Math.exp(extractDoubleArg(val, 1, "exp"));
    }

    public static long floor(Object val) {
        return val instanceof Long l ? l : (long) extractDoubleArg(val, 1, "floor");
    }

    public static final double huge = Double.POSITIVE_INFINITY;

    public static double log(Object val, Object base) {
        final double l = Math.log(extractDoubleArg(val, 1, "log"));
        return base == NIL ? l : l / Math.log(extractIntegerArg(base, 2, "log"));
    }

    public static LuaFunction max_(LuaLanguage lang) {
        return createMinMax(lang, false);
    }

    public static final long maxinteger = Long.MAX_VALUE;

    public static LuaFunction min_(LuaLanguage lang) {
        return createMinMax(lang, true);
    }

    public static final long mininteger = Long.MIN_VALUE;

    public static final double pi = Math.PI;

    public static LuaFunction random_(LuaLanguage lang, XoShiRo256StarStar rand) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction((pm, pn) -> {
                if (pm == NIL && pn != NIL) {
                    throw new LuaError("bad argument #1 to 'randomseed' (number expected, got %s)".formatted(luaTypeOf(pm)));
                }
                long m = extractIntegerArg(pm, 0, 1, "random");
                long n = extractIntegerArg(pn, 1, 2, "random");
                // special cases
                if (pm == NIL && pn == NIL) {
                    // default floating point case
                    return rand.nextDouble();
                }
                if (pn == NIL) {
                    // only one arg
                    if (m == 0) {
                        // full integer case
                        return rand.nextLong();
                    } else if (m > 0) {
                        // range [1, m]
                        // TODO fix overflow
                        return rand.nextLong(1, m + 1);
                    } else {
                        throw new LuaError("bad argument #1 to 'random' (interval is empty)");
                    }
                } else {
                    // full bounds
                    if (m <= n) {
                        // valid range
                        // TODO fix overflow
                        return rand.nextLong(m, n + 1);
                    } else {
                        throw new LuaError("bad argument #2 to 'random' (interval is empty)");
                    }
                }
            });
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, NIL, "random");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction randomseed_(LuaLanguage lang, XoShiRo256StarStar rand) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiConsumer((px, py) -> {
                if (px == NIL && py != NIL) {
                    throw new LuaError("bad argument #1 to 'randomseed' (number expected, got %s)".formatted(luaTypeOf(px)));
                }
                final long x = extractIntegerArg(px, 0, 1, "randomseed");
                final long y = extractIntegerArg(py, 0, 2, "randomseed");
                if (px != NIL) {
                    rand.restoreState(new XoShiRo256StarStar(x, y, 0, 0).saveState());
                } else {
                    try {
                        // strong initialization of the random number generator
                        var rng = SecureRandom.getInstanceStrong();
                        rand.restoreState(new XoShiRo256StarStar(rng.nextLong(), rng.nextLong(), rng.nextLong(), rng.nextLong()).saveState());
                    } catch (NoSuchAlgorithmException e) {
                        throw new RuntimeException(e);
                    }
                }
            });
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiConsumer();
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, NIL, "randomseed");
        }).getNode(0).wrapNoCaptures();
    }

    public static Number sin(Object val) {
        return Math.sin(extractDoubleArg(val, 1, "sin"));
    }

    public static double sqrt(Object x) {
        return Math.sqrt(extractDoubleArg(x, 1, "sqrt"));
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
