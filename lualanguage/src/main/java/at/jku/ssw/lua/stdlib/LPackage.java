package at.jku.ssw.lua.stdlib;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeLocal;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaTable;

public class LPackage {

    public static final String DEFAULT_PATH = ("" +
                    "/usr/local/share/lua/5.4/?.lua%1$s" +
                    "/usr/local/share/lua/5.4/?/init.lua%1$s" +
                    "/usr/local/lib/lua/5.4/?.lua%1$s" +
                    "/usr/local/lib/lua/5.4/?/init.lua%1$s" +
                    "./?.lua%1$s" +
                    "./?/init.lua").formatted(File.pathSeparator);

    public static String config() {
        return String.join("\n", List.of(
                        File.separator,
                        File.pathSeparator,
                        "?",
                        "!",
                        "-"));
    }

    public static Object[] searchpath(Object name, Object path, Object sep, Object rep) {
        if (!(name instanceof String sname)) {
            throw new LuaError("bad argument #1 to 'searchpath' (string expected, got %s)".formatted(luaTypeOf(name)));
        }
        if (!(path instanceof String spath)) {
            throw new LuaError("bad argument #2 to 'searchpath' (string expected, got %s)".formatted(luaTypeOf(path)));
        }
        if (sep == NIL) {
            sep = ".";
        }
        if (!(sep instanceof String ssep)) {
            throw new LuaError("bad argument #3 to 'searchpath' (string or nil expected, got %s)".formatted(luaTypeOf(name)));
        }
        if (rep == NIL) {
            rep = File.pathSeparator;
        }
        if (!(rep instanceof String srep)) {
            throw new LuaError("bad argument #4 to 'searchpath' (string or nil expected, got %s)".formatted(luaTypeOf(name)));
        }
        sname = sname.replace(ssep, srep);
        var tried = new ArrayList<String>();
        for (var template : splitLiterally(spath, File.pathSeparator)) {
            if (template.isBlank()) {
                continue;
            }
            String attempt = template.replace("?", sname);
            // TODO figure out how TruffleFiles work
            if (Files.isReadable(Path.of(attempt))) {
                return new Object[]{attempt};
            } else {
                tried.add(attempt);
            }
        }
        return new Object[]{NIL, String.join("\n\t", tried)
        };

    }

    public static LuaTable searchers(LuaLanguage lang, LuaTable env, LuaTable packageTbl, DynamicObjectLibrary lib) {
        LuaTable srch = lang.createTable();

        Object preloadTbl = packageTbl.readHashValue("preload", lib);
        srch.writeHashEntry(1L, LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn(); // return package.preload[modname]
            b.beginIndexedAccess(true);
            b.emitLoadConstant(preloadTbl);
            b.emitLoadArgument(0);
            b.endIndexedAccess();
            b.endReturn();
            b.endRoot().setConstants(false, 1, false, NIL, "package.searchers[1]");
        }).getNode(0).wrapNoCaptures(), lib);

        Object searchPath = packageTbl.readHashValue("searchpath", lib);
        Object doFile = env.readHashValue("dofile", lib);

        srch.writeHashEntry(2L, LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            BytecodeLocal target = b.createLocal();
            b.beginStoreLocal(target); // local target = package.searchpath(modname, package.path)
            b.beginAdjustToOneValue();
            b.beginFunctionCall("call.searchPath");
            b.emitLoadConstant(searchPath);
            b.emitLoadArgument(0);
            b.beginIndexedAccess(true);
            b.emitLoadConstant(packageTbl);
            b.emitLoadConstant("path");
            b.endIndexedAccess();
            b.endFunctionCall();
            b.endAdjustToOneValue();
            b.endStoreLocal();

            b.beginIfThen(); // if target == nil then return end
            b.beginToBoolean();
            b.beginEquals();
            b.emitLoadLocal(target);
            b.emitLoadConstant(NIL);
            b.endEquals();
            b.endToBoolean();
            b.beginReturn();
            b.emitLoadConstant(NIL);
            b.endReturn();
            b.endIfThen();

            b.beginRoot(); // function loader(modname, fileName) return dofile(filename) end
            b.beginReturn();
            b.beginFunctionCall("call.dofile");
            b.emitLoadConstant(doFile);
            b.emitLoadArgument(1);
            b.endFunctionCall();
            b.endReturn();
            LuaBytecodeRootNode loader = b.endRoot().setConstants(false, 2, false, env, "package.searchers[2].$loader");

            b.beginReturn(); // return loader, target
            b.beginPackAsMultivalue();
            b.beginCreateClosure();
            b.emitLoadConstant(loader);
            b.endCreateClosure();
            b.emitLoadLocal(target);
            b.endPackAsMultivalue();
            b.endReturn();

            b.endRoot().setConstants(false, 1, false, env, "package.searchers[2]");
        }).getNode(0).wrapNoCaptures(), lib);

        return srch;
    }

    private static Iterable<String> splitLiterally(String text, String separator) {
        return () -> new Iterator<>() {
            int last = 0;

            @Override
            public boolean hasNext() {
                return last < text.length();
            }

            @Override
            public String next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                int idx = text.indexOf(separator, last);
                String res;
                if (idx < 0) {
                    // return the rest
                    res = text.substring(last, text.length());
                    last = text.length();
                } else {
                    // return up to the separator
                    res = text.substring(last, idx);
                    last = idx + separator.length();
                }
                return res;
            }
        };
    }
}
