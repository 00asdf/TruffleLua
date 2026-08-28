package at.jku.ssw.lua;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.adjustToOneValue;
import static at.jku.ssw.lua.utils.BcOpUtils.coerceStringToNumber;
import static at.jku.ssw.lua.utils.BcOpUtils.isIntCoercible;
import static at.jku.ssw.lua.utils.BcOpUtils.isTruthy;
import static at.jku.ssw.lua.utils.BcOpUtils.lError;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;
import static at.jku.ssw.lua.utils.BcOpUtils.possiblyNumCoercibleBinary;
import static at.jku.ssw.lua.utils.BcOpUtils.resolveMetaBinary;
import static at.jku.ssw.lua.utils.BcOpUtils.resolveMetaUnary;
import static at.jku.ssw.lua.utils.BcOpUtils.tryCoerceKey;
import static at.jku.ssw.lua.utils.BcOpUtils.tryCoerceToNumber;
import static at.jku.ssw.lua.utils.Singletons.EMPTY_OBJ_ARRAY;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import com.oracle.truffle.api.CallTarget;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.bytecode.BytecodeRootNode;
import com.oracle.truffle.api.bytecode.ConstantOperand;
import com.oracle.truffle.api.bytecode.GenerateBytecode;
import com.oracle.truffle.api.bytecode.Operation;
import com.oracle.truffle.api.bytecode.ShortCircuitOperation;
import com.oracle.truffle.api.bytecode.Variadic;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.FrameDescriptor;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.DirectCallNode;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaFunction;
import at.jku.ssw.lua.types.LuaMetaObject;
import at.jku.ssw.lua.types.LuaNil;
import at.jku.ssw.lua.types.LuaObjectArrayWrapper;
import at.jku.ssw.lua.types.LuaOverflowException;
import at.jku.ssw.lua.types.LuaTable;
import at.jku.ssw.lua.types.UpvalueBox;
import at.jku.ssw.lua.utils.BcOpUtils;
import at.jku.ssw.lua.utils.funcs.QuadFunction;
import at.jku.ssw.lua.utils.funcs.QuintFunction;
import at.jku.ssw.lua.utils.funcs.TriConsumer;
import at.jku.ssw.lua.utils.funcs.TriFunction;

@GenerateBytecode(languageClass = LuaLanguage.class)
@ShortCircuitOperation(name = "Or", operator = ShortCircuitOperation.Operator.OR_RETURN_VALUE, booleanConverter = LuaBytecodeRootNode.ToBoolean.class)
@ShortCircuitOperation(name = "And", operator = ShortCircuitOperation.Operator.AND_RETURN_VALUE, booleanConverter = LuaBytecodeRootNode.ToBoolean.class)
public abstract class LuaBytecodeRootNode extends RootNode implements BytecodeRootNode {

    @CompilationFinal private int argCnt;
    @CompilationFinal private boolean hasParamsArg;
    @CompilationFinal private Object env;
    @CompilationFinal private String internalName;
    @CompilationFinal private boolean hasCaptures;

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

    public boolean hasCaptures() {
        return hasCaptures;
    }

    @Override
    public String getName() {
        return internalName;
    }

    @Override
    public String toString() {
        return super.toString() + "{%s(%s%s)%s@%s}".formatted(
                        getInternalName(),
                        "Par".repeat(getArgCnt() - (hasParamsArg() ? 1 : 0)),
                        hasParamsArg() ? "..." : "",
                        hasCaptures() ? "_cap_" : "",
                        getEnv());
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
                return value != NIL;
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
                return value == NIL;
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
                    if (mtbl.containsKey("__call", lib)) {
                        curObj = mtbl.readHashValue("__call", lib);
                        if (curObj instanceof LuaFunction function) {
                            // DO THE CALL
                            return doIndirect(errorPos, function, arguments);
                        }
                        continue;
                    }
                }
                throw lError("trying to call a %s value", luaTypeOf(curObj));
            }
        }

        @Specialization
        public static Object doError(String errorPos, Object callable, @Variadic Object[] arguments) {
            throw makeTypeError(errorPos, callable);
        }

        @CompilerDirectives.TruffleBoundary
        private static LuaError makeTypeError(String errorPos, Object callable) {
            String msg = LuaLanguage.PRINT_CALL_ERROR_LOCATION
                            ? "attempt to call a '" + luaTypeOf(callable) + "' value at " + errorPos
                            : "attempt to call a '" + luaTypeOf(callable) + "' value";
            return new LuaError(msg);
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
            if (!metaObject.hasMetatable() || !metaObject.getMetatable().containsKey("__call", lib)) {
                return false;
            }
            Object cur = metaObject.getMetatable().readHashValue("__call", lib);
            while (!(cur instanceof LuaFunction) &&
                            cur instanceof LuaMetaObject lm &&
                            lm.hasMetatable() &&
                            lm.getMetatable().containsKey("__call", lib)) {
                cur = lm.getMetatable().readHashValue("__call", lib);
            }
            return cur != NIL;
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
                Object lastVal = arguments.length > 0 ? arguments[arguments.length - 1] : NIL;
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
            Arrays.fill(nuArgs, startAt, nuArgs.length, NIL); // we do not want any nulls leaking
                                                              // through
            Object lastVal = arguments.length > 0 ? arguments[arguments.length - 1] : NIL;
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
            int a = 0;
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
            return values.length > 0 ? values[0] : NIL;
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
            return values.length > idx ? values[idx] : NIL;
        }
    }

    @Operation
    public static final class TryRuntimeExtractSingleFromMultiValue {
        @Specialization
        public static Object doAdjust(Object[] values, long idx) {
            return values.length > idx ? values[(int) idx] : NIL;
        }

        @Specialization
        public static Object doAdjust(Object[] values, double idx) {
            return values.length > (long) idx ? values[(int) idx] : NIL;
        }

        @Specialization
        public static Object doError(Object[] values, Object idx) {
            throw lError("cannot select value with index of type '%s'", luaTypeOf(idx));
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
    public static final class UnwrapChunkParams {
        @Specialization
        public static Object[] doObjectArray(Object[] multiVal) {
            return multiVal;
        }

        @Specialization
        public static Object[] doWrapped(LuaObjectArrayWrapper wrapper) {
            return wrapper.multivalue;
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
                throw lError(errorMsg, luaTypeOf(value));
            }
            return num;
        }

        @Specialization
        public static Number doError(String errorMsg, Object value) {
            throw lError(errorMsg, luaTypeOf(value));
        }
    }

    @Operation
    public static final class ThrowLuaError {
        @Specialization
        public static void throwError(Object msg) {
            throw createError(msg);
        }

        @CompilerDirectives.TruffleBoundary
        private static LuaError createError(Object msg) {
            return new LuaError(msg);
        }
    }

    @Operation
    public static final class RethrowLuaError {
        @Specialization
        public static void throwError(LuaError error) {
            throw error;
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
    @ImportStatic(LuaNil.class)
    public static final class CheckClosable {
        @Specialization(guards = "!value")
        public static boolean doFalse(boolean value) {
            return false;
        }

        @Specialization(guards = "value == NIL.asObj()")
        public static Object doNil(Object value) {
            return NIL;
        }

        @Specialization
        public static LuaMetaObject doCheck(LuaMetaObject metaObject, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            LuaTable mtbl = metaObject.getMetatable();
            if (mtbl != null && mtbl.containsKey("__close", lib)) {
                return metaObject;
            }
            throw lError("trying to assign non-closable object '%s' to a closable local", LGlobals.tostring(metaObject));
        }
    }

    @Operation
    public static final class ResolveExtensionFunction {
        @Specialization
        public static Object resolve(Object env, Object tbl, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (!isValidKey(key)) {
                return NIL;
            }
            Object cur = resolveWithLimitedMeta(env, "_EXT", lib);
            if (cur == NIL) {
                return NIL;
            }
            cur = resolveWithLimitedMeta(cur, luaTypeOf(tbl), lib);
            if (cur == NIL) {
                return NIL;
            }
            return resolveWithLimitedMeta(cur, tryCoerceKey(key), lib);
        }

        /**
         * We intentionally limit the indexing meta semantics here to just proxy tables in order to
         * avoid any unwanted sideeffects when attempting a call to an extension method.
         */
        private static Object resolveWithLimitedMeta(Object indexable, Object key, DynamicObjectLibrary lib) {
            if (indexable instanceof LuaTable tbl) {
                while (!tbl.containsKey(key, lib) &&
                                tbl.hasMetatable() &&
                                tbl.getMetatable().readHashValue("__index", lib) instanceof LuaTable mmtbl) {
                    tbl = mmtbl;
                }
                return tbl.readHashValue(key, lib);
            } else {
                return NIL;
            }
        }

        private static boolean isValidKey(Object key) {
            return key != NIL && !(key instanceof Double d && d.isNaN());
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
        @CompilerDirectives.TruffleBoundary
        public static String doStrings(String left, String right) {
            return left + right;
        }

        @Specialization
        @CompilerDirectives.TruffleBoundary
        public static String doNumString(Number left, String right) {
            return left + right;
        }

        @Specialization
        @CompilerDirectives.TruffleBoundary
        public static String doStringsNum(String left, Number right) {
            return left + right;
        }

        @Specialization
        @CompilerDirectives.TruffleBoundary
        public static String doNums(Number left, Number right) {
            return String.valueOf(left) + right;
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__concat", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to concatenate a %s value", luaTypeOf(left instanceof String || left instanceof Number ? right : left));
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
        public static boolean doLD(long left, double right) {
            return doDoubles(left, right);
        }

        @Specialization
        public static boolean doDL(double left, long right) {
            return doDoubles(left, right);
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
                throw lError("attempt to compare %s with %s", luaTypeOf(left), luaTypeOf(right));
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
        public static boolean doLD(long left, double right) {
            return doDoubles(left, right);
        }

        @Specialization
        public static boolean doDL(double left, long right) {
            return doDoubles(left, right);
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
                throw lError("attempt to compare %s with %s", luaTypeOf(left), luaTypeOf(right));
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
        public static boolean doLD(long left, double right) {
            return doDoubles(left, right);
        }

        @Specialization
        public static boolean doDL(double left, long right) {
            return doDoubles(left, right);
        }

        @Fallback
        public static boolean doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__eq", left, right, lib);
            if (callable != null) {
                return isTruthy(adjustToOneValue(FunctionCall.doGeneral(callable, left, right)));
            } else {
                return left == right || left != null && areEqual(left, right);
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean areEqual(Object l, Object r) {
            return l.equals(r);
        }
    }

    @Operation
    @ImportStatic(BcOpUtils.class)
    public static final class BitwiseOr {
        @Specialization
        public static long doLongs(long left, long right) {
            return left | right;
        }

        @Specialization(guards = "isIntCoercible(right)")
        public static long doLD(long left, double right) {
            return doLongs(left, (long) right);
        }

        @Specialization(guards = "isIntCoercible(left)")
        public static long doDL(double left, long right) {
            return doLongs((long) left, right);
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doDoubles(double left, double right) {
            return doLongs((long) left, (long) right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__bor", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to perform bitwise operation on a %s value",
                                luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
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

        @Specialization(guards = "isIntCoercible(right)")
        public static long doLD(long left, double right) {
            return doLongs(left, (long) right);
        }

        @Specialization(guards = "isIntCoercible(left)")
        public static long doDL(double left, long right) {
            return doLongs((long) left, right);
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doDoubles(double left, double right) {
            return doLongs((long) left, (long) right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__bxor", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to perform bitwise operation on a %s value",
                                luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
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

        @Specialization(guards = "isIntCoercible(right)")
        public static long doLD(long left, double right) {
            return doLongs(left, (long) right);
        }

        @Specialization(guards = "isIntCoercible(left)")
        public static long doDL(double left, long right) {
            return doLongs((long) left, right);
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doDoubles(double left, double right) {
            return doLongs((long) left, (long) right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__band", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to perform bitwise operation on a %s value",
                                luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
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

        @Specialization(guards = "isIntCoercible(right)")
        public static long doLD(long left, double right) {
            return doLongs(left, (long) right);
        }

        @Specialization(guards = "isIntCoercible(left)")
        public static long doDL(double left, long right) {
            return doLongs((long) left, right);
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doDoubles(double left, double right) {
            return doLongs((long) left, (long) right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__shl", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to perform bitwise operation on a %s value",
                                luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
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

        @Specialization(guards = "isIntCoercible(right)")
        public static long doLD(long left, double right) {
            return doLongs(left, (long) right);
        }

        @Specialization(guards = "isIntCoercible(left)")
        public static long doDL(double left, long right) {
            return doLongs((long) left, right);
        }

        @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
        public static long doDoubles(double left, double right) {
            return doLongs((long) left, (long) right);
        }

        @Fallback
        public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaBinary("__shr", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to perform bitwise operation on a %s value",
                                luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__add", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to add a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__sub", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to sub a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__mul", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to mul a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__div", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to div a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__idiv", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to idiv a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__mod", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to mod a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                            } else if (numR instanceof Double dr) {
                                doLD(ll, dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else if (numL instanceof Double dl) {
                            if (numR instanceof Long lr) {
                                doDL(dl.doubleValue(), lr);
                            } else if (numR instanceof Double dr) {
                                doDoubles(dl.doubleValue(), dr.doubleValue());
                            } else {
                                throw new IllegalStateException("should not reach");
                            }
                        } else {
                            throw new IllegalStateException("should not reach");
                        }
                    }
                }
            }
            // attempt meta or fail
            Object callable = resolveMetaBinary("__pow", left, right, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
            } else {
                throw lError("attempt to pow a '%s' with a '%s'", luaTypeOf(left), luaTypeOf(right));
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
                throw lError("attempt to perform bitwise operation on a %s value", luaTypeOf(value));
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
                throw lError("attempt to unm a '%s'", luaTypeOf(value));
            }
        }
    }

    @Operation
    public static final class Len {
        @Specialization(guards = "noMeta(tbl, metaLib)")
        public static long doTable(LuaTable tbl,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary metaLib) {
            return tbl.luaLength();
        }

        @Specialization
        public static long doString(String s) {
            return s.length();
        }

        @Fallback
        public static Object doGeneral(Object value, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object callable = resolveMetaUnary("__len", value, lib);
            if (callable != null) {
                return adjustToOneValue(FunctionCall.doGeneral(callable, value));
            } else {
                throw lError("attempt to len a '%s'", luaTypeOf(value));
            }
        }

        public static boolean noMeta(LuaTable tbl, DynamicObjectLibrary lib) {
            return !tbl.hasMetatable() || !tbl.containsKey("__len", lib);
        }

        public static Object doWithDispatch(Object elem) {
            return switch (elem) {
                case String s -> doString(s);
                case LuaTable t when noMeta(t, DynamicObjectLibrary.getUncached()) -> doTable(t, null);
                default -> doGeneral(elem, DynamicObjectLibrary.getUncached());
            };
        }
    }

    /*
     * Table operations
     */
    @Operation
    @ConstantOperand(type = LuaLanguage.class, name = "lang")
    public static final class CreateTable {
        @Specialization
        public static LuaTable createTable(LuaLanguage lang) {
            LuaTable tbl = lang.createTable();
            return tbl;
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorMsg")
    public static final class RawTableStore {
        @Specialization
        public static void doTable(String errorMsg, LuaTable tbl, Object key, Object val,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            tbl.writeHashEntry(key, val, lib);
        }

        @Fallback
        public static void doError(String errorMsg, Object obj, Object key, Object val) {
            throw lError(errorMsg, luaTypeOf(key));
        }
    }

    @Operation
    @ConstantOperand(type = String.class, name = "errorMsg")
    public static final class RawTableAccess {
        @Specialization
        public static Object doTable(String errorMsg, LuaTable tbl, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            return tbl.readHashValue(tryCoerceKey(key), lib);
        }

        @Fallback
        public static Object doError(String errorMsg, Object obj, Object key) {
            throw lError(errorMsg, luaTypeOf(key));
        }
    }

    @Operation
    @ImportStatic(LuaNil.class)
    public static final class IndexedStore {
        @Specialization(guards = {"key != NIL.asObj()", "!isNaN(key)", "isNoOverload(table, key, lib)"})
        public static void doDefault(LuaTable table, Object key, Object value,
                        @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            table.writeHashEntry(key, value, lib);
        }

        @Specialization(guards = {"key != NIL.asObj()", "!isNaN(key)", "isTableOverload(indexable, key, lib)"})
        public static void doTableOverload(LuaMetaObject indexable, Object key, Object value,
                        @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            LuaTable tbl = resolveTable(indexable, key, lib);
            tbl.writeHashEntry(key, value, lib);
        }

        @Specialization(guards = {"key == NIL.asObj() || isNaN(key)", "!isCallOverload(indexable, key, lib)"})
        public static void doKeyError(LuaMetaObject indexable, Object key, Object value,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (key == NIL) {
                throw lError("table index is nil");
            } else {
                throw lError("table index is NaN");
            }
        }

        @Specialization(guards = "isCallOverload(indexable, key, lib)")
        public static void doOverload(LuaMetaObject indexable, Object key, Object value,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            resolveCall(indexable, key, lib).call(indexable, key, value);
        }

        @Fallback
        public static void doTypeError(Object indexable, Object key, Object value) {
            throw lError("trying to index a %s value", luaTypeOf(indexable));
        }

        public static boolean isNaN(Object obj) {
            return obj instanceof Double d && d.isNaN();
        }

        public static boolean isNoOverload(LuaTable tbl, Object key, DynamicObjectLibrary lib) {
            if (!tbl.hasMetatable() || key != NIL && tbl.containsKey(key, lib)) {
                return true;
            }
            LuaTable mtbl = tbl.getMetatable();
            if (!mtbl.containsKey("__newindex", lib)) {
                return true;
            }
            return false;
        }

        public static boolean isTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (!indexable.hasMetatable()) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = mtbl.readHashValue("__newindex", lib);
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
            Object metaObject = mtbl.readHashValue("__newindex", lib);
            if (metaObject instanceof LuaTable innerTable) {
                // maybe this is a lookup that is itself a metacall
                if (isNoOverload(innerTable, key, lib)) {
                    return false;
                } else {
                    return boundaryIsCallOverload(innerTable, key, lib);
                }
            } else {
                // we are for sure calling this value if it is not nil, even though this might
                // result in an error
                return metaObject != NIL;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isCallOverload(indexable, key, lib);
        }

        public static LuaTable resolveTable(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a deferred set into another table
            Object metaObject = indexable.getMetatable().readHashValue("__newindex", lib);
            while (!(metaObject instanceof LuaTable tbl && isNoOverload(tbl, key, lib))) {
                metaObject = (metaObject instanceof LuaTable t ? t.getMetatable() : slowResolve(metaObject)).readHashValue("__newindex", lib);
            }
            return (LuaTable) metaObject;
        }

        @CompilerDirectives.TruffleBoundary
        private static LuaTable slowResolve(Object metaObject) {
            return LuaMetaObject.getMetatable((LuaMetaObject) metaObject);
        }

        public static LuaFunction resolveCall(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a call to some end
            Object prev = indexable;
            Object metaObject = indexable.getMetatable().readHashValue("__newindex", lib);
            while (true) {
                if (metaObject == NIL) {
                    throw lError("trying to call a %s value", luaTypeOf(prev));
                } else if (metaObject instanceof LuaFunction function) {
                    return function;
                }
                prev = metaObject;
                metaObject = ((LuaMetaObject) metaObject).getMetatable().readHashValue("__newindex", lib);
            }
        }

        public static CallTarget funcToCallTarget(LuaFunction function) {
            return function.target().getCallTarget();
        }
    }

    @Operation
    @ImportStatic(LuaNil.class)
    @ConstantOperand(name = "errorOnTypeFail", type = boolean.class)
    public static final class IndexedAccess {
        @Specialization(guards = {
                        "key != NIL.asObj()",
                        "!isNaN(key)",
                        "isNoOverload(table, key, lib)"
        })
        public static Object doDefault(boolean errorOnTypeFail, LuaTable table, Object key,
                        @CachedLibrary(limit = "3") DynamicObjectLibrary lib) {
            return table.readHashValue(tryCoerceKey(key), lib);
        }

        @Specialization(guards = {
                        "key != NIL.asObj()",
                        "!isNaN(key)",
                        "!isNoOverload(indexable, key, lib)",
                        "isTableOverload(indexable, key, lib)",
                        "proto == resolveTable(indexable, key, lib)"
        })
        public static Object doTableOverloadCached(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib,
                        @Cached("resolveTable(indexable, key, lib)") LuaTable proto) {
            return proto.readHashValue(tryCoerceKey(key), lib);
        }

        @Specialization(guards = {
                        "key != NIL.asObj()",
                        "!isNaN(key)",
                        "!isNoOverload(indexable, key, lib)",
                        "isTableOverload(indexable, key, lib)",
        }, replaces = "doTableOverloadCached")
        public static Object doTableOverload(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            LuaTable tbl = resolveTable(indexable, key, lib);
            return tbl.readHashValue(tryCoerceKey(key), lib);
        }

        @Specialization(guards = {
                        "key == NIL.asObj() || isNaN(key)",
                        "isNoOverload(indexable, key, lib) || !isCallOverload(indexable, key, lib)"
        })
        public static Object doKeyError(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            if (key == NIL) {
                throw lError("table index is nil");
            } else {
                throw lError("table index is NaN");
            }
        }

        @Specialization(guards = {
                        "!isNoOverload(indexable, key, lib)",
                        "isCallOverload(indexable, key, lib)"
        })
        public static Object doOverload(boolean errorOnTypeFail, LuaMetaObject indexable, Object key,
                        @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
            Object result = resolveCall(indexable, key, lib).call(indexable, key);
            if (result instanceof Object[] array) {
                return array.length > 0 ? array[0] : NIL;
            } else {
                return result;
            }
        }

        @Fallback
        public static Object doTypeError(boolean errorOnTypeFail, Object indexable, Object key) {
            if (!errorOnTypeFail) {
                return NIL;
            }
            throw lError("trying to index a %s value", luaTypeOf(indexable));
        }

        public static boolean isNaN(Object obj) {
            return obj instanceof Double d && d.isNaN();
        }

        public static boolean isNoOverload(LuaMetaObject metaObj, Object key, DynamicObjectLibrary lib) {
            if (metaObj instanceof LuaTable tbl && (!tbl.hasMetatable() || key != NIL && !isNaN(key) && tbl.containsKey(key, lib))) {
                return true;
            }
            LuaTable mtbl = metaObj.getMetatable();
            if (!mtbl.containsKey("__index", lib)) {
                return true;
            }
            return false;
        }

        public static boolean isTableOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            if (indexable instanceof LuaTable t && !t.hasMetatable() || !LuaMetaObject.hasMetatable(indexable)) {
                return false;
            }
            LuaTable mtbl = indexable.getMetatable();
            Object metaObject = mtbl.readHashValue("__index", lib);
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
            Object metaObject = mtbl.readHashValue("__index", lib);
            if (metaObject instanceof LuaTable innerTable) {
                // maybe this is a lookup that is itself a metacall
                if (isNoOverload(innerTable, key, lib)) {
                    return false;
                } else {
                    return boundaryIsCallOverload(innerTable, key, lib);
                }
            } else {
                // we are for sure calling this value if it is not nil, even though this might
                // result in an error
                return metaObject != NIL;
            }
        }

        @CompilerDirectives.TruffleBoundary
        private static boolean boundaryIsCallOverload(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // slow path for recursive metatable resolution
            return isCallOverload(indexable, key, lib);
        }

        public static LuaTable resolveTable(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a deferred set into another table
            Object metaObject = indexable.getMetatable().readHashValue("__index", lib);
            while (!(metaObject instanceof LuaTable tbl && isNoOverload(tbl, key, lib))) {
                metaObject = (metaObject instanceof LuaTable t ? t.getMetatable() : slowResolve(metaObject)).readHashValue("__index", lib);
            }
            return metaObject instanceof LuaTable t ? t : null;
        }

        @CompilerDirectives.TruffleBoundary
        private static LuaTable slowResolve(Object metaObject) {
            return LuaMetaObject.getMetatable((LuaMetaObject) metaObject);
        }

        public static LuaFunction resolveCall(LuaMetaObject indexable, Object key, DynamicObjectLibrary lib) {
            // this method assumes that this is a call to some end
            Object prev = indexable;
            Object metaObject = indexable.getMetatable().readHashValue("__index", lib);
            while (true) {
                if (metaObject == NIL) {
                    throw lError("trying to call a %s value", luaTypeOf(prev));
                } else if (metaObject instanceof LuaFunction function) {
                    return function;
                }
                prev = metaObject;
                metaObject = ((LuaMetaObject) metaObject).getMetatable().readHashValue("__index", lib);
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
        public static Object doCall(Supplier<?> func) {
            return get(func);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object get(Supplier<?> func) {
            return ((Supplier<Object>) func).get();
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = Function.class)
    public static final class BuiltinFunction {
        @Specialization
        public static Object doCall(Function<?, ?> func, Object arg0) {
            return apply(func, arg0);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(Function<?, ?> func, Object arg0) {
            return ((Function<Object, Object>) func).apply(arg0);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = BiFunction.class)
    public static final class BuiltinBiFunction {
        @Specialization
        public static Object doCall(BiFunction<?, ?, ?> func, Object arg0, Object arg1) {
            return apply(func, arg0, arg1);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(BiFunction<?, ?, ?> func, Object arg0, Object arg1) {
            return ((BiFunction<Object, Object, Object>) func).apply(arg0, arg1);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = TriFunction.class)
    public static final class BuiltinTriFunction {
        @Specialization
        public static Object doCall(TriFunction<?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2) {
            return apply(func, arg0, arg1, arg2);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(TriFunction<?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2) {
            return ((TriFunction<Object, Object, Object, Object>) func).apply(arg0, arg1, arg2);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = QuadFunction.class)
    public static final class BuiltinQuadFunction {
        @Specialization
        public static Object doCall(QuadFunction<?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3) {
            return apply(func, arg0, arg1, arg2, arg3);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(QuadFunction<?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3) {
            return ((QuadFunction<Object, Object, Object, Object, Object>) func).apply(arg0, arg1, arg2, arg3);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = QuintFunction.class)
    public static final class BuiltinQuintFunction {
        @Specialization
        public static Object doCall(QuintFunction<?, ?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3, Object arg4) {
            return apply(func, arg0, arg1, arg2, arg3, arg4);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(QuintFunction<?, ?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3, Object arg4) {
            return ((QuintFunction<Object, Object, Object, Object, Object, Object>) func).apply(arg0, arg1, arg2, arg3, arg4);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = Consumer.class)
    public static final class BuiltinConsumer {
        @Specialization
        public static Object doCall(Consumer<?> func, Object arg0) {
            accept(func, arg0);
            return NIL;
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static void accept(Consumer<?> func, Object arg0) {
            ((Consumer<Object>) func).accept(arg0);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = BiConsumer.class)
    public static final class BuiltinBiConsumer {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(BiConsumer<?, ?> func, Object arg0, Object arg1) {
            accept(func, arg0, arg1);
            return NIL;
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static void accept(BiConsumer<?, ?> func, Object arg0, Object arg1) {
            ((BiConsumer<Object, Object>) func).accept(arg0, arg1);
        }
    }

    @Operation
    @ConstantOperand(name = "func", type = TriConsumer.class)
    public static final class BuiltinTriConsumer {
        @Specialization
        @SuppressWarnings("unchecked")
        public static Object doCall(TriConsumer<?, ?, ?> func, Object arg0, Object arg1, Object arg2) {
            accept(func, arg0, arg1, arg2);
            return NIL;
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static void accept(TriConsumer<?, ?, ?> func, Object arg0, Object arg1, Object arg2) {
            ((TriConsumer<Object, Object, Object>) func).accept(arg0, arg1, arg2);
        }
    }

    @Operation
    @ConstantOperand(name = "lang", type = LuaLanguage.class)
    @ConstantOperand(name = "func", type = QuintFunction.class)
    public static final class BuiltinLanguageQuintFunction {
        @Specialization
        public static Object doCall(LuaLanguage lang, QuintFunction<?, ?, ?, ?, ?, ?> func, Object arg0, Object arg1, Object arg2, Object arg3) {
            return apply(func, lang, arg0, arg1, arg2, arg3);
        }

        @SuppressWarnings("unchecked")
        @CompilerDirectives.TruffleBoundary
        private static Object apply(QuintFunction<?, ?, ?, ?, ?, ?> func, Object lang, Object arg0, Object arg1, Object arg2, Object arg3) {
            return ((QuintFunction<Object, Object, Object, Object, Object, Object>) func).apply(lang, arg0, arg1, arg2, arg3);
        }
    }
}
