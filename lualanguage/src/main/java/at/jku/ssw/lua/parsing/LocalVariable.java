package at.jku.ssw.lua.parsing;

import com.oracle.truffle.api.bytecode.BytecodeLocal;

public class LocalVariable {
    public final String name;
    public final boolean isDeclaredConstant;
    public final boolean isClosable;
    int writtenCnt;
    boolean isCaptured;
    private BytecodeLocal bcLocal;

    LocalVariable(String name, int attributes) {
        this.name = name;
        this.isDeclaredConstant = (attributes & 1) == 1;
        this.isClosable = (attributes & 2) == 2;
        isCaptured = false;
        writtenCnt = 0;
    }

    public void setWritten(Position pos) {
        if (writtenCnt > 0 && isDeclaredConstant) {
            throw new LuaParsingException(pos, "Constant variable must not be written");
        }
        writtenCnt++;
    }

    public void initDeclared(BytecodeLocal bcLocal) {
        assert this.bcLocal == null : "double declaration of local " + name;
        this.bcLocal = bcLocal;
    }

    public BytecodeLocal getDeclared() {
        assert bcLocal != null : "using undeclared local " + name;
        return bcLocal;
    }

    public class LocalVariableAccessor {
        int upScopeDist = 0;

        public int getUpScopeDist() {
            return upScopeDist;
        }

        public LocalVariable getVariable() {
            return LocalVariable.this;
        }
    }
}
