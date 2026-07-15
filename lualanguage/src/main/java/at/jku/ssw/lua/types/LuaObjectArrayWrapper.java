package at.jku.ssw.lua.types;

import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.library.ExportLibrary;

@ExportLibrary(InteropLibrary.class)
public class LuaObjectArrayWrapper implements TruffleObject {
    public final Object[] multivalue;

    public LuaObjectArrayWrapper(Object[] multivalue) {
        this.multivalue = multivalue;
    }
}
