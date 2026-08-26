package at.jku.ssw.lua.types;

import at.jku.ssw.lua.LuaBytecodeRootNode;

public record LuaFunction(
                LuaBytecodeRootNode target,
                Object[] captures) {
    public Object call(Object... args) {
        // TODO validate argument types
        return LuaBytecodeRootNode.FunctionCall.doIndirect("call.generalFunction", this, args);
    }
}