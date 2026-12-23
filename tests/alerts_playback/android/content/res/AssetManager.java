package android.content.res;

import java.io.IOException;

public final class AssetManager {
    /** The recordings the launcher is built with: a path that is not among them cannot be opened, as on the head unit. */
    private static final java.io.File ASSETS = new java.io.File(System.getProperty("alerts.assets"));

    public static boolean has(String path) { return new java.io.File(ASSETS, path).isFile(); }

    public AssetFileDescriptor openFd(String path) throws IOException {
        if (!has(path)) throw new java.io.FileNotFoundException(path);
        return new AssetFileDescriptor(path); }
}
