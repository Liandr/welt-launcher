package android.content.res;

import java.io.Closeable;
import java.io.FileDescriptor;
import java.util.IdentityHashMap;
import java.util.Map;

public final class AssetFileDescriptor implements Closeable {
    private static final Map<FileDescriptor, String> opened = new IdentityHashMap<>();
    private final FileDescriptor descriptor = new FileDescriptor();

    AssetFileDescriptor(String path) { opened.put(descriptor, path); }
    public FileDescriptor getFileDescriptor() { return descriptor; }
    public long getStartOffset() { return 256; }
    public long getLength() { return 8192; }
    public static String pathOf(FileDescriptor descriptor) {
        String path = opened.get(descriptor);
        if (path == null) throw new AssertionError("Unknown or already closed descriptor");
        return path;
    }
    public static int openCount() { return opened.size(); }
    public void close() { opened.remove(descriptor); }
}
