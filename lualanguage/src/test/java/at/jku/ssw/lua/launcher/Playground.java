package at.jku.ssw.lua.launcher;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaEnvFactory;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.LuaBytecodeParser;
import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.types.LuaExitException;
import com.oracle.truffle.api.TruffleStackTrace;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

public class Playground {

    @Test
    public void aLotOfFun() {
        String src = """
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
                """;
        var myEnv = LuaEnvFactory.of(LuaLanguage.LANG_INSTANCE).createEnv();
        var parser = new LuaBytecodeParser("megatest.lua", src, myEnv);
        var rootNode = LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, parser).getNode(0);
        Object result = rootNode.getCallTarget().call((Object) new Object[]{" and more", ", maybe"});
        String strified = result instanceof Object[] rarr ? Arrays.toString(rarr) : Objects.toString(result);
        System.out.println("\nJAVA RESULT: " + strified);
    }


    @Test
    public void upValues() {
        String src = """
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
                
                """;

        var env = LuaEnvFactory.of(LuaLanguage.LANG_INSTANCE).createEnv();
        var rootFunc = LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, new LuaBytecodeParser("upvalues.lua", src, env))
                .getNode(0).wrapNoCaptures();
        rootFunc.call();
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
    public void internalNextTest() {
        var env = LuaEnvFactory.of(LuaLanguage.LANG_INSTANCE).createEnv();
        var kv = LGlobals.next(env, "print");
        int a = 0;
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

    public static Object runLua(String src) {
        var env = LuaEnvFactory.of(LuaLanguage.LANG_INSTANCE).createEnv();
        var rootFunc = LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, new LuaBytecodeParser("main.lua", src, env))
                .getNode(0).wrapNoCaptures();
        try {
            var result = rootFunc.call();
            return result;
        } catch (LuaExitException exit) {
            // this is a normal exit, we quit executing
            return exit.status;
        } catch (Exception error) {
            System.err.println("%s\n%s".formatted(
                    LGlobals.tostring(error.getMessage()),
                    semiNiceTruffleStackFormat(error)));
            throw error;
        }
    }

    public static String semiNiceTruffleStackFormat(Exception error) {
        return TruffleStackTrace.getStackTrace(error).stream()
                .map(e -> ((LuaBytecodeRootNode) e.getTarget().getRootNode()).getInternalName() + " := " + e)
                .collect(Collectors.joining("\n"));
    }
}
