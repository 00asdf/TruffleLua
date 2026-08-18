package at.jku.ssw.lua.types;

import at.jku.ssw.lua.utils.DynObjReflectionHacks;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.object.DynamicObjectLibrary;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.object.PropertyMap;
import com.oracle.truffle.object.ShapeBasic;

import java.util.Arrays;
import java.util.TreeSet;

import static at.jku.ssw.lua.types.LuaNil.NIL;
import static at.jku.ssw.lua.utils.BcOpUtils.lError;

@ExportLibrary(InteropLibrary.class)
public final class LuaTable extends LuaObject {
    private static final boolean DO_SEQUENCE = false;
    private static final long SMALL_KEYS_LIMIT = 8;
    private static final long SMALL_HASH_LIMIT = 1024;

    private final TreeSet<KeyBlock> sequenceKeys = new TreeSet<>();
    private Object[] sequenceData;
    private long integerKeyCnt = 0;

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
    private Object _obj6;
    @DynamicField
    private Object _obj7;

    public LuaTable(Shape shape) {
        super(shape);
    }

    @ExportMessage
    public Object readHashValue(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        Object coercedKey = key;
        if (key == NIL) {
            throw lError("table index is nil");
        }
        if (key instanceof Double d) {
            if (d.isNaN()) {
                throw lError("table index is NaN");
            }
            if (d.doubleValue() == d.longValue()) {
                coercedKey = d.longValue();
            }
        }
        Object result;
        if (key instanceof Long l) {
            result = readLongKey(objectLibrary, l);
        } else {
            result = objectLibrary.getOrDefault(this, coercedKey, NIL);
        }
        return result;
    }

    @ExportMessage
    public void writeHashEntry(Object key, Object value, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        Object coercedKey = key;
        if (key == NIL) {
            throw lError("table index is nil");
        }
        if (key instanceof Double d) {
            if (d.isNaN()) {
                throw lError("table index is NaN");
            }
            if (d.doubleValue() == d.longValue()) {
                coercedKey = d.longValue();
            }
        }
        if (key instanceof Long l) {
            writeLongKey(objectLibrary, l, value);
        } else {
            // hash the thing
            if (value == NIL) {
                objectLibrary.removeKey(this, coercedKey);
            } else {
                objectLibrary.put(this, coercedKey, value);
            }
        }
    }

    @ExportMessage
    boolean hasHashEntries(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return !emptySequence() || objectLibrary.getKeyArray(this).length > 0;
    }

    @ExportMessage
    boolean isHashEntryReadable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return containsKey(key, objectLibrary);
    }

    @ExportMessage
    boolean isHashEntryModifiable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return containsKey(key, objectLibrary);
    }

    @ExportMessage
    boolean isHashEntryInsertable(Object key, @CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return !containsKey(key, objectLibrary);
    }

    @ExportMessage
    long getHashSize(@CachedLibrary("this") DynamicObjectLibrary objectLibrary) {
        return inSeqSize() + objectLibrary.getKeyArray(this).length;
    }

    @ExportMessage
    Object getHashEntriesIterator() throws UnsupportedMessageException {
        throw UnsupportedMessageException.create();
    }

    public boolean containsKey(Object key, DynamicObjectLibrary objectLibrary) {
        if (key instanceof Long l && l > 0 && l <= Integer.MAX_VALUE) {
            KeyBlock currentBlock = floorBlock(new KeyBlock(l));
            return currentBlock != null && currentBlock.end >= l;
        } else {
            return objectLibrary.containsKey(this, key);
        }
    }

    @CompilerDirectives.TruffleBoundary
    public Object nextKey(Object key) {
        if (!(getShape() instanceof ShapeBasic shape)) {
            throw new RuntimeException("unexpected type " + getShape().getClass().getName());
        }
        PropertyMap propertyMap = shape.getPropertyMap();
        boolean foundKeyInSequence = false;
        if (key == NIL) {
            // get the first key
            if (!sequenceKeys.isEmpty()) {
                var first = sequenceKeys.first();
                if (first != null && first.inSequence) {
                    return first.start;
                }
            }
            if (!propertyMap.isEmpty()) {
                Object nextKey = DynObjReflectionHacks.getFirstKey(propertyMap);
                return nextKey == null ? NIL : nextKey;
            }
            return NIL;
        } else {
            // we have a key
            if (key instanceof Long l && l > 0 && l <= Integer.MAX_VALUE) {
                var lBlock = new KeyBlock(l);
                KeyBlock currentBlock = sequenceKeys.floor(lBlock);
                if (currentBlock != null && currentBlock.inSequence) {
                    if (currentBlock.end <= l.longValue()) {
                        // jump to the next block
                        KeyBlock higherBlock = sequenceKeys.higher(lBlock);
                        if (higherBlock != null && higherBlock.inSequence) {
                            return higherBlock.start;
                        } else if (currentBlock.end == l.longValue()) {
                            // we found this key in the sequence but there are no more sequence keys
                            // therefore we get the head of the property key list
                            if (!propertyMap.isEmpty()) {
                                Object nextKey = DynObjReflectionHacks.getFirstKey(propertyMap);
                                return nextKey == null ? NIL : nextKey;
                            }
                            return NIL;
                        }
                    } else {
                        // continue in this block
                        return l + 1;
                    }
                }
            }
            // not in sequence data
            if (!propertyMap.containsKey(key)) {
                throw new IllegalArgumentException("key neither NIL nor in the table");
            }
            Object nextKey = DynObjReflectionHacks.getNextProperty(propertyMap, key);
            return nextKey == null ? NIL : nextKey;
        }
    }

    public long luaLength() {
        return emptySequence() ? 0L : lastBlock().end;
    }

    // =================================================================================================================
    // private state handlers
    // =================================================================================================================

    private Object readLongKey(DynamicObjectLibrary objectLibrary, long key) {
        if (key > 0 && key <= Integer.MAX_VALUE) {
            KeyBlock currentBlock = floorBlock(new KeyBlock(key));
            if (currentBlock != null && currentBlock.end >= key) {
                // this key exists in the given block
                if (currentBlock.inSequence) {
                    // this key is in the array
                    return sequenceData[(int) (key - 1)];
                }
            } else {
                // this key is not in the table
                return NIL;
            }
        }
        // we default to hashing
        return objectLibrary.getOrDefault(this, key, NIL);
    }

    private void writeLongKey(DynamicObjectLibrary objectLibrary, long key, Object value) {
        if (value == NIL) {
            // this is a remove operation
            if (key > 0 && key <= Integer.MAX_VALUE) {
                boolean wasInSequence = notifyRemove(key);
                if (wasInSequence) {
                    sequenceData[(int) (key - 1)] = null;
                    return;
                }
            }
            // fall back to hashing
            objectLibrary.removeKey(this, key);
        } else {
            // this is an insert or update
            if (key > 0 && key <= Integer.MAX_VALUE) {
                boolean isInSequence = notifyInsert(objectLibrary, key);
                if (isInSequence) {
                    sequenceData[(int) (key - 1)] = value;
                    return;
                }
            }
            // fall back to hashing
            objectLibrary.put(this, key, value);
        }
    }

    @CompilerDirectives.TruffleBoundary
    private boolean notifyInsert(DynamicObjectLibrary objectLibrary, long key) {
        integerKeyCnt++;
        boolean bigEnough = integerKeyCnt > SMALL_HASH_LIMIT;
        if (DO_SEQUENCE && bigEnough && sequenceData == null) {
            // we now want to do sequences, check if there is stuff to move
            var firstBlock = sequenceKeys.first();
            if (firstBlock.start <= SMALL_KEYS_LIMIT) {
                moveIntoArray(objectLibrary, firstBlock);
            }
        }
        var nuBlock = new KeyBlock(key, key, DO_SEQUENCE && bigEnough && (key <= SMALL_KEYS_LIMIT || sequenceData != null && key <= sequenceData.length));
        KeyBlock maybeLower = sequenceKeys.floor(nuBlock);
        // add to sequence keys list
        if (maybeLower != null) {
            // maybe put the new block into the sequence
            if (DO_SEQUENCE && bigEnough && !nuBlock.inSequence && maybeLower.inSequence && isCloseEnoughToBeMoved(maybeLower.end, key)) {
                nuBlock.inSequence = true;
            }
            if (maybeLower.start == key) {
                // this is an update at the first key of a block
                return maybeLower.inSequence;
            }
            if (maybeLower.end >= key) {
                // update into the middle of a block
                return maybeLower.inSequence;
            } else if (maybeLower.end + 1 == key) {
                // this is an extension to an existing block
                KeyBlock maybeHigher = sequenceKeys.higher(nuBlock);
                if (maybeHigher != null && maybeHigher.start == key + 1) {
                    // this plugs a hole, merge higher block into lower
                    maybeLower.end = maybeHigher.end;
                    sequenceKeys.remove(maybeHigher);
                    if (maybeLower.inSequence && !maybeHigher.inSequence) {
                        // we need to move the higher stuff into the array
                        moveIntoArray(objectLibrary, maybeHigher);
                    }
                    return maybeLower.inSequence;
                } else {
                    /*
                     * This does not interact with a possible higher block, but it possibly closes the gap to the upper
                     * block enough to cause it to slip into the array.
                     */
                    if (maybeLower.inSequence) {
                        if (maybeHigher != null && !maybeHigher.inSequence && isCloseEnoughToBeMoved(key, maybeHigher.start)) {
                            moveIntoArray(objectLibrary, maybeHigher);
                        } else {
                            // at least reserve the space
                            reserveArraySpace(key);
                        }
                    }
                    maybeLower.end = key;
                    return maybeLower.inSequence;
                }
            }
            // no interaction with a lower block
        }
        // no interaction with a lower block
        KeyBlock maybeHigher = sequenceKeys.higher(nuBlock);
        if (maybeHigher != null && maybeHigher.start == key + 1) {
            // this needs to be merged with the upper block
            nuBlock.end = maybeHigher.end;
            sequenceKeys.remove(maybeHigher);
            sequenceKeys.add(nuBlock);
            if (nuBlock.inSequence && !maybeHigher.inSequence) {
                moveIntoArray(objectLibrary, maybeHigher);
            }
            return nuBlock.inSequence;
        } else {
            // this does neither interact with the lower nor the upper block
            sequenceKeys.add(nuBlock);
            /*
             * This does not interact with a possible higher block, but it possibly closes the gap to the upper block
             * enough to cause it to slip into the array.
             */
            if (nuBlock.inSequence) {
                if (maybeHigher != null && isCloseEnoughToBeMoved(key, maybeHigher.start)) {
                    moveIntoArray(objectLibrary, maybeHigher);
                } else {
                    // at least reserve the space
                    reserveArraySpace(key);
                }
            }
            return nuBlock.inSequence;
        }
    }

    private void moveIntoArray(DynamicObjectLibrary objectLibrary, KeyBlock block) {
        assert !block.inSequence : block;
        // we need to move the higher stuff into the array
        if (sequenceData == null) {
            sequenceData = new Object[(int) SMALL_KEYS_LIMIT];
        }
        reserveArraySpace(block.end);
        // move the stuff over into the array
        for (long i = block.start; i <= block.end; i++) {
            sequenceData[(int) (i - 1)] = objectLibrary.getOrDefault(this, i, null);
            objectLibrary.removeKey(this, i);
        }
        block.inSequence = true;
        var nextBlock = sequenceKeys.higher(block);
        if (nextBlock != null && !nextBlock.inSequence && isCloseEnoughToBeMoved(block.end, nextBlock.start)) {
            // maybe cascade the move to the array
            moveIntoArray(objectLibrary, nextBlock);
        }
    }

    private boolean isCloseEnoughToBeMoved(long endOfLower, long startOfHigher) {
        return endOfLower >= startOfHigher / 2;
    }

    private void reserveArraySpace(long target) {
        if (!DO_SEQUENCE) {
            throw new IllegalStateException("WHAT HAPPENED??");
        }
        if (sequenceData == null) {
            sequenceData = new Object[(int) SMALL_KEYS_LIMIT];
        }
        if (sequenceData.length < target) {
            // we need to make more space
            sequenceData = Arrays.copyOf(sequenceData, (int) Math.min(Math.max((long) sequenceData.length << 1, target), Integer.MAX_VALUE));
        }
    }

    @CompilerDirectives.TruffleBoundary
    private boolean notifyRemove(long key) {
        integerKeyCnt--;
        var nuBlock = new KeyBlock(key);
        KeyBlock maybeLower = sequenceKeys.floor(nuBlock);
        if (maybeLower == null || maybeLower.end < key) {
            // this key never existed in the first place
            return false;
        }
        /*
         * This might leak memory if we leave a large sequence array allocated even though it is not in use anymore, but
         * that is something that can be implemented at a later date.
         */
        if (maybeLower.end == key) {
            if (maybeLower.start == key) {
                // this was the last key of the block
                sequenceKeys.remove(maybeLower);
                return maybeLower.inSequence;
            } else {
                // this shrinks the block
                maybeLower.end--;
                return maybeLower.inSequence;
            }
        }
        var upper = new KeyBlock(key + 1, maybeLower.end, maybeLower.inSequence);
        if (maybeLower.start == key) {
            // removing the first value from a block causes a replacement of the block
            sequenceKeys.remove(maybeLower);
        } else {
            // this rips a hole into a block
            maybeLower.end = key - 1;
        }
        sequenceKeys.add(upper);
        return maybeLower.inSequence;
    }

    public String toFancyString() {
        var sb = new StringBuilder();
        sb.append("LuaTable {\n  hasSequenceData=").append(sequenceData != null)
                .append("\n  size=").append(getHashSize(DynamicObjectLibrary.getUncached()))
                .append("\n  key-value pairs={");
        var lib = DynamicObjectLibrary.getUncached();
        if (getHashSize(lib) < 1) {
            // empty table
            sb.append(" }");
        } else {
            Object curKey = NIL;
            for (; ; ) {
                curKey = nextKey(curKey);
                if (curKey == NIL) {
                    break;
                }
                sb.append("\n    [").append(curKey).append(" -> ").append(readHashValue(curKey, lib)).append("]");
            }
            sb.append("\n  }");
        }
        sb.append("\n}");
        return sb.toString();
    }

    @CompilerDirectives.TruffleBoundary
    private long inSeqSize() {
        long seqSize = 0;
        for (var blk : sequenceKeys) {
            if (blk.inSequence) {
                seqSize += (blk.end + 1) - blk.start;
            }
        }
        return seqSize;
    }

    @CompilerDirectives.TruffleBoundary
    private boolean emptySequence() {
        return sequenceKeys.isEmpty();
    }

    @CompilerDirectives.TruffleBoundary
    private KeyBlock lastBlock() {
        return sequenceKeys.last();
    }

    @CompilerDirectives.TruffleBoundary
    private KeyBlock floorBlock(KeyBlock b) {
        return sequenceKeys.floor(b);
    }

    private static final class KeyBlock implements Comparable<KeyBlock> {
        public final long start;
        public long end;
        public boolean inSequence;

        public KeyBlock(long start, long end, boolean inSequence) {
            this.start = start;
            this.end = end;
            this.inSequence = inSequence;
        }

        public KeyBlock(long single) {
            this(single, single, false);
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

        @Override
        public String toString() {
            return "KeyBlock{" +
                    "start=" + start +
                    ", end=" + end +
                    ", inSequence=" + inSequence +
                    '}';
        }
    }
}
