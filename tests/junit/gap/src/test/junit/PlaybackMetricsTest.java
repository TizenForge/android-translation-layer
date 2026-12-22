package test.junit;

import android.media.metrics.PlaybackMetrics;
import junit.framework.TestCase;

public class PlaybackMetricsTest extends TestCase {
	public void testBuilder() {
		PlaybackMetrics metrics = new PlaybackMetrics.Builder()
			.setMediaDurationMillis(60000)
			.setStreamSource(PlaybackMetrics.STREAM_SOURCE_NETWORK)
			.setStreamType(PlaybackMetrics.STREAM_TYPE_HLS)
			.setPlaybackType(PlaybackMetrics.PLAYBACK_TYPE_VOD)
			.setDrmType(PlaybackMetrics.DRM_TYPE_NONE)
			.setPlayerName("player")
			.setPlayerVersion("1.0")
			.setVideoFramesPlayed(100)
			.setVideoFramesDropped(2)
			.setAudioUnderrunCount(1)
			.setNetworkBytesRead(4096)
			.setNetworkTransferDurationMillis(300)
			.build();
		assertEquals(60000, metrics.getMediaDurationMillis());
		assertEquals(PlaybackMetrics.STREAM_SOURCE_NETWORK, metrics.getStreamSource());
		assertEquals(PlaybackMetrics.STREAM_TYPE_HLS, metrics.getStreamType());
		assertEquals(PlaybackMetrics.PLAYBACK_TYPE_VOD, metrics.getPlaybackType());
		assertEquals(PlaybackMetrics.DRM_TYPE_NONE, metrics.getDrmType());
		assertEquals("player", metrics.getPlayerName());
		assertEquals("1.0", metrics.getPlayerVersion());
		assertEquals(100, metrics.getVideoFramesPlayed());
		assertEquals(2, metrics.getVideoFramesDropped());
		assertEquals(1, metrics.getAudioUnderrunCount());
		assertEquals(4096, metrics.getNetworkBytesRead());
		assertEquals(300, metrics.getNetworkTransferDurationMillis());
	}

	public void testDefaults() {
		PlaybackMetrics metrics = new PlaybackMetrics.Builder().build();
		assertEquals(-1, metrics.getMediaDurationMillis());
		assertEquals(-1, metrics.getVideoFramesPlayed());
		assertEquals(-1, metrics.getNetworkBytesRead());
		assertNull(metrics.getPlayerName());
	}
}
