package android.content;

import java.util.HashMap;
import java.util.Map;

public final class MemoryPreferences implements SharedPreferences {
    private final Map<String, Object> values = new HashMap<String, Object>();
    public volatile boolean commitResult = true;
    public int commitCount;
    public synchronized boolean contains(String key) { return values.containsKey(key); }
    public synchronized String getString(String key, String fallback) { return values.containsKey(key) ? (String) values.get(key) : fallback; }
    public synchronized int getInt(String key, int fallback) { return values.containsKey(key) ? ((Number) values.get(key)).intValue() : fallback; }
    public synchronized long getLong(String key, long fallback) { return values.containsKey(key) ? ((Number) values.get(key)).longValue() : fallback; }
    public synchronized float getFloat(String key, float fallback) { return values.containsKey(key) ? ((Number) values.get(key)).floatValue() : fallback; }
    public synchronized boolean getBoolean(String key, boolean fallback) { return values.containsKey(key) ? (Boolean) values.get(key) : fallback; }
    public Editor edit() { return new Edit(); }
    private final class Edit implements Editor {
        private final Map<String, Object> changes = new HashMap<String, Object>();
        public Editor putString(String key, String value) { changes.put(key, value); return this; }
        public Editor putInt(String key, int value) { changes.put(key, value); return this; }
        public Editor putLong(String key, long value) { changes.put(key, value); return this; }
        public Editor putFloat(String key, float value) { changes.put(key, value); return this; }
        public Editor putBoolean(String key, boolean value) { changes.put(key, value); return this; }
        public Editor remove(String key) { changes.put(key, null); return this; }
        public void apply() { save(); }
        public boolean commit() { synchronized (MemoryPreferences.this) { commitCount++; save(); return commitResult; } }
        private void save() {
            synchronized (MemoryPreferences.this) {
                for (Map.Entry<String, Object> entry : changes.entrySet()) {
                    if (entry.getValue() == null) values.remove(entry.getKey());
                    else values.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }
}
