package at.jku.ssw.lua.stdlib;

public class LOs {
    public static double clock() {
        return System.currentTimeMillis() / 1_000_000.0; // return seconds
    }
}
