package at.jku.ssw.lua.types;

import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.object.DynamicObjectLibrary;
import com.oracle.truffle.api.object.Shape;

import java.util.TreeSet;

import static at.jku.ssw.lua.types.LuaNil.NIL;

@ExportLibrary(InteropLibrary.class)
public final class LuaTable extends LuaObject {
    private TreeSet<KeyBlock> sequenceKeys = new TreeSet<>();

    @DynamicField
    private Object _obj0;
    @DynamicField
    private Object _obj1;
    @DynamicField
    private Object _obj2;
    @DynamicField
    private Object _obj3;
    @DynamicField
    private Object _obj4;
    @DynamicField
    private Object _obj5;
    @DynamicField
    private long _long0;
    @DynamicField
    private long _long1;

    public LuaTable(Shape shape) {
        super(shape);
    }

    public void notifyInsert(Object key) {
        if (!(key instanceof Long l) || l <= 0) {
            return;
        }
        var nuBlock = new KeyBlock(l, l);
        KeyBlock maybeLower = sequenceKeys.floor(nuBlock);
        // add to sequence keys list
        if (maybeLower != null) {
            if (maybeLower.start == l) {
                // this is an update at the first key of a block
                return;
            }
            if (maybeLower.end >= l) {
                // update into the middle of a block
                return;
            } else if (maybeLower.end + 1 == l) {
                // this is an extension to an existing block
                KeyBlock maybeHigher = sequenceKeys.higher(nuBlock);
                if (maybeHigher != null && maybeHigher.start == l + 1) {
                    // this plugs a hole, merge higher block into lower
                    maybeLower.end = maybeHigher.end;
                    sequenceKeys.remove(maybeHigher);
                    return;
                } else {
                    // this does not interact with a possible higher block
                    maybeLower.end = l;
                    return;
                }
            }
            // no interaction with a lower block
        }
        // no interaction with a lower block
        KeyBlock maybeHigher = sequenceKeys.higher(nuBlock);
        if (maybeHigher != null && maybeHigher.start == l + 1) {
            // this needs to be merged with the upper block
            nuBlock.end = maybeHigher.end;
            sequenceKeys.remove(maybeHigher);
            sequenceKeys.add(nuBlock);
        } else {
            // this does neither interact with the lower nor the upper block
            sequenceKeys.add(nuBlock);
        }
    }

    public void notifyRemove(Object key) {
        if (!(key instanceof Long l) || l <= 0) {
            return;
        }
        var nuBlock = new KeyBlock(l, l);
        KeyBlock maybeLower = sequenceKeys.floor(nuBlock);
        if (maybeLower == null || maybeLower.end < l) {
            // this key never existed in the first place
            return;
        }
        if (maybeLower.end == l) {
            if (maybeLower.start == l) {
                // this was the last key of the block
                sequenceKeys.remove(maybeLower);
                return;
            } else {
                // this shrinks the block
                maybeLower.end--;
                return;
            }
        }
        // this rips a hole into a block
        var upper = new KeyBlock(l + 1, maybeLower.end);
        maybeLower.end = l - 1;
        sequenceKeys.add(upper);
    }

    @ExportMessage
    public Object readHashValue(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        Object coercedKey = key;
        if (key == NIL) {
            throw new LuaError("table index is nil");
        }
        if (key instanceof Double d) {
            if (d.isNaN()) {
                throw new LuaError("table index is NaN");
            }
            if (d.doubleValue() == d.longValue()) {
                coercedKey = d.longValue();
            }
        }
        return objectLibrary.getOrDefault(this, coercedKey, NIL);
    }

    @ExportMessage
    public void writeHashEntry(Object key, Object value, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        Object coercedKey = key;
        if (key == NIL) {
            throw new LuaError("table index is nil");
        }
        if (key instanceof Double d) {
            if (d.isNaN()) {
                throw new LuaError("table index is NaN");
            }
            if (d.doubleValue() == d.longValue()) {
                coercedKey = d.longValue();
            }
        }
        if (value == NIL) {
            notifyRemove(key);
            objectLibrary.removeKey(this, coercedKey);
        } else {
            notifyInsert(key);
            objectLibrary.put(this, coercedKey, value);
        }
    }

    public void sneakyWriteHashEntry(Object key, Object value, DynamicObjectLibrary objectLibrary) {
        Object coercedKey = key;
        if (key == NIL) {
            throw new LuaError("table index is nil");
        }
        if (key instanceof Double d) {
            if (d.isNaN()) {
                throw new LuaError("table index is NaN");
            }
            if (d.doubleValue() == d.longValue()) {
                coercedKey = d.longValue();
            }
        }
        if (value == NIL) {
            objectLibrary.removeKey(this, coercedKey);
        } else {
            objectLibrary.put(this, coercedKey, value);
        }
    }

    @ExportMessage
    boolean hasHashEntries(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.getKeyArray(this).length > 0;
    }

    @ExportMessage
    boolean isHashEntryReadable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    boolean isHashEntryModifiable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    boolean isHashEntryInsertable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return !objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    long getHashSize(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.getKeyArray(this).length;
    }

    @ExportMessage
    Object getHashEntriesIterator() throws UnsupportedMessageException {
        throw UnsupportedMessageException.create();
    }

    public long luaLength() {
        return sequenceKeys.isEmpty() ? 0L : sequenceKeys.last().end;
    }

    private static final class KeyBlock implements Comparable<KeyBlock> {
        public final long start;
        public long end;

        public KeyBlock(long start, long end) {
            this.start = start;
            this.end = end;
        }

        @Override
        public int compareTo(KeyBlock o) {
            return Long.compare(start, o.start);
        }

        @Override
        public boolean equals(Object o) {
            if (o == null || getClass() != o.getClass()) return false;
            KeyBlock keyBlock = (KeyBlock) o;
            return start == keyBlock.start;
        }
    }
}
