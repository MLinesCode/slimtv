package android.media.session;

import android.content.ComponentName;

import java.util.Collections;
import java.util.List;

public class MediaSessionManager {
    public interface OnActiveSessionsChangedListener { void onActiveSessionsChanged(List<MediaController> l); }
    public List<MediaController> getActiveSessions(ComponentName c) { return Collections.emptyList(); }
}
