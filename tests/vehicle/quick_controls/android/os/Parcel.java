package android.os;

import java.util.ArrayList;
import java.util.List;

/** In-memory host Parcel. No IPC, Android runtime or device is used. */
public final class Parcel {
    public static int obtained, recycled;
    public String token;
    public final List<Integer> ints = new ArrayList<Integer>();
    private int position;
    private boolean closed;
    public static Parcel obtain() { obtained++; return new Parcel(); }
    public void recycle() { if (closed) throw new AssertionError("Double recycle"); closed = true; recycled++; }
    public void writeInterfaceToken(String descriptor) { token = descriptor; }
    public void writeInt(int value) { ints.add(value); }
    public int readInt() { return ints.get(position++); }
    public int dataSize() { return ints.size() * 4; }
    public void setDataPosition(int offset) { position = offset / 4; }
    public static void reset() { obtained = recycled = 0; }
}
