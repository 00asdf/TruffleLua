package at.jku.ssw.lua.types;

public class LuaExitException extends RuntimeException {
    public final long status;

    public LuaExitException(long status) {
        super();
        this.status = status;
    }
}
