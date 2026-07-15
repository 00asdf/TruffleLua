package at.jku.ssw.lua.stdlib;

import at.jku.ssw.lua.parsing.LuaLexer;
import at.jku.ssw.lua.parsing.LuaParsingException;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaNil;
import com.oracle.truffle.api.CompilerDirectives;

import java.util.ArrayList;
import java.util.IllegalFormatException;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;

public class LString {

    // see Formatter#FORMAT_SPECIFIER;
    private static final Pattern JAVA_STRING_FORMAT_SPECIFIERS = Pattern.compile("%(\\d+\\$)?([-#+ 0,(\\<]*)?(\\d+)?(\\.\\d+)?([tT])?([a-zA-Z%])");

    private static final Pattern LUA_QFMT = Pattern.compile("(^|[^%])%q");

    @CompilerDirectives.TruffleBoundary
    public static String format(Object format, Object... args) {
        if (!(format instanceof String fmt)) {
            throw new LuaError("bad argument #1 to 'format' (string expected, got %s)".formatted(luaTypeOf(format)));
        }
        Matcher matcher = JAVA_STRING_FORMAT_SPECIFIERS.matcher(fmt);
        var posAdjustment = new int[args.length];
        var nativeFmtArgs = new ArrayList<>(args.length);
        var qFmtArgs = new ArrayList<>(args.length);
        {
            int i = 0;
            while (matcher.find()) {
                if (i >= args.length) {
                    throw new LuaError("bad argument #%d to 'format' (no value)".formatted(i + 2));
                }
                if (matcher.group(1) != null) {
                    posAdjustment[nativeFmtArgs.size()] = qFmtArgs.size();
                }
                Object toDistribute = args[i];
                String conversion = matcher.group(5) == null ? matcher.group(6) : matcher.group(5);
                switch (conversion.toLowerCase()) {
                    case "%", "n" -> {
                        // don't move to the next argument
                        continue;
                    }
                    case "b" ->
                            nativeFmtArgs.add(toDistribute instanceof Boolean ? toDistribute : toDistribute != null);
                    case "c", "d", "o", "x" ->
                        // must be int coercible
                            nativeFmtArgs.add(switch (toDistribute) {
                                case Long l -> l;
                                case Double d when d.longValue() == d.doubleValue() -> d.longValue();
                                case String s -> {
                                    try {
                                        boolean isNegative = s.startsWith("-");
                                        var result = LuaLexer.parseNumber(isNegative ? s.substring(1) : s);
                                        if (result.lVal() == -1) {
                                            throw new LuaParsingException(LuaLexer.STARTING_POS, "not an integer");
                                        }
                                        long num = result.lVal();
                                        if (isNegative) {
                                            num = -num;
                                        }
                                        yield num;
                                    } catch (LuaParsingException ignore) {
                                        throw new LuaError("bad argument #%d to 'format' (number has no integer representation)".formatted(i + 2));
                                    }
                                }
                                default ->
                                        throw new LuaError("bad argument #%d to 'format' (number has no integer representation)".formatted(i + 2));
                            });
                    case "e", "f", "g", "a" ->
                        // must be number coercible
                            nativeFmtArgs.add(switch (toDistribute) {
                                case Number n -> n;
                                case String s -> {
                                    try {
                                        boolean isNegative = s.startsWith("-");
                                        var result = LuaLexer.parseNumber(isNegative ? s.substring(1) : s);
                                        yield result.lVal() == -1
                                                ? isNegative ? -result.dVal() : result.dVal()
                                                : isNegative ? -result.lVal() : result.lVal();
                                    } catch (LuaParsingException ignore) {
                                        throw new LuaError("bad argument #%d to 'format' (number has no number representation)".formatted(i + 2));
                                    }
                                }
                                default ->
                                        throw new LuaError("bad argument #%d to 'format' (number has no number representation)".formatted(i + 2));
                            });
                    case "q" -> {
                        // this is a lua special formatter
                        if (matcher.group(1) != null || matcher.group(2) != null || matcher.group(3) != null || matcher.group(4) != null || matcher.group(5) != null) {
                            throw new LuaError("specifier '%q' cannot have modifiers");
                        }
                        qFmtArgs.add(toDistribute);
                    }
                    case "s" -> nativeFmtArgs.add(LGlobals.tostring(toDistribute));
                    default -> nativeFmtArgs.add(toDistribute);
                }
                i++;
            }
        }

        if (qFmtArgs.isEmpty()) {
            // easy only native replacements
            try {
                return fmt.formatted(nativeFmtArgs.toArray(Object[]::new));
            } catch (IllegalFormatException e) {
                throw new LuaError(e.getMessage());
            }
        } else {
            // first do native, then do Lua
            try {
                // adjust argument indices and do native replacement
                String afterNative = smartReplace(fmt, JAVA_STRING_FORMAT_SPECIFIERS, new Function<>() {
                    int i = 0;

                    @Override
                    public String apply(Matcher matcher) {
                        String conversion = matcher.group(5) == null ? matcher.group(6) : matcher.group(5);
                        if ("q".equals(conversion)) {
                            // escape the Lua special match for later
                            return "%%q";
                        } else if ("%".equals(conversion) || "n".equals(conversion)) {
                            // noarg match
                            return matcher.group(0);
                        } else {
                            // native arg
                            String result;
                            if (posAdjustment[i] == 0 || matcher.group(1) == null) {
                                result = matcher.group(0);
                            } else {
                                var sb = new StringBuilder("%");
                                String g1 = matcher.group(1);
                                sb.append(Long.parseLong(g1.substring(0, g1.length() - 1)));
                                sb.append('$');
                                for (int j = 2; j <= 6; j++) {
                                    sb.append(matcher.group(j) == null ? "" : matcher.group(j));
                                }
                                result = sb.toString();
                            }
                            i++;
                            return result;
                        }
                    }
                }).formatted(nativeFmtArgs.toArray(Object[]::new));

                // do lua special q replacement
                return smartReplace(afterNative, LUA_QFMT, new Function<>() {
                    int i = -1;

                    @Override
                    public String apply(Matcher matcher) {
                        i++;
                        return switch (qFmtArgs.get(i)) {
                            case LuaNil ignored -> "nil";
                            case String s ->
                                // do the necessary escapes
                                    s.replaceAll("\\\\", "\\\\")
                                            .replaceAll("\n", "\\\n")
                                            .replaceAll("\"", "\\\"");
                            case Double d -> {
                                if (d.isNaN()) {
                                    yield "NaN";
                                }
                                // do bithacks to represent it as a lua hexfloat
                                long bits = Double.doubleToRawLongBits(d.doubleValue());
                                if (d.isInfinite()) {
                                    yield bits < 0 ? "-Infinity" : "Infinity";
                                }
                                // TODO check if we need subnormals
                                long mantissa = bits & ((1L << 52) - 1);
                                long exponent = ((bits >>> 52) & ((1 << 11) - 1)) - 1023;
                                yield "%s0X1.%sP%s%s".formatted(
                                        bits < 0 ? "-" : "", // sign
                                        Long.toHexString(mantissa), // mantissa
                                        exponent < 0 ? "-" : "", // exponent sign
                                        Long.toHexString(Math.abs(exponent)) // exponent
                                );
                            }
                            case Object o -> LGlobals.tostring(o);
                        };
                    }
                });
            } catch (IllegalFormatException e) {
                throw new LuaError(e.getMessage());
            }
        }
    }

    public static String lower(Object str) {
        if (!(str instanceof String s)) {
            throw new LuaError("bad argument #1 to 'lower' (string expected, got %s)".formatted(luaTypeOf(str)));
        }
        return s.toLowerCase();
    }

    public static String sub(Object str, Object pi, Object pj) {
        if (!(str instanceof String s)) {
            throw new LuaError("bad argument #1 to 'sub' (string expected, got %s)".formatted(luaTypeOf(str)));
        }
        int i;
        if (!(pi instanceof Number ni)) {
            throw new LuaError("bad argument #2 to 'sub' (number expected, got %s)".formatted(luaTypeOf(pi)));
        } else {
            i = ni.intValue();
        }
        int j;
        if (pj == NIL) {
            j = -1;
        } else if (!(pj instanceof Number nj)) {
            throw new LuaError("bad argument #3 to 'sub' (number expected, got %s)".formatted(luaTypeOf(pi)));
        } else {
            j = nj.intValue();
        }
        // handle negative values
        if (i < 0) {
            i += s.length() + 1;
        }
        if (j < 0) {
            j += s.length() + 1;
        }
        // clamp i and j
        if (i < 1) {
            i = 1;
        }
        if (j > s.length()) {
            j = s.length();
        }
        // calculate result
        if (i > j) {
            return "";
        } else {
            // DON'T decrement j because we want to include it into the output
            return s.substring(i - 1, j);
        }
    }


    private static String smartReplace(String text, Pattern pattern, Function<Matcher, String> match) {
        int lastIndex = 0;
        StringBuilder output = new StringBuilder();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            output.append(text, lastIndex, matcher.start()).append(match.apply(matcher));
            lastIndex = matcher.end();
        }
        if (lastIndex < text.length()) {
            output.append(text, lastIndex, text.length());
        }
        return output.toString();
    }
}
