package android.media;

import android.content.res.AssetFileDescriptor;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class MediaPlayer {
    public interface OnPreparedListener { void onPrepared(MediaPlayer mp); }
    public interface OnCompletionListener { void onCompletion(MediaPlayer mp); }
    public interface OnErrorListener { boolean onError(MediaPlayer mp, int what, int extra); }

    public static final List<MediaPlayer> instances = new ArrayList<>();
    public static final List<String> starts = new ArrayList<>();
    public String asset;
    public boolean released;
    private OnPreparedListener prepared;
    private OnCompletionListener completed;
    private OnErrorListener failed;
    private OnPreparedListener preparedAtRequest;
    private OnCompletionListener completedAtRequest;
    private OnErrorListener failedAtRequest;
    public MediaPlayer() { instances.add(this); }
    public int streamType = AudioManager.STREAM_MUSIC;
    public void setAudioStreamType(int stream) {
        if (preparedAtRequest != null) throw new AssertionError("Stream set after preparation");
        streamType = stream;
    }
    public AudioAttributes attributes;
    public void setAudioAttributes(AudioAttributes attributes) { this.attributes = attributes; }
    public void setDataSource(FileDescriptor file, long offset, long length) throws IOException {
        if (offset != 256 || length != 8192) throw new AssertionError("Empty or unbounded APK asset");
        asset = AssetFileDescriptor.pathOf(file);
    }
    public void setOnPreparedListener(OnPreparedListener value) { prepared = value; }
    public void setOnCompletionListener(OnCompletionListener value) { completed = value; }
    public void setOnErrorListener(OnErrorListener value) { failed = value; }
    public void prepareAsync() {
        if (asset == null || prepared == null) throw new AssertionError("Preparing without source or callback");
        preparedAtRequest = prepared;
        completedAtRequest = completed;
        failedAtRequest = failed;
    }
    public void start() {
        if (released) throw new AssertionError("Tried to start obsolete player " + asset);
        starts.add(asset);
    }
    public void release() { released = true; }
    // Retain callbacks captured during preparation so tests can deliver an already queued platform event after release.
    public void ready() { preparedAtRequest.onPrepared(this); }
    public void complete() { completedAtRequest.onCompletion(this); }
    public void error() { failedAtRequest.onError(this, 1, 0); }
}
