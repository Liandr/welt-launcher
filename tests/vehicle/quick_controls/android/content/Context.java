package android.content;

public class Context {
    public static final int MODE_PRIVATE = 0;
    public final MemoryPreferences preferences = new MemoryPreferences();
    public Context getApplicationContext() { return this; }
    public SharedPreferences getSharedPreferences(String name, int mode) { return preferences; }
}
