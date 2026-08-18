import at.jku.ssw.lua.LuaLanguageProvider;
import com.oracle.truffle.api.provider.TruffleLanguageProvider;

open module at.jku.ssw.lua.lualanguage {
    exports at.jku.ssw.lua;
    exports at.jku.ssw.lua.ast;
    exports at.jku.ssw.lua.parsing;
    exports at.jku.ssw.lua.stdlib;
    exports at.jku.ssw.lua.types;
    exports at.jku.ssw.lua.utils;
    exports at.jku.ssw.lua.utils.funcs;

    requires org.apache.commons.rng.core;
    requires org.graalvm.polyglot;
    requires org.graalvm.truffle;

    provides TruffleLanguageProvider with LuaLanguageProvider;
}