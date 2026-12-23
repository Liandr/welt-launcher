package android.media;

public final class AudioManager {
    public static final int STREAM_MUSIC = 3, AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3;
    public static final int MODE_NORMAL = 0, MODE_IN_CALL = 2;
    public static final int AUDIOFOCUS_REQUEST_GRANTED = 1, AUDIOFOCUS_REQUEST_FAILED = 0;
    public static final int AUDIOFOCUS_LOSS = -1, AUDIOFOCUS_LOSS_TRANSIENT = -2, AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -3;
    public interface OnAudioFocusChangeListener { void onAudioFocusChange(int change); }
    public boolean granted = true;
    public int mode = MODE_NORMAL;
    public int requestedStream = -1;
    public OnAudioFocusChangeListener owner;
    public int getMode() { return mode; }
    /** Loudness of the prompt stream as the head unit keeps it; other streams are not the player's business. */
    public int maxVolume = 30, volume = 12, volumeFlags = -1;
    public boolean volumeFails;
    private void promptOnly(int stream) {
        if (stream != 9) throw new AssertionError("Loudness of stream " + stream + " touched");
        if (volumeFails) throw new SecurityException("refused");
    }
    public int getStreamMaxVolume(int stream) { promptOnly(stream); return maxVolume; }
    public int getStreamVolume(int stream) { promptOnly(stream); return volume; }
    public void setStreamVolume(int stream, int index, int flags) {
        promptOnly(stream);
        if (index < 0 || index > maxVolume) throw new AssertionError("Loudness out of range: " + index);
        volume = index;
        volumeFlags = flags;
    }
    public int requestAudioFocus(OnAudioFocusChangeListener listener, int stream, int hint) {
        requestedStream = stream;
        if (hint != AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) throw new AssertionError("Expected transient ducking focus");
        if (!granted) return AUDIOFOCUS_REQUEST_FAILED;
        owner = listener;
        return AUDIOFOCUS_REQUEST_GRANTED;
    }
    public int abandonAudioFocus(OnAudioFocusChangeListener listener) {
        if (owner == listener) owner = null;
        return AUDIOFOCUS_REQUEST_GRANTED;
    }
}
