package android.service.media;

import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.os.Bundle;
import java.util.List;

public interface IMediaBrowserServiceCallbacks {
	void onConnect(String root, MediaSession.Token session, Bundle extras);

	void onConnectFailed();

	void onLoadChildren(String mediaId, List<MediaBrowser.MediaItem> list, Bundle options);
}
