package at.jku.ssw.lua.bcopgen

fun main() {
    for (triple in arrayOf(
        Triple("Or", "|", "bor"),
        Triple("Xor", "^", "bxor"),
        Triple("And", "&", "band"),
        Triple("Shl", "<<", "shl"),
        Triple("Shr", ">>>", "shr"),
    )) {
        println()
        println(createBitwiseClass(triple.first, triple.second, triple.third))
    }
}

private fun createBitwiseClass(name: String, op: String, metaName: String) = """
        @Operation
        @ImportStatic(BcOpUtils.class)
        public static final class Bitwise$name {
            @Specialization
            public static long doLongs(long left, long right) {
                return left $op right;
            }
        
            @Specialization(guards = "isIntCoercible(right)")
            public static long doLD(long left, double right) {
                return doLongs(left, (long) right);
            }
    
            @Specialization(guards = "isIntCoercible(left)")
            public static long doDL(double left, long right) {
                return doLongs((long) left, right);
            }
    
            @Specialization(guards = {"isIntCoercible(left)", "isIntCoercible(right)"})
            public static long doDoubles(double left, double right) {
                return doLongs((long) left, (long) right);
            }

            @Fallback
            public static Object doGeneral(Object left, Object right, @CachedLibrary(limit = "1") DynamicObjectLibrary lib) {
                Object callable = resolveMetaBinary("__$metaName", left, right, lib);
                if (callable != null) {
                    return adjustToOneValue(FunctionCall.doGeneral(callable, left, right));
                } else {
                    throw lError("attempt to perform bitwise operation on a %s value",
                            luaTypeOf(left instanceof Long || left instanceof Double dl && isIntCoercible(dl) ? right : left));
                }
            }
        }
    """.trimIndent()