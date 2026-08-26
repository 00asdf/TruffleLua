package at.jku.ssw.lua.stdlib;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.extractIntegerArg;
import static at.jku.ssw.lua.utils.BcOpUtils.luaTypeOf;

import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.object.DynamicObjectLibrary;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.LuaBytecodeParser;
import at.jku.ssw.lua.types.InternalControlFlowException;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaFunction;
import at.jku.ssw.lua.types.LuaTable;

public class LTable {

    public static LuaFunction concat_(LuaLanguage lang) {
        final LuaFunction slowPath = LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, new LuaBytecodeParser(lang, "concat_slow", """
                        local function concat(r, list, sep, i, j)
                            local r = list[i]
                            while i < j do
                                i = i + 1
                                r = r..sep..list[i]
                            end
                            return r
                        end
                        """, NIL)).getNode(1).setConstants(false, 5, false, NIL, "concat_slow").wrapNoCaptures();
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinQuadFunction((pList, pSep, pI, pJ) -> {
                final String sep;
                if (pSep == NIL) {
                    sep = "";
                } else if (pSep instanceof String s) {
                    sep = s;
                } else {
                    throw LuaError.argumentError(2, "concat", "string expected, got %s".formatted(luaTypeOf(pSep)));
                }
                long i = extractIntegerArg(pI, 1, 3, "concat");
                final long j;
                try {
                    j = extractIntegerArg(pJ, () -> {
                        var oj = LuaBytecodeRootNode.Len.doWithDispatch(pList);
                        return switch (oj) {
                            case Long l -> l;
                            case Double d -> d.longValue();
                            default -> throw new InternalControlFlowException(oj);
                        };
                    }, 4, "concat");
                } catch (InternalControlFlowException e) {
                    return slowPath.call("", pList, sep, i, e.elem);
                }

                if (i < j) {
                    return "";
                }
                if (!(pList instanceof LuaTable list)) {
                    return slowPath.call("", pList, sep, i, j);
                }
                var sb = new StringBuilder();
                var lib = DynamicObjectLibrary.getFactory().getUncached(list);
                if (!list.containsKey(i, lib)) {
                    return slowPath.call("", list, sep, i, j);
                }
                sb.append(list.readHashValue(i, lib));
                while (i < j) {
                    i++;
                    sb.append(sep);
                    if (!list.containsKey(i, lib)) {
                        return slowPath.call("", list, sep, i, j);
                    }
                    var nextElem = list.readHashValue(i, lib);
                    switch (nextElem) {
                        case String s -> sb.append(s);
                        case Long l -> sb.append(l.longValue());
                        case Double d -> sb.append(d.doubleValue());
                        default -> {
                            return slowPath.call("", list, sep, i, j);
                        }
                    }
                }
                return sb.toString();
            });
            b.emitLoadArgument(0);
            b.emitLoadArgument(1);
            b.emitLoadArgument(2);
            b.emitLoadArgument(3);
            b.endBuiltinQuadFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 4, false, NIL, "table.concat");
        }).getNode(0).wrapNoCaptures();
    }

    public static LuaFunction create_(LuaLanguage lang) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            // arguments are only hints for preallocation, we discard them here
            // TODO do preallocation
            b.emitCreateTable(lang);
            b.endReturn();
            b.endRoot().setConstants(false, 2, false, NIL, "create");
        }).getNode(0).wrapNoCaptures();
    }

    public static void insert(Object list, Object pos, Object value) {
        if (!(list instanceof LuaTable tbl)) {
            throw LuaError.argumentError(1, "insert", "table expected, got %s".formatted(luaTypeOf(list)));
        }
        if (pos != NIL && value == NIL) {
            value = pos;
            pos = NIL;
        }
        var lib = DynamicObjectLibrary.getUncached();
        long len = tbl.luaLength();
        long lpos = extractIntegerArg(pos, len + 1, 2, "insert");
        for (long i = len; i >= lpos; i--) {
            tbl.writeHashEntry(i + 1, tbl.readHashValue(i, lib), lib);
        }
        tbl.writeHashEntry(lpos, value, lib);
    }

    public static LuaTable move(Object a1, Object pf, Object pe, Object pt, Object a2) {
        if (!(a1 instanceof LuaTable source)) {
            throw LuaError.argumentError(1, "insert", "table expected, got %s".formatted(luaTypeOf(a1)));
        }
        long f = extractIntegerArg(pf, 2, "move");
        long e = extractIntegerArg(pe, 3, "move");
        long t = extractIntegerArg(pt, 4, "move");
        if (a2 == NIL) {
            a2 = a1;
        }
        if (!(a2 instanceof LuaTable target)) {
            throw LuaError.argumentError(5, "insert", "table expected, got %s".formatted(luaTypeOf(a1)));
        }
        if (f > e) {
            return target;
        }
        // TODO implement optimized version if not overlapping or when moving stuff to the left
        // TODO think about integer overflows and array sizes
        if (e - f > Integer.MAX_VALUE) {
            throw new RuntimeException("moving too many table elements at once");
        }
        var lib = DynamicObjectLibrary.getUncached();
        // in LuaC these accesses/stores are regular instead of raw, but I don't care because the
        // rest in _ENV.table is also raw
        var tempStore = new Object[(int) (e - f + 1)];
        for (int i = 0; i < tempStore.length; i++) {
            tempStore[i] = source.readHashValue(i + f, lib);
        }
        for (int i = 0; i < tempStore.length; i++) {
            target.writeHashEntry(i + t, tempStore[i], lib);
        }
        return target;
    }

    public static LuaFunction pack_(LuaLanguage lang) {
        return LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, b -> {
            b.beginRoot();
            b.beginReturn();
            b.beginBuiltinFunction(param -> {
                var elems = (Object[]) param;
                var tbl = lang.createTable();
                var lib = DynamicObjectLibrary.getUncached();
                for (int i = 0; i < elems.length; i++) {
                    tbl.writeHashEntry(i + 1L, elems[i], lib);
                }
                tbl.writeHashEntry("n", (long) elems.length, lib);
                return tbl;
            });
            b.emitLoadArgument(0);
            b.endBuiltinFunction();
            b.endReturn();
            b.endRoot().setConstants(false, 1, true, NIL, "table.pack");
        }).getNode(0).wrapNoCaptures();
    }

    public static Object remove(Object list, Object pos) {
        if (!(list instanceof LuaTable tbl)) {
            throw LuaError.argumentError(1, "remove", "table expected, got %s".formatted(luaTypeOf(list)));
        }
        var lib = DynamicObjectLibrary.getUncached();
        long len = tbl.luaLength();
        long lpos = extractIntegerArg(pos, len, 2, "remove");
        if (len == 0 && lpos != 0 && lpos != 1) {
            // out of bounds for len 0
            throw LuaError.argumentError(2, "remove", "position out of bounds".formatted(luaTypeOf(list)));
        } else if (len > 0 && (lpos < 1 || lpos > len + 1)) {
            // out of bounds
            throw LuaError.argumentError(2, "remove", "position out of bounds".formatted(luaTypeOf(list)));
        }
        var r = tbl.readHashValue(lpos, lib);
        while (lpos < len) {
            tbl.writeHashEntry(lpos, tbl.readHashValue(lpos + 1, lib), lib);
            lpos++;
        }
        tbl.writeHashEntry(len, NIL, lib);
        return r;
    }

    public static LuaFunction sort_(LuaLanguage lang, LuaTable env) {
        // TODO sneaky swap
        LuaFunction sortingFunc = (LuaFunction) LuaBytecodeRootNodeGen.create(lang, BytecodeConfig.DEFAULT, new LuaBytecodeParser(lang, "math.sort", """
                        local function quick_sort(list, left, right)
                            if left >= right then return end
                            local i = left
                            local j = right
                            local pivot = list[(i + j) // 2]
                            repeat
                                while list[i] < pivot do i = i + 1 end
                                while list[j] > pivot do j = j - 1 end
                                if i <= j then
                                    list[i], list[j] = list[j], list[i]
                                    i = i + 1
                                    j = j - 1
                                end
                            until i > j
                            quick_sort(list, left, j)
                            quick_sort(list, i, right)
                        end
                        local function quick_sort_with_comp(list, comp, left, right)
                            if left >= right then return end
                            local i = left
                            local j = right
                            local pivot = list[(i + j) // 2]
                            repeat
                                while comp(list[i], pivot) do i = i + 1 end
                                while comp(pivot, list[j]) do j = j - 1 end
                                if i <= j then
                                    list[i], list[j] = list[j], list[i]
                                    i = i + 1
                                    j = j - 1
                                end
                            until i > j
                            quick_sort_with_comp(list, comp, left, j)
                            quick_sort_with_comp(list, comp, i, right)
                        end
                        local function sort(list, comp)
                            if comp == nil then quick_sort(list, 1, #list)
                            else quick_sort_with_comp(list, comp, 1, #list) end
                        end
                        return sort
                        """, env)).getNode(0).wrapNoCaptures().call();
        sortingFunc.target().setConstants(true, 2, false, env, "table.sort");
        return sortingFunc;
    }

    public static Object[] unpack(Object list, Object pi, Object pj) {
        if (!(list instanceof LuaTable tbl)) {
            throw LuaError.argumentError(1, "unpack", "table expected, got %s".formatted(luaTypeOf(list)));
        }
        var lib = DynamicObjectLibrary.getUncached();
        long i = extractIntegerArg(pi, 1, 2, "unpack");
        long j = extractIntegerArg(pj, () -> tbl.luaLength(), 3, "unpack");
        long amount = Math.max(0, j - i + 1);
        if (amount > Integer.MAX_VALUE) {
            throw new RuntimeException("unpacking too many values");
        }
        var spread = new Object[(int) amount];
        for (int k = 0; k < spread.length; k++) {
            spread[k] = tbl.readHashValue(k + i, lib);
        }
        return spread;
    }
}
