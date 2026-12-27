package android.media.session;

import android.media.MediaMetadata;
import android.os.Handler;

public class MediaController {
    public static class Callback {
        public void onMetadataChanged(MediaMetadata m) { }
        public void onPlaybackStateChanged(PlaybackState s) { }
        public void onSessionDestroyed() { }
    }
    private final MediaSession.Token token = new MediaSession.Token();
    private final String pkg;
    public MediaMetadata metadata;
    public PlaybackState state;
    public Callback callback;

    public MediaController(String pkg) { this.pkg = pkg; }
    public String getPackageName() { return pkg; }
    public MediaSession.Token getSessionToken() { return token; }
    public MediaMetadata getMetadata() { return metadata; }
    public PlaybackState getPlaybackState() { return state; }
    public void registerCallback(Callback c, Handler h) { callback = c; }
    public void unregisterCallback(Callback c) { callback = null; }

    public void play(MediaMetadata m) { metadata = m; callback.onMetadataChanged(m); }
    public void state(int s, long pos) { state = new PlaybackState(s, pos); callback.onPlaybackStateChanged(state); }
}
