package at.jku.ssw.lua.types;

import com.oracle.truffle.api.TruffleLanguage;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.object.Shape;

import at.jku.ssw.lua.LuaLanguage;

@ExportLibrary(InteropLibrary.class)
public class LuaObject extends DynamicObject implements LuaMetaObject {
    public LuaTable metatable;

    protected LuaObject(Shape shape) {
        super(shape);
    }

    @ExportMessage
    boolean hasLanguage() {
        return true;
    }

    @ExportMessage
    final Class<? extends TruffleLanguage<?>> getLanguage() {
        return LuaLanguage.class;
    }

    @ExportMessage
    final Object toDisplayString(boolean allowSideEffects) {
        return null;
    }

    @Override
    public final LuaTable getMetatable() {
        return metatable;
    }
}
