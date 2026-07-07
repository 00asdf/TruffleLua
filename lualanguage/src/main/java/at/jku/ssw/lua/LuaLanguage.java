package at.jku.ssw.lua;

import at.jku.ssw.lua.types.LuaTable;
import com.oracle.truffle.api.TruffleLanguage;
import com.oracle.truffle.api.object.Shape;

@TruffleLanguage.Registration(id = LuaLanguage.ID)
public class LuaLanguage extends TruffleLanguage<Object> {

    public static final LanguageReference<LuaLanguage> REF = LanguageReference.create(LuaLanguage.class);
    public static final String ID = "lua";
    public static final String VERSION = "0.0.1-alpha";

    private final Shape initialTableShape;

    // TODO find out how that _actually_ works
    public static final LuaLanguage LANG_INSTANCE = new LuaLanguage();
    public static final boolean PRINT_CALL_ERROR_LOCATION = true;

    public LuaLanguage() {
        super();
        initialTableShape = Shape.newBuilder().layout(LuaTable.class).build();
    }

    @Override
    protected Object createContext(Env env) {
        return new Object();
    }

    public LuaTable createTable() {
        return new LuaTable(initialTableShape);
    }
}
