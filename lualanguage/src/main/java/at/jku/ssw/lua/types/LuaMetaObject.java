package at.jku.ssw.lua.types;

public interface LuaMetaObject {
    LuaTable getMetatable();

    default boolean hasMetatable() {
        return getMetatable() != null;
    }
}
