package at.jku.ssw.lua.parsing;

public record Position(int line, int col, int sourcePt) {
    public String sourcePos() {
        return "(line %s, col %s)".formatted(line, col);
    }
    public String compactPos() {
        return ":%d:%d".formatted(line, col);
    }
}
