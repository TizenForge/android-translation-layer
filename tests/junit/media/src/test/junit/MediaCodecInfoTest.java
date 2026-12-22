package test.junit;

import android.media.MediaCodecInfo;
import android.media.MediaCodecInfo.AudioCapabilities;
import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaCodecInfo.VideoCapabilities;
import android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.util.Range;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import junit.framework.TestCase;

public class MediaCodecInfoTest extends TestCase {
	private static final String[] VIDEO_TYPES = {MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_VP9};

	private static CodecCapabilities capabilities(String type) {
		for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())
			if (!info.isEncoder() && Arrays.asList(info.getSupportedTypes()).contains(type))
				return info.getCapabilitiesForType(type);
		throw new AssertionError("no decoder for " + type);
	}

	private static VideoCapabilities decoder(String type) {
		return capabilities(type).getVideoCapabilities();
	}

	private static CodecProfileLevel level(int profile, int level) {
		CodecProfileLevel value = new CodecProfileLevel();
		value.profile = profile;
		value.level = level;
		return value;
	}

	public void testCodecNamesAndKinds() {
		MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
		assertTrue(infos.length > 0);
		for (MediaCodecInfo info : infos) {
			assertEquals(info.getName(), !info.isAlias(), info.getName().equals(info.getCanonicalName()));
			assertFalse(info.getName(), info.isHardwareAccelerated() && info.isSoftwareOnly());
		}
	}

	public void testOnlySecureDecodersHaveSecurePlayback() {
		for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
			CodecCapabilities caps = info.getCapabilitiesForType(info.getSupportedTypes()[0]);
			boolean secure = info.getName().endsWith(".secure");
			assertEquals(info.getName(), secure, caps.isFeatureSupported(CodecCapabilities.FEATURE_SecurePlayback));
			assertEquals(info.getName(), secure, caps.isFeatureRequired(CodecCapabilities.FEATURE_SecurePlayback));
		}
	}

	public void testVideoDecodersHaveSizeAndRateLimits() {
		for (String type : VIDEO_TYPES) {
			VideoCapabilities video = decoder(type);
			assertTrue(type, video.isSizeSupported(1280, 720));
			assertTrue(type, video.areSizeAndRateSupported(1280, 720, 30));
			assertFalse(type, video.isSizeSupported(8192, 8192));
			assertFalse(type, video.isSizeSupported(7680, 4320));
			assertFalse(type, video.areSizeAndRateSupported(3840, 2160, 120));
			assertFalse(type, video.areSizeAndRateSupported(1920, 1080, 960));
		}
	}

	public void testAacDecoderLimits() {
		AudioCapabilities aac = capabilities(MediaFormat.MIMETYPE_AUDIO_AAC).getAudioCapabilities();
		assertEquals(Range.create(8000, 510000), aac.getBitrateRange());
		assertEquals(1, aac.getMinInputChannelCount());
		Range<Integer>[] channels = aac.getInputChannelCountRanges();
		assertEquals(1, channels.length);
		assertEquals(Range.create(1, aac.getMaxInputChannelCount()), channels[0]);
		int[] rates = aac.getSupportedSampleRates();
		assertEquals(rates.length, aac.getSupportedSampleRateRanges().length);
		for (int rate : rates)
			assertTrue(aac.isSampleRateSupported(rate));
		assertTrue(aac.isSampleRateSupported(44100));
		assertFalse(aac.isSampleRateSupported(96000));
		assertFalse(aac.isSampleRateSupported(12345));
	}

	public void testOpusDecoderLimits() {
		AudioCapabilities opus = capabilities(MediaFormat.MIMETYPE_AUDIO_OPUS).getAudioCapabilities();
		assertEquals(Range.create(6000, 510000), opus.getBitrateRange());
		assertTrue(opus.isSampleRateSupported(48000));
		assertFalse(opus.isSampleRateSupported(44100));
		assertFalse(opus.isSampleRateSupported(96000));
	}

	public void testMp3DecoderLimits() {
		CodecCapabilities caps = capabilities(MediaFormat.MIMETYPE_AUDIO_MPEG);
		AudioCapabilities mp3 = caps.getAudioCapabilities();
		assertEquals(Range.create(8000, 320000), mp3.getBitrateRange());
		assertEquals(2, mp3.getMaxInputChannelCount());
		assertTrue(mp3.isSampleRateSupported(44100));
		assertFalse(mp3.isSampleRateSupported(96000));
		assertFalse(caps.isFeatureSupported(CodecCapabilities.FEATURE_AdaptivePlayback));
	}

	private static boolean aacSupports(int rate, int channels, int bitRate) {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels);
		if (bitRate > 0)
			format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate);
		return capabilities(MediaFormat.MIMETYPE_AUDIO_AAC).isFormatSupported(format);
	}

	public void testAudioFormatMustBeInTheLimits() {
		assertTrue(aacSupports(44100, 2, 0));
		assertFalse(aacSupports(96000, 2, 0));
		assertFalse(aacSupports(48000, 9, 0));
		assertTrue(aacSupports(44100, 2, 128000));
		assertFalse(aacSupports(44100, 2, 900000));
		CodecCapabilities aac = capabilities(MediaFormat.MIMETYPE_AUDIO_AAC);
		MediaFormat typeOnly = new MediaFormat();
		typeOnly.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_AUDIO_AAC);
		assertTrue(aac.isFormatSupported(typeOnly));
		assertFalse(aac.isFormatSupported(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 2)));
	}

	public void testVideoFormatOutsideTheDecoderLimitsIsNotSupported() {
		CodecCapabilities avc = capabilities(MediaFormat.MIMETYPE_VIDEO_AVC);
		MediaFormat hd = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080);
		assertTrue(avc.isFormatSupported(hd));
		hd.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
		assertTrue(avc.isFormatSupported(hd));
		hd.setInteger(MediaFormat.KEY_FRAME_RATE, 900);
		assertFalse(avc.isFormatSupported(hd));
		assertFalse(avc.isFormatSupported(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 7680, 4320)));
		MediaFormat typeOnly = new MediaFormat();
		typeOnly.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_AVC);
		assertTrue(avc.isFormatSupported(typeOnly));
		assertEquals(null, new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 7680, 4320)));
	}

	public void testVideoDecoderHasNoAudioLimits() {
		assertNull(capabilities(MediaFormat.MIMETYPE_VIDEO_AVC).getAudioCapabilities());
	}

	public void testVideoDecodersHaveNoPerformancePoints() {
		for (String type : VIDEO_TYPES)
			assertNull(type, decoder(type).getSupportedPerformancePoints());
	}

	public void testProfileLevelsAreEqualByValue() {
		CodecProfileLevel value = level(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel41);
		CodecProfileLevel same = level(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel41);
		CodecProfileLevel other = level(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel4);
		assertEquals(value, same);
		assertFalse(value.equals(other));
		assertFalse(value.equals(null));
		assertFalse(value.equals("text"));
		assertEquals(4104, value.hashCode());
		List<CodecProfileLevel> list = Arrays.asList(other, value);
		assertEquals(1, list.indexOf(same));
		Set<CodecProfileLevel> set = new HashSet<CodecProfileLevel>(list);
		assertTrue(set.contains(same));
	}

	public void testPerformancePointRoundsTheSizeToMacroblocks() {
		assertEquals("PerformancePoint(1920x1088@60)", new PerformancePoint(1920, 1080, 60).toString());
		assertEquals("PerformancePoint(112x112@10)", new PerformancePoint(100, 100, 10).toString());
		assertEquals("PerformancePoint(16x16@1)", new PerformancePoint(0, 0, 0).toString());
		assertEquals("PerformancePoint(720x576@25)", PerformancePoint.SD_25.toString());
		assertEquals("PerformancePoint(1280x720@240)", PerformancePoint.HD_240.toString());
		assertEquals("PerformancePoint(3840x2160@60)", PerformancePoint.UHD_60.toString());
	}

	public void testPerformancePointsAreEqualByValue() {
		PerformancePoint point = new PerformancePoint(1920, 1080, 60);
		assertEquals(PerformancePoint.FHD_60, point);
		assertFalse(point.equals(PerformancePoint.FHD_50));
		assertFalse(point.equals("text"));
		assertEquals(60, point.hashCode());
		assertEquals(240, PerformancePoint.UHD_240.hashCode());
	}

	public void testPerformancePointCoversAnEqualOrSlowerPoint() {
		assertTrue(PerformancePoint.FHD_60.covers(PerformancePoint.HD_60));
		assertTrue(PerformancePoint.UHD_60.covers(new PerformancePoint(1920, 1080, 59)));
		assertTrue(PerformancePoint.UHD_60.covers(new PerformancePoint(3840, 2160, 60)));
		assertTrue(PerformancePoint.FHD_60.covers(new PerformancePoint(1080, 1920, 60)));
		assertTrue(PerformancePoint.FHD_60.covers(new PerformancePoint(2560, 800, 30)));
		assertFalse(PerformancePoint.FHD_60.covers(PerformancePoint.FHD_120));
		assertFalse(PerformancePoint.HD_60.covers(PerformancePoint.FHD_60));
		assertFalse(PerformancePoint.UHD_30.covers(PerformancePoint.FHD_60));
		assertFalse(PerformancePoint.SD_30.covers(new PerformancePoint(721, 481, 29)));
	}

	public void testPerformancePointCoversAFormat() {
		MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080);
		assertTrue(PerformancePoint.FHD_24.covers(format));
		format.setFloat(MediaFormat.KEY_FRAME_RATE, 59.94f);
		assertTrue(PerformancePoint.FHD_60.covers(format));
		format.setInteger(MediaFormat.KEY_FRAME_RATE, 61);
		assertFalse(PerformancePoint.FHD_60.covers(format));
	}
}
