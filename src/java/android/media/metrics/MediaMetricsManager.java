package android.media.metrics;

// ATL has no media metrics service, so getSystemService returns null and apps skip the metrics.
public final class MediaMetricsManager {
	public static final long INVALID_TIMESTAMP = -1;

	private MediaMetricsManager() {}
}
