package at.jku.ssw.lua.bcopgen

fun main() {
    for (triple in arrayOf(
        Triple("Add", "left + right", "add"),
        Triple("Sub", "left - right", "sub"),
        Triple("Mul", "left * right", "mul"),
        Triple("Div", "left / right", "div"),
        Triple("IDiv!!!", "(long) Math.floor(left / right)", "idiv"),
        Triple("Mod", "left % right", "mod"),
        Triple("Pow!!!", "Math.pow(left, right)", "pow"),
    )) {
        println()
        println(createBitwiseClass(triple.first, triple.second, triple.third))
    }
}

private fun createBitwiseClass(name: String, op: String, metaName: String) = """
        @Operation
        public static final class $name {
            @Specialization
            public static long doLongs(long left, long right) {
                return $op;
            }

            @Specialization
            public static double doLD(long left, double right) {
                return $op;
            }

            @Specialization
            public static double doDL(double left, long right) {
                return $op;
            }

            @Specialization
            public static double doDoubles(double left, double right) {
                return $op;
            }

            @Fallback
            public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
                // try string case
                if (possiblyNumCoercibleBinary(left, right)) {
                    Number numL = tryCoerceToNumber(left);
                    if (numL != null) {
                        Number numR = tryCoerceToNumber(right);
                        if (numR != null) {
                            if (numL instanceof Long ll) {
                                if (numR instanceof Long lr) {
                                    doLongs(ll, lr);
                                } else {
                                    doLD(ll, numR.doubleValue());
                                }
                            } else {
                                if (numR instanceof Long lr) {
                                    doDL(numL.doubleValue(), lr);
                                } else {
                                    doDoubles(numL.doubleValue(), numR.doubleValue());
                                }
                            }
                        }
                    }
                }
                // attempt meta or fail
                Object callable = resolveMetaBinary("__$metaName", left, right, lib);
                if (callable != null) {
                    return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
                } else {
                    throw new LuaError("attempt to $metaName a '%s' with a '%s'".formatted(luaTypeOf(left), luaTypeOf(right)));
                }
            }
        }
    """.trimIndent()