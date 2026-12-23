package android.content;

import android.content.res.AssetManager;
import android.media.AudioManager;

public final class Context {
    public static final String AUDIO_SERVICE = "audio";
    public final AudioManager audio = new AudioManager();
    private final AssetManager assets = new AssetManager();

    public Context getApplicationContext() { return this; }
    public AssetManager getAssets() { return assets; }
    public Object getSystemService(String service) {
        if (!AUDIO_SERVICE.equals(service)) throw new AssertionError(service);
        return audio;
    }
}
