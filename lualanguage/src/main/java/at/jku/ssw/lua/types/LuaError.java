package at.jku.ssw.lua.types;

import com.oracle.truffle.api.exception.AbstractTruffleException;
import com.oracle.truffle.api.interop.ExceptionType;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;

@ExportLibrary(InteropLibrary.class)
public class LuaError extends AbstractTruffleException {
    public final Object msg;

    public LuaError(Object msg) {
        super(String.valueOf(msg));
        this.msg = msg;
    }

    public static LuaError argumentError(int argNo, String funcName, String msg) {
        throw new LuaError("bad argument #%d to '%s' (%s)".formatted(argNo, funcName, msg));
    }

    @ExportMessage
    ExceptionType getExceptionType() {
        return ExceptionType.RUNTIME_ERROR;
    }
}
