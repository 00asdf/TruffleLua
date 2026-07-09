package at.jku.ssw.lua;

import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.types.*;
import at.jku.ssw.lua.utils.BcOpUtils;
import at.jku.ssw.lua.utils.QuadFunction;
import at.jku.ssw.lua.utils.TriFunction;
import com.oracle.truffle.api.CallTarget;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.bytecode.*;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.FrameDescriptor;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.DirectCallNode;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.*;

import static at.jku.ssw.lua.utils.BcOpUtils.*;
import static at.jku.ssw.lua.utils.Singletons.EMPTY_OBJ_ARRAY;

@GenerateBytecode(languageClass = LuaLanguage.class)
@ShortCircuitOperation(name = "Or", operator = ShortCircuitOperation.Operator.OR_RETURN_VALUE, booleanConverter = LuaBytecodeRootNode.ToBoolean.class)
@ShortCircuitOperation(name = "And", operator = ShortCircuitOperation.Operator.AND_RETURN_VALUE, booleanConverter = LuaBytecodeRootNode.ToBoolean.class)
public abstract class LuaBytecodeRootNode extends RootNode implements BytecodeRootNode {

    @CompilationFinal
    private int argCnt;

    @CompilationFinal
    private boolean hasParamsArg;

    @CompilationFinal
    private Object env;

    @CompilationFinal
    private String internalName;

    @CompilationFinal
    private boolean hasCaptures;

    protected LuaBytecodeRootNode(LuaLanguage language, FrameDescriptor frameDescriptor) {
        super(language, frameDescriptor);
    }

    public LuaBytecodeRootNode setConstants(boolean hasCaptures, int argCnt, boolean hasParamsArg, Object env, String internalName) {
        CompilerDirectives.transferToInterpreterAndInvalidate();
        this.hasCaptures = hasCaptures;
        this.argCnt = argCnt;
        this.hasParamsArg = hasParamsArg;
        this.env = env;
        this.internalName = internalName;
        return this;
    }

    public LuaFunction wrapNoCaptures() {
        assert !hasCaptures;
        return new LuaFunction(this, EMPTY_OBJ_ARRAY);
    }

    public int getArgCnt() {
        return argCnt;
    }

    public boolean hasParamsArg() {
        return hasParamsArg;
    }

    public Object getEnv() {
        return env;
    }

    public String getInternalName() {
        return internalName;
    }

    public boolean isHasCaptures() {
        return hasCaptures;
    }

    /*
     * General operations
     */
    @Operation
    public static final class ToBoolean {
        @Specialization
        public static boolean doBoolean(boolean b) {
            return b;
        }

        @Fallback
        public static boolean doGeneral(Object value) {
            if (value instanceof Boolean b) {
                return b.booleanValue();
            } else {
                return value != null;
            }
        }
    }

    @Operation
    public static final class Not {
        @Specialization
        public static boolean doBoolean(boolean b) {
            return !b;
        }

        @Fallback
        public static boolean doGeneral(Object value) {
            if (value instanceof Boolean b) {
                return !b.booleanValue();
            } else {
                return value == null;
            }
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorPos")
    public static final class FunctionCall {
        @Specialization(limit = "3", guards = "function.target().getCallTarget() == cachedTarget")
        public static Object doDirect(String errorPos, LuaFunction function, @Variadic Object[] arguments,
                                      @Cached("function.target().getCallTarget()") RootCallTarget cachedTarget,
                                      @Cached("create(cachedTarget)") DirectCallNode callNode,
                                      @Cached("function.target().hasParamsArg()") boolean hasParamsArg,
                                      @Cached("function.target().getArgCnt()") int argCnt) {
            return callNode.call(adjustArguments(function.captures(), hasParamsArg, argCnt, arguments));
        }

        @Specialization(replaces = "doDirect")
        public static Object doIndirect(String errorPos, LuaFunction function, @Variadic Object[] arguments) {
            return function.target().getCallTarget().call(adjustArguments(function.captures(), function.target().hasParamsArg(), function.target().getArgCnt(), arguments));
        }

        // TODO cache that stuff
        @Specialization(guards = "isMetaCall(metaObject, lib)")
        public static Object doMeta(String errorPos, LuaMetaObject metaObject, @Variadic Object[] arguments,
                                    @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object curObj = metaObject;
            while (true) {
                if (curObj instanceof LuaMetaObject meta) {
                    LuaTable mtbl = meta.getMetatable();
                    if (lib.containsKey(mtbl, "__call")) {
                        curObj = lib.getOrDefault(mtbl, "__call", null);
                        if (curObj instanceof LuaFunction function) {
                            // DO THE CALL
                            return doIndirect(errorPos, function, arguments);
                        }
                        continue;
                    }
                }
                throw new LuaError("trying to call a %s value".formatted(luaTypeOf(curObj)));
            }
        }

        @Specialization
        public static Object doError(String errorPos, Object callable, @Variadic Object[] arguments) {
            String msg = LuaLanguage.PRINT_CALL_ERROR_LOCATION
                    ? "attempt to call a '" + luaTypeOf(callable) + "' value at " + errorPos
                    : "attempt to call a '" + luaTypeOf(callable) + "' value";
            throw new LuaError(msg);
        }

        public static Object doGeneral(Object callable, Object... arguments) {
            if (callable instanceof LuaFunction func) {
                return doIndirect("__no.pos__", func, arguments);
            } else if (callable instanceof LuaMetaObject meta && isMetaCall(meta, DynamicObjectLibrary.getUncached())) {
                return doMeta("__no.pos__", meta, arguments, DynamicObjectLibrary.getUncached());
            } else {
                return doError("__no.pos__", callable, arguments);
            }
        }

        public static boolean isMetaCall(LuaMetaObject metaObject, DynamicObjectLibrary lib) {
            if (!metaObject.hasMetatable() || !lib.containsKey(metaObject.getMetatable(), "__call")) {
                return false;
            }
            Object cur = metaObject.getMetatable().readHashValue("__call", lib);
            while (!(cur instanceof LuaFunction) &&
                    cur instanceof LuaMetaObject lm &&
                    lm.hasMetatable() &&
                    lib.containsKey(lm.getMetatable(), "__call")) {
                cur = lm.getMetatable().readHashValue("__call", lib);
            }
            return cur != null;
        }

        public static Object[] adjustArguments(final Object[] captures, final boolean hasParamsArg, final int cnt, final Object[] arguments) {
            assert checkPassedArgs(arguments) : "found odd array as not last argument";
            if (captures.length > 0) {
                if (cnt == 0) {
                    return new Object[]{captures};
                }
                var nuArgs = new Object[cnt + 1];
                nuArgs[0] = captures;
                adjustDispatch(nuArgs, hasParamsArg, 1, arguments);
                return nuArgs;
            } else {
                // check if we can simply reuse the arguments array
                Object lastVal = arguments.length > 0 ? arguments[arguments.length - 1] : null;
                if (arguments.length == cnt && hasParamsArg == lastVal instanceof Object[]) {
                    return arguments;
                }
                // check if we can pass an empty array
                if (cnt == 0) {
                    return EMPTY_OBJ_ARRAY;
                }
                // else we need to adjust the arguments
                var nuArgs = new Object[cnt];
                adjustDispatch(nuArgs, hasParamsArg, 0, arguments);
                return nuArgs;
            }
        }

        private static void adjustDispatch(final Object[] nuArgs, final boolean hasParamsArg, final int startAt, final Object[] arguments) {
            Object lastVal = arguments.length > 0 ? arguments[arguments.length - 1] : null;
            if (hasParamsArg) {
                if (lastVal instanceof Object[] multi) {
                    adjustMultiVararg(nuArgs, startAt, arguments, multi);
                } else {
                    adjustPlainVararg(nuArgs, startAt, arguments);
                }
            } else {
                if (lastVal instanceof Object[] multi) {
                    adjustMultiPlain(nuArgs, startAt, arguments, multi);
                } else {
                    adjustPlainPlain(nuArgs, startAt, arguments);
                }
            }
        }

        private static void adjustPlainPlain(final Object[] nuArgs, final int startAt, final Object[] arguments) {
            System.arraycopy(arguments, 0, nuArgs, startAt, Math.min(arguments.length, nuArgs.length - startAt));
        }

        private static void adjustMultiPlain(final Object[] nuArgs, final int startAt, final Object[] arguments, final Object[] multi) {
            int copiedCnt = Math.min(arguments.length - 1, nuArgs.length - startAt);
            System.arraycopy(arguments, 0, nuArgs, startAt, copiedCnt);
            if (copiedCnt == nuArgs.length - startAt) {
                // all slots are filled
                return;
            }
            // spread the multivalue at the end
            System.arraycopy(multi, 0, nuArgs, startAt + copiedCnt, Math.min(multi.length, nuArgs.length - startAt - copiedCnt));
        }

        private static void adjustPlainVararg(final Object[] nuArgs, final int startAt, final Object[] arguments) {
            int copiedCnt = Math.min(arguments.length, nuArgs.length - startAt - 1);
            System.arraycopy(arguments, 0, nuArgs, startAt, copiedCnt);
            var params = new Object[Math.max(0, arguments.length - copiedCnt)];
            if (params.length > 0) {
                System.arraycopy(arguments, copiedCnt, params, 0, params.length);
            }
            nuArgs[nuArgs.length - 1] = params;
        }

        private static void adjustMultiVararg(final Object[] nuArgs, final int startAt, final Object[] arguments, final Object[] multi) {
            int copiedCnt = Math.min(arguments.length - 1, nuArgs.length - startAt - 1);
            System.arraycopy(arguments, 0, nuArgs, startAt, copiedCnt);
            Object[] params;
            int plainArgsRemaining = arguments.length - 1 - copiedCnt;
            if (plainArgsRemaining == 0) {
                // we need to spread some of the multivalue
                int takenOut = Math.min(nuArgs.length - startAt - 1 - copiedCnt, multi.length);
                System.arraycopy(multi, takenOut, nuArgs, startAt + copiedCnt, takenOut);
                // move the rest to params
                params = new Object[multi.length - takenOut];
                if (params.length > 0) {
                    System.arraycopy(multi, takenOut, params, 0, params.length);
                }
            } else {
                // we need to pack additional stuff into params
                params = new Object[plainArgsRemaining + multi.length];
                System.arraycopy(arguments, arguments.length - plainArgsRemaining, params, 0, plainArgsRemaining);
                if (multi.length > 0) {
                    System.arraycopy(multi, 0, params, plainArgsRemaining, multi.length);
                }
            }
            nuArgs[nuArgs.length - 1] = params;
        }

        private static boolean checkPassedArgs(Object[] arguments) {
            if (arguments.length == 0) {
                return true;
            }
            for (int i = 0; i < arguments.length - 1; i++) {
                if (arguments[i] instanceof Object[]) {
                    return false;
                }
            }
            return true;
        }
    }

    @Operation
    public static final class DropValues {
        @Specialization
        public static void doDrop(@Variadic Object[] values) {
            // do nothing
        }
    }

    @Operation
    public static final class AdjustToOneValue {
        @Specialization
        public static long doLong(long value) {
            return value;
        }

        @Specialization
        public static double doDouble(double value) {
            return value;
        }

        @Specialization
        public static String doString(String value) {
            return value;
        }

        @Specialization
        public static LuaTable doTable(LuaTable value) {
            return value;
        }

        @Specialization
        public static Object doAdjust(Object[] values) {
            return values.length > 0 ? values[0] : null;
        }

        @Specialization
        public static Object doObject(Object value) {
            assert !(value instanceof Object[]) : "should have used Object[] specialization";
            return value;
        }
    }

    @Operation
    @ConstantOperand(type = int.class, name = "idx")
    public static final class TryExtractSingleFromMultiValue {
        @Specialization
        public static Object doAdjust(int idx, Object[] values) {
            return values.length > idx ? values[idx] : null;
        }
    }

    @Operation
    public static final class TryRuntimeExtractSingleFromMultiValue {
        @Specialization
        public static Object doAdjust(Object[] values, Number idx) {
            return values.length > idx.intValue() ? values[idx.intValue()] : null;
        }
    }

    @Operation
    public static final class PackAsMultivalue {
        @Specialization
        public static Object[] doPack(@Variadic Object[] values) {
            assert hasNoArrayExceptLast(values) : "found odd array at non-last position";
            if (values.length > 0 && values[values.length - 1] instanceof Object[] array) {
                // flatten the last array
                var flat = Arrays.copyOf(values, values.length - 1 + array.length);
                System.arraycopy(array, 0, flat, values.length - 1, array.length);
                return flat;
            } else {
                return values;
            }
        }

        private static boolean hasNoArrayExceptLast(Object[] values) {
            for (int i = 0; i < values.length - 1; i++) {
                if (values[i] instanceof Object[]) {
                    return false;
                }
            }
            return true;
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorMsg")
    public static final class ToNumberOrFail {
        @Specialization
        public static long doLong(String errorMsg, long value) {
            return value;
        }

        @Specialization
        public static double doDouble(String errorMsg, double value) {
            return value;
        }

        @Specialization
        public static Number doString(String errorMsg, String value) {
            Number num = coerceStringToNumber(value);
            if (num == null) {
                throw new LuaError(errorMsg.formatted(luaTypeOf(value)));
            }
            return num;
        }

        @Specialization
        public static Number doError(String errorMsg, Object value) {
            throw new LuaError(errorMsg.formatted(luaTypeOf(value)));
        }
    }

    @Operation
    public static final class ThrowLuaError {
        @Specialization
        public static void throwError(Object msg) {
            throw new LuaError(msg);
        }
    }

    @Operation
    public static final class NumericForStep {
        @Specialization
        public static long doStep(long control, long step) {
            try {
                return Math.addExact(control, step);
            } catch (ArithmeticException ignored) {
                throw new LuaOverflowException();
            }
        }

        @Specialization
        public static double doStep(long control, double step) {
            return control + step;
        }

        @Specialization
        public static double doStep(double control, long step) {
            return control + step;
        }

        @Specialization
        public static double doStep(double control, double step) {
            return control + step;
        }
    }

    @Operation
    public static final class GetErrorObject {
        @Specialization
        public static Object getErrObj(LuaError err) {
            return err.msg;
        }
    }

    @Operation
    public static final class CheckClosable {
        @Specialization(guards = "!value")
        public static boolean doFalse(boolean value) {
            return false;
        }

        @Specialization(guards = "value == null")
        public static Object doNil(Object value) {
            return null;
        }

        @Specialization
        public static LuaMetaObject doCheck(LuaMetaObject metaObject, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            LuaTable mtbl = metaObject.getMetatable();
            if (mtbl != null && lib.containsKey(mtbl, "__close")) {
                return metaObject;
            }
            throw new LuaError("trying to assign non-closable object '%s' to a closable local"
                    .formatted(LGlobals.tostring(metaObject)));
        }
    }

    @Operation
    public static final class ResolveExtensionFunction {
        @Specialization
        public static Object resolve(Object env, Object tbl, Object key,
                                     @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (!isValidKey(key)) {
                return null;
            }
            Object cur = resolveWithLimitedMeta(env, "_EXT", lib);
            if (cur == null) {
                return null;
            }
            cur = resolveWithLimitedMeta(cur, luaTypeOf(tbl), lib);
            if (cur == null) {
                return null;
            }
            return resolveWithLimitedMeta(cur, tryCoerceKey(key), lib);
        }

        /**
         * We intentionally limit the indexing meta semantics here to just proxy tables in order to avoid any unwanted
         * sideeffects when attempting a call to an extension method.
         */
        private static Object resolveWithLimitedMeta(Object indexable, Object key, DynamicObjectLibrary lib) {
            if (indexable instanceof LuaTable tbl) {
                while (tbl != null &&
                        !lib.containsKey(tbl, key) &&
                        tbl.hasMetatable() &&
                        lib.getOrDefault(tbl.getMetatable(), "__index", null) instanceof LuaTable mmtbl) {
                    tbl = mmtbl;
                }
                return tbl == null ? null : lib.getOrDefault(tbl, key, null);
            } else {
                return null;
            }
        }

        private static boolean isValidKey(Object key) {
            return key != null && !(key instanceof Double d && d.isNaN());
        }
    }

    @Operation
    public static final class LoadBoxed {
        @Specialization
        public static Object load(UpvalueBox box) {
            return box.value;
        }
    }

    @Operation
    public static final class StoreBoxed {
        @Specialization
        public static void store(UpvalueBox box, Object value) {
            box.value = value;
        }
    }

    @Operation
    public static final class CreateClosure {
        @Specialization
        public static LuaFunction create(LuaBytecodeRootNode function, @Variadic Object[] captures) {
            return new LuaFunction(function, captures);
        }
    }

    /*
     * Binary operations
     */
    @Operation
    public static final class Concat {
        @Specialization
        public static String doStrings(String left, String right) {
            return left + right;
        }

        @Specialization
        public static String doNumString(Number left, String right) {
            return left + right;
        }

        @Specialization
        public static String doStringsNum(String left, Number right) {
            return left + right;
        }

        @Specialization
        public static String doNums(Number left, Number right) {
            return String.valueOf(left) + right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__concat", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to concatenate a %s value".formatted(
                        luaTypeOf(left instanceof String || left instanceof Number ? right : left)));
            }
        }
    }

    @Operation
    public static final class LessThan {
        @Specialization
        public static boolean doLongs(long left, long right) {
            return left < right;
        }

        @Specialization
        public static boolean doDoubles(double left, double right) {
            return left < right;
        }

        @Specialization
        public static boolean doNumbers(Number left, Number right) {
            return left instanceof Long && right instanceof Long
                    ? doLongs(left.longValue(), right.longValue())
                    : doDoubles(left.doubleValue(), right.doubleValue());
        }

        @Specialization
        public static boolean doStrings(String left, String right) {
            return left.compareTo(right) < 0;
        }

        @Fallback
        public static boolean doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__lt", left, right, lib);
            if (callable != null) {
                return isTruthy(adjustToOneValue(FunctionCall.doGeneral(callable, left, right)));
            } else {
                throw new LuaError("attempt to compare %s with %s".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class LessEqual {
        @Specialization
        public static boolean doLongs(long left, long right) {
            return left <= right;
        }

        @Specialization
        public static boolean doDoubles(double left, double right) {
            return left <= right;
        }

        @Specialization
        public static boolean doNumbers(Number left, Number right) {
            return left instanceof Long && right instanceof Long
                    ? doLongs(left.longValue(), right.longValue())
                    : doDoubles(left.doubleValue(), right.doubleValue());
        }

        @Specialization
        public static boolean doStrings(String left, String right) {
            return left.compareTo(right) <= 0;
        }

        @Fallback
        public static boolean doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__le", left, right, lib);
            if (callable != null) {
                return isTruthy(adjustToOneValue(FunctionCall.doGeneral(callable, left, right)));
            } else {
                throw new LuaError("attempt to compare %s with %s".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Equals {
        @Specialization
        public static boolean doLongs(long left, long right) {
            return left == right;
        }

        @Specialization
        public static boolean doDoubles(double left, double right) {
            return left == right;
        }

        @Specialization
        public static boolean doNumbers(Number left, Number right) {
            return left instanceof Long && right instanceof Long
                    ? doLongs(left.longValue(), right.longValue())
                    : doDoubles(left.doubleValue(), right.doubleValue());
        }

        @Fallback
        public static boolean doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__eq", left, right, lib);
            if (callable != null) {
                return isTruthy(adjustToOneValue(FunctionCall.doGeneral(callable, left, right)));
            } else {
                return Objects.equals(left, right);
            }
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseOr {
        @Specialization
        public static long doLongs(long left, long right) {
            return left | right;
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doNumbers(Number left, Number right) {
            return doLongs(left.longValue(), right.longValue());
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__bor", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(
                        luaTypeOf(left instanceof Number nl && isIntCoercible(nl) ? right : left)));
            }
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseXor {
        @Specialization
        public static long doLongs(long left, long right) {
            return left ^ right;
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doNumbers(Number left, Number right) {
            return doLongs(left.longValue(), right.longValue());
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__bxor", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(
                        luaTypeOf(left instanceof Number nl && isIntCoercible(nl) ? right : left)));
            }
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseAnd {
        @Specialization
        public static long doLongs(long left, long right) {
            return left & right;
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doNumbers(Number left, Number right) {
            return doLongs(left.longValue(), right.longValue());
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__band", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(
                        luaTypeOf(left instanceof Number nl && isIntCoercible(nl) ? right : left)));
            }
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseShl {
        @Specialization
        public static long doLongs(long left, long right) {
            return left << right;
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doNumbers(Number left, Number right) {
            return doLongs(left.longValue(), right.longValue());
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__shl", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(
                        luaTypeOf(left instanceof Number nl && isIntCoercible(nl) ? right : left)));
            }
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseShr {
        @Specialization
        public static long doLongs(long left, long right) {
            return left >>> right;
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doNumbers(Number left, Number right) {
            return doLongs(left.longValue(), right.longValue());
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__shr", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(
                        luaTypeOf(left instanceof Number nl && isIntCoercible(nl) ? right : left)));
            }
        }
    }

    @Operation
    public static final class Add {
        @Specialization
        public static long doLongs(long left, long right) {
            return left + right;
        }

        @Specialization
        public static double doLD(long left, double right) {
            return left + right;
        }

        @Specialization
        public static double doDL(double left, long right) {
            return left + right;
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return left + right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__add", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to add a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Sub {
        @Specialization
        public static long doLongs(long left, long right) {
            return left - right;
        }

        @Specialization
        public static double doLD(long left, double right) {
            return left - right;
        }

        @Specialization
        public static double doDL(double left, long right) {
            return left - right;
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return left - right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__sub", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to sub a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Mul {
        @Specialization
        public static long doLongs(long left, long right) {
            return left * right;
        }

        @Specialization
        public static double doLD(long left, double right) {
            return left * right;
        }

        @Specialization
        public static double doDL(double left, long right) {
            return left * right;
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return left * right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__mul", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to mul a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Div {
        @Specialization
        public static long doLongs(long left, long right) {
            return left / right;
        }

        @Specialization
        public static double doLD(long left, double right) {
            return left / right;
        }

        @Specialization
        public static double doDL(double left, long right) {
            return left / right;
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return left / right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__div", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to div a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class IDiv {
        @Specialization
        public static long doLongs(long left, long right) {
            return left / right;
        }

        @Specialization
        public static long doLD(long left, double right) {
            return (long) Math.floor(left / right);
        }

        @Specialization
        public static long doDL(double left, long right) {
            return (long) Math.floor(left / right);
        }

        @Specialization
        public static long doDoubles(double left, double right) {
            return (long) Math.floor(left / right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__idiv", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to idiv a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Mod {
        @Specialization
        public static long doLongs(long left, long right) {
            return left % right;
        }

        @Specialization
        public static double doLD(long left, double right) {
            return left % right;
        }

        @Specialization
        public static double doDL(double left, long right) {
            return left % right;
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return left % right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__mod", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to mod a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    @Operation
    public static final class Pow {
        @Specialization
        public static double doLongs(long left, long right) {
            return Math.pow(left, right);
        }

        @Specialization
        public static double doLD(long left, double right) {
            return Math.pow(left, right);
        }

        @Specialization
        public static double doDL(double left, long right) {
            return Math.pow(left, right);
        }

        @Specialization
        public static double doDoubles(double left, double right) {
            return Math.pow(left, right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            // try string case
            if (possiblyNumCoercibleBinary(left, right)) {
                Number numL = tryCoerceToNumber(left);
                if (numL != null) {
                    Number numR = tryCoerceToNumber(right);
                    if (numR != null) {
                        if (numL instanceof Long ll) {
                            if (numR instanceof Long lr) {
                                doLongs(ll, lr);
                            } else {
                                doLD(ll, numR.doubleValue());
                            }
                        } else {
                            if (numR instanceof Long lr) {
                                doDL(numL.doubleValue(), lr);
                            } else {
                                doDoubles(numL.doubleValue(), numR.doubleValue());
                            }
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__pow", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw new LuaError("attempt to pow a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
            }
        }
    }

    /*
     * Unary operations
     */
    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BNot {
        @Specialization
        public static long doLong(long value) {
            return ~value;
        }

        @Specialization(guards = "isIntCoercible(value)")
        public static long doDouble(double value) {
            return ~((long) value);
        }

        @Fallback
        public static Object doGeneral(Object value, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaUnary("__bnot", value, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, value));
            } else {
                throw new LuaError("attempt to perform bitwise operation on a %s value".formatted(luaTypeOf(value)));
            }
        }
    }

    @Operation
    public static final class Unm {
        @Specialization
        public static long doLong(long value) {
            return -value;
        }

        @Specialization
        public static double doDouble(double value) {
            return -value;
        }

        @Fallback
        public static Object doGeneral(Object value, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaUnary("__unm", value, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, value));
            } else {
                throw new LuaError("attempt to unm a '%s'".formatted(luaTypeOf(value)));
            }
        }
    }

    @Operation
    public static final class Len {
        @Specialization(guards = "noMeta(tbl, metaLib)")
        public static long doTable(LuaTable tbl,
                                   @CachedLibrary(limit = "1") DynamicObjectLibrary metaLib,
                                   @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            return tbl.luaLength(lib);
        }

        @Specialization
        public static long doString(String s) {
            return s.length();
        }

        @Fallback
        public static Object doGeneral(Object value, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaUnary("__unm", value, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, value));
            } else {
                throw new LuaError("attempt to unm a '%s'".formatted(luaTypeOf(value)));
            }
        }

        public static boolean noMeta(LuaTable tbl, DynamicObjectLibrary lib) {
            return !tbl.hasMetatable() || !lib.containsKey(tbl, "__len");
        }
    }

    /*
     * Table operations
     */
    @Operation
    public static final class CreateTable {
        @Specialization
        public static LuaTable createTable() {
            LuaTable tbl = LuaLanguage.LANG_INSTANCE.createTable();
            return tbl;
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorMsg")
    public static final class RawTableStore {
        @Specialization
        public static void doTable(String errorMsg, LuaTable tbl, Object key, Object val,
                                   @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (key == null) {
                throw new LuaError("table index is nil");
            } else if (key instanceof Double d && d.isNaN()) {
                throw new LuaError("table index is NaN");
            }
            if (val == null) {
                lib.removeKey(tbl, tryCoerceKey(key));
            } else {
                lib.put(tbl, tryCoerceKey(key), val);
            }
        }

        @Fallback
        public static void doError(String errorMsg, Object obj, Object key, Object val) {
            throw new LuaError(errorMsg.formatted(luaTypeOf(key)));
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorMsg")
    public static final class RawTableAccess {
        @Specialization
        public static Object doTable(String errorMsg, LuaTable tbl, Object key,
                                     @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            return lib.getOrDefault(tbl, tryCoerceKey(key), null);
        }

        @Fallback
        public static Object doError(String errorMsg, Object obj, Object key) {
            throw new LuaError(errorMsg.formatted(luaTypeOf(key)));
        }
    }

    @Operation
    public static final class IndexedStore {
        @Specialization(guards = {"key != null", "!isNaN(key)", "isNoOverload(table, key, lib)"})
        public static void doDefault(LuaTable table, Object key, Object value,
                                     @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            if (value == null) {
                lib.removeKey(table, tryCoerceKey(key));
            } else {
                lib.put(table, tryCoerceKey(key), value);
            }
        }

        @Specialization(guards = {"key != null", "!isNaN(key)", "isTableOverload(indexable, key, lib)"})
        public static void doTableOverload(LuaMetaObject indexable, Object key, Object value,
                                           @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            LuaTable tbl = resolveTable(indexable, key, lib);
            if (value == null) {
                lib.removeKey(tbl, tryCoerceKey(key));
            } else {
                lib.put(tbl, tryCoerceKey(key), value);
            }
        }

        @Specialization(guards = {"key == null || isNaN(key)", "!isCallOverload(indexable, key, lib)"})
        public static void doKeyError(LuaMetaObject indexable, Object key, Object value,
                                      @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (key == null) {
                throw new LuaError("table index is nil");
            } else {
                throw new LuaError("table index is NaN");
            }
        }

        @Specialization(guards = {"isCallOverload(indexable, key, lib)", "funcToCallTarget(resolveCall(indexable, key, lib)) == overload"}, limit = "1")
        public static void doOverloadCached(LuaMetaObject indexable, Object key, Object value,
                                            @CachedLibrary(limit = "1") DynamicObjectLibrary lib,
                                            @Cached("funcToCallTarget(resolveCall(indexable, key, lib))") CallTarget overload,
                                            @Cached("create(overload)") DirectCallNode callNode) {
            callNode.call(indexable, key, value);
        }

        @Specialization(guards = "isCallOverload(indexable, key, lib)", replaces = "doOverloadCached")
        public static void doOverload(LuaMetaObject indexable, Object key, Object value,
                                      @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            resolveCall(indexable, key, lib).call(indexable, key, value);
        }

        @Fallback
        public static void doTypeError(Object indexable, Object key, Object value) {
            throw new LuaError("trying to index a " + luaTypeOf(indexable) + " value");
        }

        public static boolean isNaN(Object obj) {
            return obj instanceof Double d && d.isNaN();
        }

        public static boolean isNoOverload(LuaTable tbl, Object key, DynamicObjectLibrary lib) {
            if (!tbl.hasMetatable() || key != null && lib.containsKey(tbl, key)) {
                return true;
            }
            LuaTable mtbl = tbl.getMetatable();
            if (!lib.containsKey(mtbl, "__newindex")) {
                return true;
            }
            return false;
        }

        public static boolean isTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (!indexable.hasMetatable()) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = lib.getOrDefault(mtbl, "__newindex", null);
            if (metaObject instanceof LuaTable innerTable) {
                // this access may again have meta semantics
                if (isNoOverload(innerTable, key, lib)) {
                    return true;
                } else {
                    return boundaryIsTableOverload(indexable, key, lib);
                }
            } else {
                return false;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isTableOverload(indexable, key, lib);
        }

        public static boolean isCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (!indexable.hasMetatable()) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = lib.getOrDefault(mtbl, "__newindex", null);
            if (metaObject instanceof LuaTable innerTable) {
                // maybe this is a lookup that is itself a metacall
                if (isNoOverload(innerTable, key, lib)) {
                    return false;
                } else {
                    return boundaryIsCallOverload(innerTable, key, lib);
                }
            } else {
                // we are for sure calling this value if it is not nil, even though this might result in an error
                return metaObject != null;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isCallOverload(indexable, key, lib);
        }

        public static LuaTable resolveTable(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a deferred set into another table
            Object metaObject = lib.getOrDefault(indexable.getMetatable(), "__newindex", null);
            while (!(metaObject instanceof LuaTable tbl && isNoOverload(tbl, key, lib))) {
                metaObject = lib.getOrDefault(((LuaMetaObject) metaObject).getMetatable(), "__newindex", null);
            }
            return (LuaTable) metaObject;
        }

        public static LuaFunction resolveCall(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a call to some end
            Object prev = indexable;
            Object metaObject = lib.getOrDefault(indexable.getMetatable(), "__newindex", null);
            while (true) {
                if (metaObject == null) {
                    throw new LuaError("trying to call a " + luaTypeOf(prev) + " value");
                } else if (metaObject instanceof LuaFunction function) {
                    return function;
                }
                prev = metaObject;
                metaObject = lib.getOrDefault(((LuaMetaObject) metaObject).getMetatable(), "__newindex", null);
            }
        }

        public static CallTarget funcToCallTarget(LuaFunction function) {
            return function.target().getCallTarget();
        }
    }

    public static volatile boolean HACKY_BREAK = false;

    @Operation
    @ConstantOperand(name = "errorOnTypeFail", type = boolean.class)
    public static final class IndexedAccess {
        @Specialization(guards = {
                "key != null",
                "!isNaN(key)",
                "isNoOverload(table, key, lib)"
        })
        public static Object doDefault(boolean errorOnTypeFail, LuaTable table, Object key,
                                       @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            return lib.getOrDefault(table, tryCoerceKey(key), null);
        }

        @Specialization(guards = {
                "key != null",
                "!isNaN(key)",
                "!isNoOverload(indexable, key, lib)",
                "isTableOverload(indexable, key, lib)",
                "proto == resolveTable(indexable, key, lib)"
        })
        public static Object doTableOverloadCached(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                                                   @CachedLibrary(limit = "1") DynamicObjectLibrary lib,
                                                   @Cached("resolveTable(indexable, key, lib)") LuaTable proto) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            return lib.getOrDefault(proto, tryCoerceKey(key), null);
        }

        @Specialization(guards = {
                "key != null",
                "!isNaN(key)",
                "!isNoOverload(indexable, key, lib)",
                "isTableOverload(indexable, key, lib)",
        }, replaces = "doTableOverloadCached")
        public static Object doTableOverload(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                                             @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            LuaTable tbl = resolveTable(indexable, key, lib);
            return lib.getOrDefault(tbl, tryCoerceKey(key), null);
        }

        @Specialization(guards = {
                "key == null || isNaN(key)",
                "isNoOverload(indexable, key, lib) || !isCallOverload(indexable, key, lib)"
        })
        public static Object doKeyError(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            if (key == null) {
                throw new LuaError("table index is nil");
            } else {
                throw new LuaError("table index is NaN");
            }
        }

        @Specialization(guards = {
                "!isNoOverload(indexable, key, lib)",
                "isCallOverload(indexable, key, lib)",
                "resolveCall(indexable, key, lib) == overload"
        }, limit = "1")
        public static Object doOverloadCached(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                                              @CachedLibrary(limit = "1") DynamicObjectLibrary lib,
                                              @Cached("resolveCall(indexable, key, lib)") CallTarget overload,
                                              @Cached("create(overload)") DirectCallNode callNode) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            Object result = callNode.call(indexable, key);
            if (result instanceof Object[] array) {
                return array.length > 0 ? array[0] : null;
            } else {
                return result;
            }
        }

        @Specialization(guards = {
                "!isNoOverload(indexable, key, lib)",
                "isCallOverload(indexable, key, lib)"
        }, replaces = "doOverloadCached")
        public static Object doOverload(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            Object result = resolveCall(indexable, key, lib).call(indexable, key);
            if (result instanceof Object[] array) {
                return array.length > 0 ? array[0] : null;
            } else {
                return result;
            }
        }

        @Fallback
        public static Object doTypeError(boolean errorOnTypeFail, Object indexable, Object key) {
            if (HACKY_BREAK) {
                int a = 0;
            }
            if (!errorOnTypeFail) {
                return null;
            }
            throw new LuaError("trying to index a " + luaTypeOf(indexable) + " value");
        }

        public static boolean isNaN(Object obj) {
            return obj instanceof Double d && d.isNaN();
        }

        public static boolean isNoOverload(LuaMetaObject metaObj, Object key, DynamicObjectLibrary lib) {
            if (metaObj instanceof LuaTable tbl && (!tbl.hasMetatable() || key != null && !isNaN(key) && lib.containsKey(tbl, key))) {
                return true;
            }
            LuaTable mtbl = metaObj.getMetatable();
            if (!lib.containsKey(mtbl, "__index")) {
                return true;
            }
            return false;
        }

        public static boolean isTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (!indexable.hasMetatable()) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = lib.getOrDefault(mtbl, "__index", null);
            if (metaObject instanceof LuaTable innerTable) {
                // this access may again have meta semantics
                if (isNoOverload(innerTable, key, lib)) {
                    return true;
                } else {
                    return boundaryIsTableOverload(innerTable, key, lib);
                }
            } else {
                return false;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isTableOverload(indexable, key, lib);
        }

        public static boolean isCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (!indexable.hasMetatable()) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = lib.getOrDefault(mtbl, "__index", null);
            if (metaObject instanceof LuaTable innerTable) {
                // maybe this is a lookup that is itself a metacall
                if (isNoOverload(innerTable, key, lib)) {
                    return false;
                } else {
                    return boundaryIsCallOverload(innerTable, key, lib);
                }
            } else {
                // we are for sure calling this value if it is not nil, even though this might result in an error
                return metaObject != null;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isCallOverload(indexable, key, lib);
        }

        public static LuaTable resolveTable(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a deferred set into another table
            Object metaObject = lib.getOrDefault(indexable.getMetatable(), "__index", null);
            while (!(metaObject instanceof LuaTable tbl && isNoOverload(tbl, key, lib))) {
                metaObject = lib.getOrDefault(((LuaMetaObject) metaObject).getMetatable(), "__index", null);
            }
            return (LuaTable) metaObject;
        }

        public static CallTarget resolveCall(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a call to some end
            Object prev = indexable;
            Object metaObject = lib.getOrDefault(indexable.getMetatable(), "__index", null);
            while (true) {
                if (metaObject == null) {
                    throw new LuaError("trying to call a " + luaTypeOf(prev) + " value");
                } else if (metaObject instanceof LuaBytecodeRootNode function) {
                    return function.getCallTarget();
                } else if (metaObject instanceof CallTarget target) {
                    return target;
                }
                prev = metaObject;
                metaObject = lib.getOrDefault(((LuaMetaObject) metaObject).getMetatable(), "__index", null);
            }
        }
    }

    /*
     * Builtin operations
     */
    @Operation
    @ConstantOperand(name = "func", type = Supplier.class)
    public static final class BuiltinSupplier {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(Supplier<?> func) {
            return ((Supplier<Object>) func).get();
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = Function.class)
    public static final class BuiltinFunction {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(Function<?, ?> func, Object arg0) {
            return ((Function<Object, Object>) func).apply(arg0);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = BiFunction.class)
    public static final class BuiltinBiFunction {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(BiFunction<?, ?, ?> func, Object arg0, Object arg1) {
            return ((BiFunction<Object, Object, Object>) func).apply(arg0, arg1);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = TriFunction.class)
    public static final class BuiltinTriFunction {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(TriFunction<?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2) {
            return ((TriFunction<Object, Object, Object, Object>) func).apply(arg0, arg1, arg2);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = QuadFunction.class)
    public static final class BuiltinQuadFunction {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(QuadFunction<?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3) {
            return ((QuadFunction<Object, Object, Object, Object, Object>) func).apply(arg0, arg1, arg2, arg3);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = Consumer.class)
    public static final class BuiltinConsumer {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(Consumer<?> func, Object arg0) {
            ((Consumer<Object>) func).accept(arg0);
            return null;
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = BiConsumer.class)
    public static final class BuiltinBiConsumer {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(BiConsumer<?, ?> func, Object arg0, Object arg1) {
            ((BiConsumer<Object, Object>) func).accept(arg0, arg1);
            return null;
        }
    }
}
