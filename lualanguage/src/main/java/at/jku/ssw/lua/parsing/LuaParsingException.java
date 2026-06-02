package at.jku.ssw.lua.parsing;

public class LuaParsingException extends RuntimeException {
    public final Position pos;

    public LuaParsingException(Position pos, String message) {
        super(message);
        this.pos = pos;
    }

    public LuaParsingException(Position pos, String message, Throwable cause) {
        super(message, cause);
        this.pos = pos;
    }
}
