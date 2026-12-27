package android.media.session;

public class PlaybackState {
    private final int state;
    private final long pos, at;
    public PlaybackState(int state, long pos) { this.state = state; this.pos = pos; at = android.os.SystemClock.now; }
    public int getState() { return state; }
    public long getPosition() { return pos; }
    public long getLastPositionUpdateTime() { return at; }
    public float getPlaybackSpeed() { return 1; }
}
