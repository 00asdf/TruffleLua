package at.jku.ssw.lua;

import java.io.IOException;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;

import com.oracle.truffle.api.CallTarget;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.TruffleLanguage;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeRootNodes;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.source.Source;

import at.jku.ssw.lua.ast.LuaBytecodeParser;
import at.jku.ssw.lua.types.LuaObjectArrayWrapper;
import at.jku.ssw.lua.types.LuaTable;

@TruffleLanguage.Registration(id = LuaLanguage.ID, name = "Lua")
public class LuaLanguage extends TruffleLanguage<LuaLanguage> {

    public static final String ID = "lua";
    public static final String VERSION = "0.0.1-alpha";

    private final Shape initialTableShape;
    private Object luaEnv;

    // TODO find out how that _actually_ works
    public static final boolean PRINT_CALL_ERROR_LOCATION = true;

    public LuaLanguage() {
        super();
        initialTableShape = Shape.newBuilder().layout(LuaTable.class).build();
    }

    @Override
    protected LuaLanguage createContext(Env env) {
        luaEnv = LuaEnvFactory.of(this).createEnv();
        return this;
    }

    @CompilerDirectives.TruffleBoundary
    public LuaTable createTable() {
        return new LuaTable(initialTableShape);
    }

    @Override
    protected CallTarget parse(ParsingRequest request) throws Exception {
        Source source = request.getSource();
        if (source.getLanguage() == null) {
            source = Source.newBuilder(ID, source.getCharacters(), source.getName()).build();
        }

        // TODO clean up this mess and not just allow strings (also needed for interactive mode)
        String chars = source.getCharacters().toString();

        BytecodeRootNodes<LuaBytecodeRootNode> nodes = LuaBytecodeRootNodeGen.create(this, BytecodeConfig.DEFAULT, new LuaBytecodeParser(this, source.getName(), chars, luaEnv));
        LuaBytecodeRootNode root = nodes.getNode(0).setConstants(false, 1, true, luaEnv, "main::" + source.getName());
        return root.getCallTarget();
    }

    public static Value eval(Context ctx, String name, CharSequence source, Object... args) throws IOException {
        return ctx.parse(org.graalvm.polyglot.Source.newBuilder(ID, source, name).build()).execute(new LuaObjectArrayWrapper(args));
    }
}
