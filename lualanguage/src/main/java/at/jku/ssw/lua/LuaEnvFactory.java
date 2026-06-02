package at.jku.ssw.lua;

import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.stdlib.LOs;
import at.jku.ssw.lua.stdlib.LString;
import at.jku.ssw.lua.types.LuaTable;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.library.LibraryFactory;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static at.jku.ssw.lua.stdlib.LGlobals.pcall;

public class LuaEnvFactory {

    private final LuaLanguage lang;
    private final LuaTable env;
    private final DynamicObjectLibrary lib;

    private LuaEnvFactory(LuaLanguage lang, LuaTable env, DynamicObjectLibrary lib) {
        this.lang = lang;
        this.env = env;
        this.lib = lib;
    }

    public static LuaEnvFactory of(LuaLanguage lang) {
        LuaTable env = lang.createTable();
        DynamicObjectLibrary lib = LibraryFactory.resolve(DynamicObjectLibrary.class).getUncached(env);
        return new LuaEnvFactory(lang, env, lib);
    }

    public LuaTable createEnv() {
        env.writeHashEntry("getmetatable", wrap(obj -> LGlobals.getmetatable(obj, lib)), lib);
        env.writeHashEntry("setmetatable", wrap(LGlobals::setmetatable), lib);
        env.writeHashEntry("print", wrapVariadicVoid(LGlobals::print), lib);
        env.writeHashEntry("error", wrapVoid(LGlobals::error), lib);

        env.writeHashEntry("tostring", wrap(LGlobals::tostring), lib);
        env.writeHashEntry("tonumber", wrap(LGlobals::tonumber), lib);

        env.writeHashEntry("pcall", pcall(env), lib);

        env.writeHashEntry("load", wrap(LGlobals::load), lib);
        env.writeHashEntry("assert", wrapVariadic(LGlobals::luaAssert), lib);
        env.writeHashEntry("rawequal", wrap(LGlobals::rawequal), lib);

        env.writeHashEntry("rawget", LGlobals.rawget(env), lib);
        env.writeHashEntry("rawset", LGlobals.rawset(env), lib);

        env.writeHashEntry("string", createString(), lib);
        env.writeHashEntry("os", createOs(), lib);
        env.writeHashEntry("_EXT", createExt(), lib);

        return env;
    }

    public LuaTable createString() {
        LuaTable str = lang.createTable();
        str.writeHashEntry("format", wrapVariadic((BiFunction<Object, Object[], ? extends Object>) LString::format), lib);
        return str;
    }

    public LuaTable createOs() {
        LuaTable os = lang.createTable();
        os.writeHashEntry("clock", wrap(LOs::clock), lib);
        return os;
    }

    public LuaTable createExt() {
        LuaTable ext = lang.createTable();
        ext.writeHashEntry("string", env.readHashValue("string", lib), lib);
        return ext;
    }


    /*
     * standard method wrapping helpers
     */
    public LuaBytecodeRootNode wrap(Supplier<? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinSupplier();
            b.emitLoadConstant(func);
            b.endBuiltinSupplier();
            b.endReturn();
            b.endRoot().setConstants(0, false, env);
        }).getNode(0);
    }

    public LuaBytecodeRootNode wrap(Function<Object, ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(1, false, env);
        }).getNode(0);
    }

    public LuaBytecodeRootNode wrap(BiFunction<Object, Object, ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(2, false, env);
        }).getNode(0);
    }

    public LuaBytecodeRootNode wrapVoid(Consumer<Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(1, false, env);
        }).getNode(0);
    }


    /*
     * variadic method wrapping helpers
     */
    public LuaBytecodeRootNode wrapVariadicVoid(Consumer<Object[]> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(1, true, env);
        }).getNode(0);
    }

    public LuaBytecodeRootNode wrapVariadic(Function<Object[], ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(1, true, env);
        }).getNode(0);
    }

    public LuaBytecodeRootNode wrapVariadic(BiFunction<Object, Object[], ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction();
            b.emitLoadConstant(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(2, true, env);
        }).getNode(0);
    }
}
