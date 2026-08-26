package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.types.LuaExitException;

public class LOs {
    public static final long EXIT_SUCCESS = 0;
    public static final long EXIT_FAILURE = 1;

    public static double clock() {
        return System.nanoTime() / 1_000_000_000.0; // return seconds
    }

    public static void exit(Object code, Object close) {
        // TODO closables
        throw new LuaExitException(code instanceof Boolean b
                        ? b.booleanValue() ? EXIT_SUCCESS : EXIT_FAILURE
                        : code instanceof Number n
                                        ? n.longValue()
                                        : EXIT_SUCCESS);
    }
}
