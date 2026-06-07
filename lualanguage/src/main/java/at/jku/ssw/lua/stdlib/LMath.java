package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.types.LuaError;

import static at.jku.ssw.lua.LuaBytecodeRootNode.luaTypeOf;

public class LMath {
    public static double sqrt(Object x) {
        if (!(x instanceof Number nx)) {
            throw new LuaError("bad argument #1 to 'sqrt' (number expected, got %s)".formatted(luaTypeOf(x)));
        }
        return Math.sqrt(nx.doubleValue());
    }

    public static Number abs(Object val) {
        if (val instanceof Long l) {
            return Math.abs(l);
        } else if (val instanceof Double d) {
            return Math.abs(d);
        } else {
            throw new LuaError("bad argument #1 to 'abs' (number expected, got %s)".formatted(luaTypeOf(val)));
        }
    }
}
