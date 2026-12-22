package android.service.media;

import android.os.Bundle;
import android.os.IBinder;
import android.os.ResultReceiver;

// in-process replacement of the AIDL interface: MediaBrowser calls the service binder directly
public interface IMediaBrowserService {
	void connect(String pkg, Bundle rootHints, IMediaBrowserServiceCallbacks callbacks);

	void disconnect(IMediaBrowserServiceCallbacks callbacks);

	void addSubscriptionDeprecated(String uri, IMediaBrowserServiceCallbacks callbacks);

	void removeSubscriptionDeprecated(String uri, IMediaBrowserServiceCallbacks callbacks);

	void getMediaItem(String uri, ResultReceiver cb, IMediaBrowserServiceCallbacks callbacks);

	void addSubscription(String uri, IBinder token, Bundle options, IMediaBrowserServiceCallbacks callbacks);

	void removeSubscription(String uri, IBinder token, IMediaBrowserServiceCallbacks callbacks);
}
