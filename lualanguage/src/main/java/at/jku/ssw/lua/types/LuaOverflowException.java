package at.jku.ssw.lua.types;

import com.oracle.truffle.api.exception.AbstractTruffleException;
import com.oracle.truffle.api.interop.ExceptionType;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;

/**
 * This error is thrown by the {@link at.jku.ssw.lua.LuaBytecodeRootNode.NumericForStep} operation
 * if executed on two integers on an overflow. This will never reach the user of the guest language,
 * since it is immediately caught, to break the loop
 */
@ExportLibrary(InteropLibrary.class)
public class LuaOverflowException extends AbstractTruffleException {
    @ExportMessage
    ExceptionType getExceptionType() {
        return ExceptionType.RUNTIME_ERROR;
    }
}
