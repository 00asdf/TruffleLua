package at.jku.ssw.lua;

import at.jku.ssw.lua.stdlib.*;
import at.jku.ssw.lua.types.LuaFunction;
import at.jku.ssw.lua.types.LuaTable;
import at.jku.ssw.lua.utils.QuadFunction;
import at.jku.ssw.lua.utils.TriFunction;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.library.LibraryFactory;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import java.util.function.*;

import static at.jku.ssw.lua.stdlib.LGlobals.pcall_;

public class LuaEnvFactory {

    private final LuaLanguage lang;
    private final LuaTable env;
    private final DynamicObjectLibrary lib;
    private String luaPath;

    private LuaEnvFactory(LuaLanguage lang, LuaTable env, DynamicObjectLibrary lib) {
        this.lang = lang;
        this.env = env;
        this.lib = lib;
        luaPath = "";
    }

    public static LuaEnvFactory of(LuaLanguage lang) {
        LuaTable env = lang.createTable();
        DynamicObjectLibrary lib = LibraryFactory.resolve(DynamicObjectLibrary.class).getUncached(env);
        return new LuaEnvFactory(lang, env, lib);
    }

    public LuaEnvFactory path(String luaPath) {
        this.luaPath = luaPath;
        return this;
    }

    public LuaTable createEnv() {
        env.writeHashEntry("assert", wrapVariadic(LGlobals::luaAssert, "assert"), lib);
        // dofile
        env.writeHashEntry("dofile", LGlobals.dofile_(), lib);
        env.writeHashEntry("error", wrapVoid(LGlobals::error, "error"), lib);
        env.writeHashEntry("_G", env, lib);
        env.writeHashEntry("getmetatable", wrap(obj -> LGlobals.getmetatable(obj, lib), "getmetatable"), lib);
        // ipairs
        env.writeHashEntry("load", wrap(LGlobals::load, "load"), lib);
        // loadfile
        LuaFunction luaNext = wrap(LGlobals::next, "next");
        env.writeHashEntry("next", luaNext, lib);
        env.writeHashEntry("pairs", LGlobals.pairs_(luaNext), lib);
        env.writeHashEntry("pcall", pcall_(env), lib);
        env.writeHashEntry("print", wrapVariadicVoid(LGlobals::print, "print"), lib);
        env.writeHashEntry("rawequal", wrap(LGlobals::rawequal, "rawequal"), lib);
        env.writeHashEntry("rawget", LGlobals.rawget_(env), lib);
        // rawlen
        env.writeHashEntry("rawset", LGlobals.rawset_(env), lib);
        // select
        env.writeHashEntry("setmetatable", wrap(LGlobals::setmetatable, "setmetatable"), lib);
        env.writeHashEntry("tonumber", wrap(LGlobals::tonumber, "tonumber"), lib);
        env.writeHashEntry("tostring", wrap(LGlobals::tostring, "tostring"), lib);
        // type
        env.writeHashEntry("type", wrap(LGlobals::type, "type"), lib);
        env.writeHashEntry("_VERSION", "Lua 5.4", lib);
        // warn
        // xpcall

        // _ENV.coroutine
        env.writeHashEntry("package", createPackage(), lib);
        env.writeHashEntry("string", createString(), lib);
        env.writeHashEntry("table", createTable(), lib);
        env.writeHashEntry("math", createMath(), lib);
        env.writeHashEntry("io", createIO(), lib);
        env.writeHashEntry("os", createOs(), lib);
        env.writeHashEntry("debug", createDebug(), lib);

        env.writeHashEntry("require", LGlobals.require(env, lang, lib), lib);

        env.writeHashEntry("_EXT", createExt(), lib);

        return env;
    }

    private LuaTable createPackage() {
        LuaTable pack = lang.createTable();
        pack.writeHashEntry("config", LPackage.config(), lib);
        // cpath
        pack.writeHashEntry("loaded", lang.createTable(), lib);
        // loadlib
        pack.writeHashEntry("path", luaPath, lib);
        pack.writeHashEntry("preload", lang.createTable(), lib);
        pack.writeHashEntry("searchpath", wrap(LPackage::searchpath, "package.searchpath"), lib);
        pack.writeHashEntry("searchers", LPackage.searchers(env, pack, lang, lib), lib);
        return pack;
    }

    private LuaTable createString() {
        LuaTable str = lang.createTable();
        str.writeHashEntry("format", wrapBiVariadic(LString::format, "string.format"), lib);
        str.writeHashEntry("lower", wrap(LString::lower, "string.lower"), lib);
        str.writeHashEntry("sub", wrap(LString::sub, "string.sub"), lib);
        return str;
    }

    private LuaTable createTable() {
        LuaTable tbl = lang.createTable();

        return tbl;
    }

    private LuaTable createMath() {
        LuaTable math = lang.createTable();
        math.writeHashEntry("abs", wrap(LMath::abs, "math.abs"), lib);
        math.writeHashEntry("cos", wrap(LMath::cos, "math.cos"), lib);
        math.writeHashEntry("floor", wrap(LMath::floor, "math.floor"), lib);
        math.writeHashEntry("max", LMath.max_(), lib);
        math.writeHashEntry("min", LMath.min_(), lib);
        math.writeHashEntry("sin", wrap(LMath::sin, "math.sin"), lib);
        math.writeHashEntry("sqrt", wrap(LMath::sqrt, "math.sqrt"), lib);
        return math;
    }

    private LuaTable createIO() {
        LuaTable io = lang.createTable();

        return io;
    }

    private LuaTable createOs() {
        LuaTable os = lang.createTable();
        os.writeHashEntry("clock", wrap(LOs::clock, "os.clock"), lib);
        os.writeHashEntry("exit", wrapVoid(LOs::exit, "os.exit"), lib);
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
    private LuaFunction wrap(Supplier<? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.emitBuiltinSupplier(func);
            b.endReturn();
            b.endRoot().setConstants(false, 0, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrap(Function<Object, ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrap(BiFunction<Object, Object, ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrap(TriFunction<Object, Object, Object, ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinTriFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.endBuiltinTriFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 3, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrap(QuadFunction<Object, Object, Object, Object, ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinQuadFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.emitLoadArgument(3);
            b.endBuiltinQuadFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 4, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrapVoid(Consumer<Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrapVoid(BiConsumer<Object, Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiConsumer(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiConsumer();
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, env, name);
        }).getNode(0).wrapNoCaptures();
    }


    /*
     * variadic method wrapping helpers
     */
    private LuaFunction wrapVariadicVoid(Consumer<Object[]> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinConsumer(func);
            b.emitLoadArgument(0);
            b.endBuiltinConsumer();
            b.endReturn();
            b.endRoot().setConstants(false, 1, true, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrapVariadic(Function<Object[], ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(func);
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 1, true, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    private LuaFunction wrapBiVariadic(BiFunction<Object, Object[], ? extends Object> func, String name) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinBiFunction(func);
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endBuiltinBiFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 2, true, env, name);
        }).getNode(0).wrapNoCaptures();
    }

    @Deprecated
    public static void emitDebugPrint(LuaBytecodeRootNodeGen.Builder b, String fmt) {
        b.beginBuiltinConsumer(msg -> System.out.println(msg));
        b.emitLoadConstant("__DEBUG PRINT__ " + fmt);
        b.endBuiltinConsumer();
    }

    @Deprecated
    public static void emitDebugPrint(LuaBytecodeRootNodeGen.Builder b, String fmt, Object objs) {
        b.beginBuiltinConsumer(msg -> System.out.println(msg));
        b.emitLoadConstant("__DEBUG PRINT__ " + fmt.formatted(objs));
        b.endBuiltinConsumer();
    }

    @Deprecated
    public static void emitDebugPrintValue(LuaBytecodeRootNodeGen.Builder b, String fmt, Runnable valueCreator) {
        b.beginBuiltinBiConsumer((msg, l) -> System.out.printf(msg + "\n", l));
        b.emitLoadConstant("__DEBUG PRINT__ " + fmt.formatted(fmt));
        valueCreator.run();
        b.endBuiltinBiConsumer();
    }
}
