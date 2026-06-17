package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.LuaBytecodeParser;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaFunction;
import at.jku.ssw.lua.types.LuaMetaObject;
import at.jku.ssw.lua.types.LuaTable;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleStackTrace;
import com.oracle.truffle.api.TruffleStackTraceElement;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static at.jku.ssw.lua.LuaBytecodeRootNode.coerceStringToNumber;
import static at.jku.ssw.lua.LuaBytecodeRootNode.luaTypeOf;

public class LGlobals {

    public static LuaFunction pcall(Object env) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginTryCatch();
            // try: return true, arg0(...)
            b.beginReturn();
            b.beginPackAsMultivalue();
            b.emitLoadConstant(true);
            b.beginFunctionCall();
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endFunctionCall();
            b.endPackAsMultivalue();
            b.endReturn();
            // catch: return false, objectOf(currentError)
            b.beginBlock();
            b.beginReturn();
            b.beginPackAsMultivalue();
            b.emitLoadConstant(false);
            b.beginGetErrorObject();
            b.emitLoadException();
            b.endGetErrorObject();
            b.endPackAsMultivalue();
            b.endReturn();
            b.endBlock();
            b.endTryCatch();
            b.endRoot().setConstants(false, 2, true, env, "pcall");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction rawget(Object env) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginRawTableAccess("bad argument #1 to 'rawget' (table expected, got %s)");
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.endRawTableAccess();
            b.endRoot().setConstants(false, 2, false, env, "rawget");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction rawset(Object env) {
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginRawTableStore("bad argument #1 to 'rawset' (table expected, got %s)");
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.endRawTableStore();
            b.endRoot().setConstants(false, 3, false, env, "rawset");
        }).getNode(0).wrapNoCaptures();
    }

    public static Object getmetatable(Object obj, DynamicObjectLibrary lib) {
        if (!(obj instanceof LuaMetaObject mobj)) {
            return null;
        }
        LuaTable mtbl = mobj.getMetatable();
        Object metameta = mtbl.readHashValue("__metatable", lib);
        return mtbl == null ? mtbl : metameta;
    }

    public static LuaTable setmetatable(Object obj, Object meta) {
        if (!(obj instanceof LuaTable tbl)) {
            throw new LuaError("bad argument #1 to 'setmetatable' (table expected, got %s)".formatted(luaTypeOf(obj)));
        }
        if (!(meta instanceof LuaTable mtbl)) {
            throw new LuaError("bad argument #2 to 'setmetatable' (nil or table expected, got %s)".formatted(luaTypeOf(meta)));
        }
        tbl.metatable = mtbl;
        return tbl;
    }

    public static String tostring(Object obj) {
        // TODO enable meta
        return switch (obj) {
            case null -> "nil";
            case String s -> s;
            case Number n -> n.toString();
            case Boolean b -> b.toString();
            default -> luaTypeOf(obj) + ": 0x" + Integer.toHexString(obj.hashCode());
        };
    }

    public static Number tonumber(Object obj) {
        return switch (obj) {
            case Number n -> n;
            case String s -> coerceStringToNumber(s);
            case null, default -> null;
        };
    }

    @TruffleBoundary
    public static void print(Object... elements) {
        if (elements.length == 0) {
            System.out.println();
        } else if (elements.length == 1) {
            System.out.println(elements[0]);
        } else {
            System.out.println(Arrays.stream(elements).map(Objects::toString).collect(Collectors.joining("\t")));
        }
    }

    public static String type(Object elem) {
        return luaTypeOf(elem);
    }

    public static void error(Object msg) {
        throw new LuaError(msg);
    }

    // TODO add chunkname and mode
    public static LuaFunction load(Object code, Object env) {
        if (!(code instanceof String s)) {
            throw new LuaError("bad argument #1 to 'load' (string expected, got %s)".formatted(luaTypeOf(code)));
        }
        if (env == null) {
            // take the env of the calling function if no env was provided
            List<TruffleStackTraceElement> luaTrace = TruffleStackTrace.getStackTrace(new LuaError(null));
            if (luaTrace.size() > 1 && luaTrace.get(luaTrace.size() - 2).getTarget().getRootNode() instanceof LuaBytecodeRootNode caller) {
                env = caller.getEnv();
            }
        }
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, new LuaBytecodeParser(s, env)).getNode(0)
                .setConstants(false, 1, true, env, "load")
                .wrapNoCaptures();
    }

    public static Object[] luaAssert(Object[] params) {
        if (params.length == 0) {
            throw new LuaError("bad argument #1 to 'assert' (value expected)");
        }
        Object truthyness = params[0];
        if (truthyness == null || truthyness instanceof Boolean b && !b) {
            throw new LuaError(params.length > 2 ? tostring(params[1]) : "assertion failed!");
        }
        return params;
    }

    public static boolean rawequal(Object x, Object y) {
        return switch (x) {
            case Long lx -> y instanceof Long ly
                    ? lx.longValue() == ly.longValue()
                    : y instanceof Double dy
                      ? lx.doubleValue() == dy.doubleValue()
                      : false;
            case Double dx -> y instanceof Number ny
                    ? dx.doubleValue() == ny.doubleValue()
                    : false;
            case String sx -> y instanceof String sy
                    ? sx.equals(sy)
                    : false;
            case null, default -> x == y;
        };
    }

    // TODO use loadfile instead
    public static LuaFunction dofile() {
        // take the env of the calling function
        final Object upEnv;
        List<TruffleStackTraceElement> luaTrace = TruffleStackTrace.getStackTrace(new LuaError(null));
        if (luaTrace.size() > 1 && luaTrace.get(luaTrace.size() - 2).getTarget().getRootNode() instanceof LuaBytecodeRootNode caller) {
            upEnv = caller.getEnv();
        } else {
            upEnv = null;
        }
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn(); // return load(READFILE(filename))()
            b.beginFunctionCall();
            b.beginBuiltinFunction(code -> load(code, upEnv));
            b.beginBuiltinFunction(filename -> {
                if (!(filename instanceof String s)) {
                    // TODO execute stdin if no filename
                    throw new LuaError("bad argument #1 to 'dofile' (String expected, got '%s')".formatted(luaTypeOf(filename)));
                }
                try {
                    return Files.readString(Path.of(s));
                } catch (IOException e) {
                    throw new LuaError("error reading file '%s'".formatted(s));
                }
            });
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endBuiltinFunction();
            b.endFunctionCall();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, upEnv, "dofile");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction require(LuaTable env, LuaLanguage lang, DynamicObjectLibrary lib) {
        LuaTable customEnv = lang.createTable();
        customEnv.writeHashEntry("loaded", ((LuaTable) env.readHashValue("package", lib)).readHashValue("loaded", lib), lib);
        customEnv.writeHashEntry("searchers", ((LuaTable) env.readHashValue("package", lib)).readHashValue("searchers", lib), lib);
        customEnv.writeHashEntry("pairs", env.readHashValue("pairs", lib), lib);
        customEnv.writeHashEntry("print", env.readHashValue("print", lib), lib);
        // TODO for-loop
        return LuaBytecodeRootNodeGen.create(null, BytecodeConfig.DEFAULT, new LuaBytecodeParser("""
                        local function internalRequire(modname)
                            local pkg = loaded[modname]
                            if pkg ~= nil then
                                return pkg
                            end
                            -- TODO change this to a propper for loop
                            -- for idx, searchFunc in pairs(searchers) do
                            --     local loader, ldrData = searchFunc()
                            for i = 1, 2 do
                                local loader, ldrData = searchers[i](modname)
                                if loader ~= nil then
                                    pkg = loader(modname, ldrData)
                                    if pkg == nil then
                                        loaded[modname] = true
                                        return true
                                    else
                                        loaded[modname] = pkg
                                        return pkg
                                    end
                                end
                            end
                            error("could not find module "..modname)
                        end
                        """, customEnv)).getNode(1)
                .setConstants(false, 1, false, customEnv, "require")
                .wrapNoCaptures();
    }
}
