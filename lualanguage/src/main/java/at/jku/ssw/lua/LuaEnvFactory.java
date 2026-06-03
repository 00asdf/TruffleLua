package at.jku.ssw.lua;

import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.stdlib.LOs;
import at.jku.ssw.lua.stdlib.LString;
import at.jku.ssw.lua.types.LuaTable;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.library.LibraryFactory;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import java.util.function.*;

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
        env.writeHashEntry("assert", wrapVariadic(LGlobals::luaAssert), lib);
        // dofile
        env.writeHashEntry("dofile", LGlobals.dofile(), lib);
        env.writeHashEntry("error", wrapVoid(LGlobals::error), lib);
        env.writeHashEntry("_G", env, lib);
        env.writeHashEntry("getmetatable", wrap(obj -> LGlobals.getmetatable(obj, lib)), lib);
        // ipairs
        env.writeHashEntry("load", wrap(LGlobals::load), lib);
        // loadfile
        // next
        // pairs
        env.writeHashEntry("pcall", pcall(env), lib);
        env.writeHashEntry("print", wrapVariadicVoid(LGlobals::print), lib);
        env.writeHashEntry("rawequal", wrap(LGlobals::rawequal), lib);
        env.writeHashEntry("rawget", LGlobals.rawget(env), lib);
        // rawlen
        env.writeHashEntry("rawset", LGlobals.rawset(env), lib);
        // select
        env.writeHashEntry("setmetatable", wrap(LGlobals::setmetatable), lib);
        env.writeHashEntry("tonumber", wrap(LGlobals::tonumber), lib);
        env.writeHashEntry("tostring", wrap(LGlobals::tostring), lib);
        // type
        env.writeHashEntry("_VERSION", "Lua 5.4", lib);
        // warn
        // xpcall

        // _ENV.coroutine
        env.writeHashEntry("package", createPackage(), lib);
        env.writeHashEntry("string", createString(), lib);
        env.writeHashEntry("table", createTable(), lib);
        env.writeHashEntry("math", createTable(), lib);
        env.writeHashEntry("io", createIO(), lib);
        env.writeHashEntry("os", createOs(), lib);
        env.writeHashEntry("debug", createDebug(), lib);

        env.writeHashEntry("require", LGlobals.require(env, lang, lib), lib);

        env.writeHashEntry("_EXT", createExt(), lib);

        return env;
    }

    private LuaTable createPackage() {
        LuaTable pack = lang.createTable();

        return pack;
    }

    private LuaTable createString() {
        LuaTable str = lang.createTable();
        str.writeHashEntry("format", wrapBiVariadic(LString::format), lib);
        return str;
    }

    private LuaTable createTable() {
        LuaTable tbl = lang.createTable();

        return tbl;
    }

    private LuaTable createMath() {
        LuaTable math = lang.createTable();

        return math;
    }

    private LuaTable createIO() {
        LuaTable io = lang.createTable();

        return io;
    }

    private LuaTable createOs() {
        LuaTable os = lang.createTable();
        os.writeHashEntry("clock", wrap(LOs::clock), lib);
        os.writeHashEntry("exit", wrapVoid(LOs::exit), lib);
        return os;
    }

    private LuaTable createDebug() {
        LuaTable debug = lang.createTable();

        return debug;
    }

    private LuaTable createExt() {
        LuaTable ext = lang.createTable();
        ext.writeHashEntry("string", env.readHashValue("string", lib), lib);
        return ext;
    }


    /*
     * standard method wrapping helpers
     */
    private LuaBytecodeRootNode wrap(Supplier<? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.emitBuiltinSupplier(func);
            b.endReturn();
            b.endRoot().setConstants(0, false, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrap(Function<Object, ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(1, false, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrap(BiFunction<Object, Object, ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(2, false, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrapVoid(Consumer<Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(1, false, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrapVoid(BiConsumer<Object, Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiConsumer(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiConsumer();
            b.endReturn();
            b.endRoot().setConstants(2, false, env);
        }).getNode(0);
    }


    /*
     * variadic method wrapping helpers
     */
    private LuaBytecodeRootNode wrapVariadicVoid(Consumer<Object[]> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(1, true, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrapVariadic(Function<Object[], ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(1, true, env);
        }).getNode(0);
    }

    private LuaBytecodeRootNode wrapBiVariadic(BiFunction<Object, Object[], ? extends Object> func) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(2, true, env);
        }).getNode(0);
    }
}
