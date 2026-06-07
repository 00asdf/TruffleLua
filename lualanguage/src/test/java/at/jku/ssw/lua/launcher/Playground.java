package at.jku.ssw.lua.launcher;

import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaEnvFactory;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.LuaBytecodeParser;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Objects;

public class Playground {

    @Test
    public void aLotOfFun() {
        String src = """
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
        var parser = new LuaBytecodeParser(src, LuaEnvFactory.of(LuaLanguage.LANG_INSTANCE).createEnv());
        var rootNode = LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, parser).getNode(0);
        Object result = rootNode.getCallTarget().call((Object) new Object[]{" and more", ", maybe"});
        String strified = result instanceof Object[] rarr ? Arrays.toString(rarr) : Objects.toString(result);
        System.out.println("\nJAVA RESULT: " + strified);
    }
}
