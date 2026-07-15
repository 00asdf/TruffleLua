package at.jku.ssw.lua.types;

import com.oracle.truffle.api.CompilerDirectives;

public interface LuaMetaObject {
    LuaTable getMetatable();

    default boolean hasMetatable() {
        return getMetatable() != null;
    }

    @CompilerDirectives.TruffleBoundary
    static boolean hasMetatable(LuaMetaObject obj) {
        return obj.hasMetatable();
    }

    @CompilerDirectives.TruffleBoundary
    static LuaTable getMetatable(LuaMetaObject obj) {
        return obj.getMetatable();
    }
}
