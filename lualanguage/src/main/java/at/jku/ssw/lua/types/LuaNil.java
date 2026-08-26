package at.jku.ssw.lua.types;

import com.oracle.truffle.api.TruffleLanguage;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.utilities.TriState;

import at.jku.ssw.lua.LuaLanguage;

@ExportLibrary(InteropLibrary.class)
public class LuaNil implements TruffleObject {
    public static final LuaNil NIL = new LuaNil();
    private static final int IDENTITY_HASH = System.identityHashCode(NIL);

    private LuaNil() {
        // this is a singleton
    }

    public final Object asObj() {
        return this;
    }

    @Override
    public String toString() {
        return "nil";
    }

    @ExportMessage
    boolean hasLanguage() {
        return true;
    }

    @ExportMessage
    Class<? extends TruffleLanguage<?>> getLanguage() {
        return LuaLanguage.class;
    }

    @ExportMessage
    boolean isNull() {
        return true;
    }

    @ExportMessage
    static TriState isIdenticalOrUndefined(@SuppressWarnings("unused") LuaNil receiver, Object other) {
        return TriState.valueOf(NIL == other);
    }

    @ExportMessage
    static int identityHashCode(@SuppressWarnings("unused") LuaNil receiver) {
        return IDENTITY_HASH;
    }

    @ExportMessage
    Object toDisplayString(@SuppressWarnings("unused") boolean allowSideEffects) {
        return "nil";
    }
}
