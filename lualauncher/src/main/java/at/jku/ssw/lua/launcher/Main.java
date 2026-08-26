package at.jku.ssw.lua.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;

import com.oracle.truffle.api.TruffleStackTrace;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.parsing.LuaLexer;
import at.jku.ssw.lua.stdlib.LGlobals;
import at.jku.ssw.lua.stdlib.LPackage;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaExitException;
import at.jku.ssw.lua.utils.Singletons;
import at.jku.ssw.lua.utils.Tuple;

public class Main {

    private static final boolean PRINT_NODE_IN_STACKTRACE = false;

    private static final String[] EMPTY_STRING_ARRAY = new String[0];
    private static final String DOUBLE_PATH_SEP = File.pathSeparator + File.pathSeparator;

    public static void main(String[] args) {
        List<Tuple<String, String>> toExecute = new ArrayList<>();
        boolean interactive = false;
        boolean printVersion = false;
        boolean ignoreEnvVars = false;
        int enableWarnings = Integer.MAX_VALUE; // after how many steps to turn on warnings
        boolean executeStdIn = false;

        String[] realArgs;

        List<Tuple<Long, Object>> luaArgList = new ArrayList<>();
        if (args.length == 0) {
            if (System.console() != null) {
                // enter interactive mode if this is a console
                interactive = true;
                printVersion = true;
            }
            toExecute.add(new Tuple<>("nothing", ""));
            realArgs = EMPTY_STRING_ARRAY;
        } else {
            int i;
            argParsing: for (i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "-e" -> {
                        if (i >= args.length - 1) {
                            System.err.println("option '-e' requires a lua statement to execute");
                            return;
                        }
                        if (ignoreEnvVars || !readEFromFile()) {
                            toExecute.add(new Tuple<>("first_arg.lua", args[i + 1]));
                        } else {
                            try {
                                toExecute.add(new Tuple<>(args[i], Files.readString(Path.of(args[i]))));
                                i++;
                            } catch (IOException e) {
                                System.err.println("error reading pre-execution file: " + e.getMessage());
                                return;
                            }
                        }
                    }
                    case "-i" -> interactive = true;
                    case "-v" -> printVersion = true;
                    case "-E" -> {
                        ignoreEnvVars = true;
                        // TODO set LUA_NOENV = true in registry
                    }
                    case "-W" -> enableWarnings = Math.min(enableWarnings, toExecute.size() - 1);
                    case "--" -> {
                        break argParsing;
                    }
                    case "-" -> {
                        executeStdIn = true;
                        break argParsing;
                    }
                    default -> {
                        if (arg.startsWith("-l")) {
                            // load module
                            int assig = arg.indexOf("=");
                            if (assig < 0) {
                                String mod = arg.substring(2);
                                if (!isLuaIdent(mod)) {
                                    System.err.println("option '-l' only allows lua identifiers");
                                    return;
                                }
                                toExecute.add(new Tuple<>("pre_require_%d.lua".formatted(i), "%s = require '%0$s'".formatted(mod)));
                            } else {
                                String localVar = arg.substring(assig);
                                if (!isLuaIdent(localVar)) {
                                    System.err.println("option '-l' only allows lua identifiers");
                                    return;
                                }
                                String mod = arg.substring(assig + 1);
                                if (!isLuaIdent(mod)) {
                                    System.err.println("option '-l' only allows lua identifiers");
                                    return;
                                }
                                toExecute.add(new Tuple<>("pre_require_%d.lua".formatted(i), "%s = require '%s'".formatted(localVar, mod)));
                            }
                        } else if (arg.startsWith("-")) {
                            System.err.println("unknown option '%s'".formatted(arg));
                            return;
                        } else {
                            // this is the script
                            break argParsing;
                        }
                    }
                }
            }

            // setting up script
            int scriptAt = i;
            // TODO stdin execution
            if (i < args.length) {
                try {
                    toExecute.add(new Tuple<>(args[i], Files.readString(Path.of(args[i]))));
                    i++;
                } catch (IOException e) {
                    System.err.println("error reading script file: " + e.getMessage());
                    return;
                }
            } else {
                if (executeStdIn) {
                    throw new UnsupportedOperationException("executing STDIN is not supported yet");
                }
                toExecute.add(new Tuple<>("nothing", ""));
            }
            realArgs = new String[args.length - i];
            System.arraycopy(args, i, realArgs, 0, realArgs.length);
            for (int j = 0; j < args.length; j++) {
                luaArgList.add(new Tuple<>((long) j - scriptAt, args[j]));
            }
        }

        // prep the execution state
        if (printVersion) {
            String javaVersion = System.getProperty("java.vendor.version");
            if (javaVersion == null) {
                javaVersion = System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version");
            }
            System.out.println("TruffleLua " + LuaLanguage.VERSION + " running on\n" + javaVersion);
        }
        String luaPath;
        if (!ignoreEnvVars) {
            luaPath = System.getenv("LUA_PATH_5_4");
            if (luaPath == null) {
                luaPath = System.getenv("LUA_PATH");
            }
            if (luaPath == null) {
                luaPath = DOUBLE_PATH_SEP;
            }
            luaPath = luaPath.replace(DOUBLE_PATH_SEP, LPackage.DEFAULT_PATH);
        } else {
            luaPath = LPackage.DEFAULT_PATH;
        }

        // generate the context and execute things
        try (var ctx = Context.newBuilder(LuaLanguage.ID).in(System.in).out(System.out).allowAllAccess(true).build()) {
            // initialize and get _ENV
            Value env = LuaLanguage.eval(ctx, "internal_env_getter.lua", "_ENV.arg = {}; return _ENV");
            // initialize _ENV.package.path
            env.getHashValue("package").putHashEntry("path", luaPath);
            // add script arguments to _ENV.arg
            Value luaArgs = env.getHashValue("arg");
            for (var kv : luaArgList) {
                luaArgs.putHashEntry(kv.x(), kv.y());
            }

            // execute all the things
            for (int i = 0; i < toExecute.size(); i++) {
                if (enableWarnings < i) {
                    // TODO turn on warnings
                }
                var exec = toExecute.get(i);
                try {
                    LuaLanguage.eval(ctx, exec.x(), exec.y(), i < toExecute.size() - 1
                                    // this is a pre-script thing, do not pass args
                                    ? Singletons.EMPTY_OBJ_ARRAY
                                    // this is the main script, pass all the arguments
                                    : new Object[]{realArgs});
                } catch (PolyglotException e) {
                    e.printStackTrace();
                    Value guestThrow = e.getGuestObject();
                    if (guestThrow != null && guestThrow.isException()) {
                        Exception actualException = guestThrow.as(Exception.class);
                        if (actualException instanceof LuaError error) {
                            // TODO conform to -W
                            // TODO prettify stacktrace
                            System.err.println("LuaError: %s\n%s".formatted(
                                            LGlobals.tostring(error.msg),
                                            semiNiceTruffleStackFormat(error)));
                            System.exit(1);
                        } else if (actualException instanceof LuaExitException exit) {
                            // this is a normal exit, we quit executing
                            System.exit((int) exit.status);
                        } else {
                            throw new UnsupportedOperationException(actualException);
                        }
                    }
                }
            }

            // TODO interactive execution (somehow hook into the parser to parse statements
            // incrementally)
            if (interactive) {
                throw new UnsupportedOperationException("interactive execution is not yet supported");
            }

            System.exit(0);
        } catch (IOException e) {
            throw new RuntimeException(e);
        } catch (Throwable e) {
            System.out.println("SOMETHING HAS GONE THOROUGHLY WRONG!");
            System.err.println(semiNiceTruffleStackFormat(e));
            try {
                Thread.sleep(100);
            } catch (InterruptedException ex) {
                throw new RuntimeException(ex);
            }
            throw new Error(e);
        }
    }

    private static boolean isLuaIdent(String ident) {
        if (ident.length() < 1 || !LuaLexer.isIdentStart(ident.charAt(0))) {
            return false;
        }
        for (int i = 1; i < ident.length(); i++) {
            if (!LuaLexer.isIdentContinuation(ident.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean readEFromFile() {
        String asFile = System.getenv("LUA_INIT_5_4");
        if (asFile == null) {
            asFile = System.getenv("LUA_INIT");
        }
        return "@filename".equals(asFile);
    }

    public static String semiNiceTruffleStackFormat(Throwable error) {
        return TruffleStackTrace.getStackTrace(error).stream().filter(e -> e.getTarget().getRootNode() instanceof LuaBytecodeRootNode).map(
                        e -> ((LuaBytecodeRootNode) e.getTarget().getRootNode()).getInternalName() + (PRINT_NODE_IN_STACKTRACE ? " := " + e : "")).collect(Collectors.joining("\n"));
    }
}
