package at.jku.ssw.lua.utils.funcs;

@FunctionalInterface
public interface TriFunction<P1, P2, P3, R> {
    R apply(P1 p1, P2 p2, P3 p3);
}
