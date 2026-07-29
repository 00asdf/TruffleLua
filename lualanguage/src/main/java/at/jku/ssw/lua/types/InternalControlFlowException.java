package at.jku.ssw.lua.types;

public class InternalControlFlowException extends RuntimeException {
    public final Object elem;

    public InternalControlFlowException(Object elem) {
        this.elem = elem;
    }
}
