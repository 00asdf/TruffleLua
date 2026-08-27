package at.jku.ssw.lua.launcher;

import java.io.IOException;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.Test;

import com.oracle.truffle.api.TruffleStackTrace;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaExitException;

public class Playground {

    @SuppressWarnings("rawtypes") private static final Consumer NOP = ignored -> {
    };

    @SuppressWarnings("unchecked")
    private static <T> Consumer<T> getNop() {
        return NOP;
    }

    @Test
    public void aLotOfFun() {
        runLuaChecked(r -> {
            String strified = r.toString();
            System.out.println("\nJAVA RESULT: " + strified);
        }, """
                        print("started ...")

                        local myUpValue = "initial upvalue state"
                        local function printTheValue()
                            print(myUpValue)
                        end
                        printTheValue()
                        myUpValue = "other upvalue state"
                        printTheValue()

                        local myObj = {
                            myField = "testing field"
                        }
                        function myObj:theMethod(msg)
                            print(msg, self.myField)
                        end
                        print(myObj.theMethod)
                        myObj:theMethod("contents of the field:")

                        local a, b = "original a", "original b"
                        a, b = b, a
                        print("now a:", a)
                        print("now b:", b)
                        local t = {
                            testKey = 1,
                            "!",
                        }
                        local c
                        t[5], c = a, b
                        print(t[5], c)
                        hidden = {}
                        setmetatable(t, {
                            __newindex = function(t, k, v) hidden[k] = v end
                        })
                        t[2] = "?"
                        -- exclamation = "!"
                        local function concat(a, b)
                            return a..b
                        end
                        local myString = "Hello World" .. t[1] .. hidden[2] .. concat(...)
                        print("This is Lua")
                        for i = 1, 9223372036854775807, 4611686018427387904 do
                            print(i)
                        end
                        print(pcall(function() error("my error message") end))
                        print()

                        function loading()
                            load("print('nested in load')")()
                        end
                        loading()

                        local metaCall = setmetatable({}, {__call = function() print("successful meta call") end})
                        metaCall()

                        ;(function() end)() -- nop

                        _EXT["nil"] = {
                            test = function(self)
                                print("found extension of nil")
                            end
                        }
                        nil:test()

                        print("format test '%s'":format("haha"))

                        local multival1, multival2 = (function() return "ha 1", "ha 2" end)()
                        print(multival1, multival2)

                        return myString
                        """, " and more", ", maybe");
    }

    @Test
    public void upValues() {
        runLua("""
                        local constUp = "i am a constant string"
                        local function pConstUp()
                            print(constUp)
                        end
                        pConstUp()
                        print()

                        local mutUp = "i am the original mutable string"
                        local function pMutUp()
                            print(mutUp)
                        end
                        pMutUp()
                        mutUp = "i am the altered mutable string"
                        pMutUp()
                        print()

                        """);
    }

    @Test
    public void awfyHarnessBug() {
        runLua("""
                        local function sayHi()
                            print("hi")
                        end
                        local tbl = {
                            field = "value"
                        }
                        function tbl:doTheThing()
                            print(self.field)
                            sayHi()
                        end
                        tbl:doTheThing()
                        """);
    }

    @Test
    public void desugaredForLoop() {
        runLua("""
                        local tbl = {
                            key_a = 1,
                            key_b = 2,
                            [1000] = 3,
                        }
                        do
                            local n, t, internal_k, finisher<close> = pairs(tbl)
                            while true do
                                local v
                                internal_k, v = n(t, internal_k)
                                if internal_k == nil then
                                    break
                                end
                                local k = internal_k
                                -- body
                                print(k, v)
                            end
                        end
                        """);
    }

    @Test
    public void foreachTest() {
        runLua("""
                        local tbl = {
                            key_a = 1,
                            key_b = 2,
                            [1000] = 3,
                        }
                        for k, v in pairs(tbl) do
                            print(k, v)
                        end
                        """);
    }

    @Test
    public void arithmeticMeta() {
        runLua("""
                        local t = setmetatable({}, { __add = function(tbl, other)
                            tbl[#tbl + 1] = other
                            return tbl
                        end })
                        t = t + "a"
                        t = t + "b"
                        t = t + "c"
                        t = t + "d"
                        t = t + "e"
                        for i = 1, #t do
                            print(i, t[i])
                        end
                        """);
    }

    @Test
    public void doubleClosureTest() {
        runLua("""
                        local ONE = 1
                        local TWO = 2
                        local function createFun()
                            local a = ONE
                            return function()
                                assert(TWO == 2, "wrong capture: "..TWO)
                            end
                        end
                        createFun()()
                        """);
    }

    @Test
    public void closureCreationIssue() {
        runLua("""
                        function assertSingleValue(a, b)
                            assert(b == nil, "not a single value")
                        end

                        local NO_WORK<const> = nil
                        local DeviceTaskDataRecord<const> = { _CLASS = 'DeviceTaskDataRecord' }
                        do
                            function DeviceTaskDataRecord.new()
                                return setmetatable({ id = 0 }, { __index = DeviceTaskDataRecord })
                            end
                        end

                        local Scheduler<const> = { _CLASS = 'Scheduler' }
                        do
                            local WORK_PACKET_KIND = 1
                            local DATA_SIZE = 4

                            function Scheduler.new()
                                local obj = { task_list = NO_TASK }
                                return setmetatable(obj, { __index = Scheduler })
                            end
                            function Scheduler:create_task(data, fn)
                                return fn
                            end
                            function Scheduler:create_device()
                                globalSelf = self
                                return self:create_task(
                                    DeviceTaskDataRecord.new(),
                                    function(packet, data)
                                        print(packet)
                                        assertSingleValue(packet)
                                        assert(NO_WORK == nil, "weird NO_WORK")
                                        assert(WORK_PACKET_KIND == 1, "weird WORK_PACKET_KIND")
                                        assert(self == globalSelf, "weird self")
                                        assert(DATA_SIZE == 4, "weird DATA_SIZE")
                                        packet = nil
                                    end
                                )
                            end
                        end

                        Scheduler.new():create_device()({}, 1)
                        """);
    }

    @Test
    public void testMetaShenanigans() {
        runLua("""
                        function wrapLogged(tbl, printGet)
                            local function logGet(inner, k)
                                local v = tbl[k]
                                if printGet then
                                    print("GETTING", tbl, k, "yields", v)
                                end
                                return v
                            end
                            local function logSet(inner, k, v)
                                print("SETTING", tbl, k, v)
                                tbl[k] = v;
                            end
                            return setmetatable({}, {
                                __index = logGet,
                                __newindex = logSet
                            })
                        end
                        local t = wrapLogged({
                            f1 = 1,
                            f2 = 2,
                        })
                        t.f1 = "nuval"
                        local a = t.f2
                        """);
    }

    @Test
    public void simpleGetterMetaCall() {
        runLua("""
                        local capture = 3
                        local t = setmetatable({}, {
                            __index = function(t, k)
                                print("hi")
                                local b = capture
                                print("hi2")
                                print(t, k)
                            end
                        })
                        local a = t[1]
                        """);
    }

    @Test
    public void simpleSetterMetaCall() {
        runLua("""
                        local capture = {}
                        local t = setmetatable({}, {
                            __newindex = function (inner, k, v)
                                print("SETTING", capture, k, v)
                                capture[k] = v;
                                print("still alive set END")
                            end
                        })
                        t[1] = "test"
                        """);
    }

    @Test
    public void helloWorld() {
        runLua("print('Hello World! :D'); return 0");
    }

    @Test
    public void testEmpty() {
        runLua("");
    }

    @Test
    public void testSorted() {
        runLua("""
                        local t = {3, 2, 1}
                        table.sort(t)
                        for i=1, 3 do
                            if not t[i] == i then
                                error()
                            end
                        end
                        """);
    }

    @Test
    public void testIpairs() {
        runLua("""
                        print("#break")
                        local t = {1, 2, 3}
                        print(#t)
                        for k, v in ipairs(t) do
                            print("ipairs", k, v)
                        end
                        """);
    }

    @Test
    public void testPairs() {
        runLua("""
                        print("#break")
                        for k, v in pairs({table = "contents", another = "entry"}) do
                            print(k, v)
                        end
                        """);
    }

    @Test
    public void testClosableRethrow() {
        runLua("""
                        local function f()
                            local a<close> = setmetatable({}, {
                                __close = function(tbl, e)
                                    print("closing with error", tbl, e)
                                end
                            })
                            error("controlled error")
                        end
                        local ok, res = pcall(f)
                        if ok then
                            error("test failed")
                        end
                        """);
    }

    public static void runLua(String code, Object... args) {
        runLua(getNop(), code, args);
    }

    public static void runLua(Consumer<Value> envModifier, String code, Object... args) {
        runLuaChecked(envModifier, getNop(), code, args);
    }

    public static void runLuaChecked(Consumer<Value> resultChecker, String code, Object... args) {
        runLuaChecked(getNop(), resultChecker, code, args);
    }

    public static void runLuaChecked(Consumer<Value> envModifier, Consumer<Value> resultChecker, String code, Object... args) {
        try (var ctx = Context.newBuilder(LuaLanguage.ID).in(System.in).out(System.out).allowAllAccess(true).build()) {
            Value env = LuaLanguage.eval(ctx, "internal_env_getter", "return _ENV");
            envModifier.accept(env);
            Value result = LuaLanguage.eval(ctx, "test.lua", code, args);
            resultChecker.accept(result);
        } catch (IOException e) {
            throw new RuntimeException(e);
        } catch (PolyglotException e) {
            e.printStackTrace();
            Value guestThrow = e.getGuestObject();
            if (guestThrow != null && guestThrow.isException()) {
                Exception actualException = guestThrow.as(Exception.class);
                semiNiceTruffleStackFormat(actualException);
                if (actualException instanceof LuaError error) {
                    System.err.println("LuaError: %s\n%s".formatted(
                                    LGlobals.tostring(error.msg),
                                    semiNiceTruffleStackFormat(error)));
                    System.exit(1);
                    throw new IllegalStateException("unreachable");
                } else if (actualException instanceof LuaExitException exit) {
                    // this is a normal exit, we quit executing
                    System.exit((int) exit.status);
                    throw new IllegalStateException("unreachable");
                } else {
                    throw new UnsupportedOperationException(actualException);
                }
            } else {
                throw new RuntimeException(e);
            }
        }
    }

    public static String semiNiceTruffleStackFormat(Exception error) {
        return TruffleStackTrace.getStackTrace(error).stream().map(e -> ((LuaBytecodeRootNode) e.getTarget().getRootNode()).getInternalName() + " := " + e).collect(Collectors.joining("\n"));
    }
}
