package at.jku.ssw.lua.types;

import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.object.DynamicObjectLibrary;
import com.oracle.truffle.api.object.Shape;

import java.util.Arrays;

import static at.jku.ssw.lua.types.LuaNil.NIL;

@ExportLibrary(InteropLibrary.class)
public final class LuaTable extends LuaObject {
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
        objectLibrary.put(this, coercedKey, value);
    }

    @ExportMessage
    final boolean hasHashEntries(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.getKeyArray(this).length > 0;
    }

    @ExportMessage
    final boolean isHashEntryReadable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    final boolean isHashEntryModifiable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    final boolean isHashEntryInsertable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return !objectLibrary.containsKey(this, key);
    }

    @ExportMessage
    final long getHashSize(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return objectLibrary.getKeyArray(this).length;
    }

    @ExportMessage
    final Object getHashEntriesIterator() throws UnsupportedMessageException {
        throw UnsupportedMessageException.create();
    }

    // TODO this is REALLY BAD
    public long luaLength(DynamicObjectLibrary objectLibrary) {
        return Arrays.stream(objectLibrary.getKeyArray(this))
                .filter(k -> k instanceof Long)
                .mapToLong(l -> (Long) l)
                .max()
                .orElse(0);
    }
}
