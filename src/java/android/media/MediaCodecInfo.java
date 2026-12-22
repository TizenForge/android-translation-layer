package android.media;

import android.os.Process;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Vector;

public class MediaCodecInfo {

	private static final int AV1_PROFILE_MAIN8 = 1;
	private static final int AV1_PROFILE_MAIN10 = 2;
	private static final int AV1_LEVEL_51 = 0x2000;

	/* The limits of the levels of each codec standard: the level, the luma samples per second, the luma samples of a
	   frame and the longest side. AVC counts in macroblocks of 256 samples. The rates are the decode rates. */
	private static final long[][] AVC_LEVELS = {
		{CodecProfileLevel.AVCLevel41, 245760L * 256, 8192 * 256, avcSide(8192)},
		{CodecProfileLevel.AVCLevel42, 522240L * 256, 8704 * 256, avcSide(8704)},
		{CodecProfileLevel.AVCLevel5, 589824L * 256, 22080 * 256, avcSide(22080)},
		{CodecProfileLevel.AVCLevel51, 983040L * 256, 36864 * 256, avcSide(36864)},
		{CodecProfileLevel.AVCLevel52, 2073600L * 256, 36864 * 256, avcSide(36864)},
		{CodecProfileLevel.AVCLevel6, 4177920L * 256, 139264 * 256, avcSide(139264)},
		{CodecProfileLevel.AVCLevel61, 8355840L * 256, 139264 * 256, avcSide(139264)},
		{CodecProfileLevel.AVCLevel62, 16711680L * 256, 139264 * 256, avcSide(139264)},
	};
	private static final long[][] HEVC_LEVELS = {
		{CodecProfileLevel.HEVCMainTierLevel4, 66846720L, 2228224, hevcSide(2228224)},
		{CodecProfileLevel.HEVCMainTierLevel41, 133693440L, 2228224, hevcSide(2228224)},
		{CodecProfileLevel.HEVCMainTierLevel5, 267386880L, 8912896, hevcSide(8912896)},
		{CodecProfileLevel.HEVCMainTierLevel51, 534773760L, 8912896, hevcSide(8912896)},
		{CodecProfileLevel.HEVCMainTierLevel52, 1069547520L, 8912896, hevcSide(8912896)},
		{CodecProfileLevel.HEVCMainTierLevel6, 1069547520L, 35651584, hevcSide(35651584)},
		{CodecProfileLevel.HEVCMainTierLevel61, 2139095040L, 35651584, hevcSide(35651584)},
		{CodecProfileLevel.HEVCMainTierLevel62, 4278190080L, 35651584, hevcSide(35651584)},
	};
	private static final long[][] VP9_LEVELS = {
		{CodecProfileLevel.VP9Level4, 83558400L, 2228224, 4096},
		{CodecProfileLevel.VP9Level41, 160432128L, 2228224, 4096},
		{CodecProfileLevel.VP9Level5, 311951360L, 8912896, 8192},
		{CodecProfileLevel.VP9Level51, 588251136L, 8912896, 8384},
		{CodecProfileLevel.VP9Level52, 1176502272L, 8912896, 8192},
		{CodecProfileLevel.VP9Level6, 1176502272L, 35651584, 16384},
		{CodecProfileLevel.VP9Level61, 2353004544L, 35651584, 16384},
		{CodecProfileLevel.VP9Level62, 4706009088L, 35651584, 16384},
	};
	private static final long[][] AV1_LEVELS = {
		{0x100, 136396800L, 2228224, 4096},
		{0x200, 272793600L, 2228224, 4096},
		{0x1000, 273715200L, 8912896, 8192},
		{AV1_LEVEL_51, 547430400L, 8912896, 8192},
		{0x4000, 1094860800L, 8912896, 8192},
		{0x8000, 1176502272L, 8912896, 8192},
		{0x10000, 1176502272L, 35651584, 16384},
		{0x20000, 2189721600L, 35651584, 16384},
		{0x40000, 4379443200L, 35651584, 16384},
	};

	private static long avcSide(int frameBlocks) {
		return (long)Math.sqrt(frameBlocks * 8) * 16;
	}

	private static long hevcSide(int frameSamples) {
		return (long)Math.sqrt((frameSamples >> 6) * 8) * 8;
	}

	private static long[][] levelsOf(String mime) {
		if ("video/avc".equalsIgnoreCase(mime))
			return AVC_LEVELS;
		if ("video/hevc".equalsIgnoreCase(mime))
			return HEVC_LEVELS;
		if ("video/x-vnd.on2.vp9".equalsIgnoreCase(mime))
			return VP9_LEVELS;
		if ("video/av01".equalsIgnoreCase(mime))
			return AV1_LEVELS;
		return null;
	}

	/* The lowest level that holds every performance point of the decoder, or the fallback without performance points. */
	private static int levelFor(String mime, Map<String, Object> details, int fallback) {
		long[][] levels = levelsOf(mime);
		int chosen = -1;
		for (Map.Entry<String, Object> entry : details.entrySet()) {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("performance-point-(\\d+)x(\\d+)-range").matcher(entry.getKey());
			if (!m.matches())
				continue;
			String rate = String.valueOf(entry.getValue());
			long width = Long.parseLong(m.group(1)), height = Long.parseLong(m.group(2));
			long fps = Long.parseLong(rate.substring(rate.lastIndexOf('-') + 1));
			long samples = levels == AVC_LEVELS ? ((width + 15) / 16) * ((height + 15) / 16) * 256 : width * height;
			int index = levels.length - 1;
			for (int i = 0; i < levels.length; i++) {
				if (levels[i][2] >= samples && levels[i][1] >= samples * fps && levels[i][3] >= Math.max(width, height)) {
					index = i;
					break;
				}
			}
			chosen = Math.max(chosen, index);
		}
		return chosen < 0 ? fallback : (int)levels[chosen][0];
	}

	/* Android gives a decoder for protected packets the name of the normal decoder with this end. */
	static final String SECURE_SUFFIX = ".secure";

	static String withoutSecure(String name) {
		return name.endsWith(SECURE_SUFFIX) ? name.substring(0, name.length() - SECURE_SUFFIX.length()) : name;
	}

	private static final Range<Integer> POSITIVE_INTEGERS = Range.create(1, Integer.MAX_VALUE);

	private static final int ERROR_UNSUPPORTED = (1 << 1);

	private static final int FLAG_IS_ENCODER = (1 << 0);
	private static final int FLAG_IS_VENDOR = (1 << 1);
	private static final int FLAG_IS_SOFTWARE_ONLY = (1 << 2);
	private static final int FLAG_IS_HARDWARE_ACCELERATED = (1 << 3);

	private static final Range<Integer> SIZE_RANGE = Process.is64Bit() ? Range.create(1, 32768) : Range.create(1, 4096);

	private static int checkPowerOfTwo(int value, String message) {
		if ((value & (value - 1)) != 0) {
			throw new IllegalArgumentException(message);
		}
		return value;
	}

	private String name;
	private String canonicalName;
	private int flags;
	private String mime;

	// Each codec is a decoder of the TV media player hardware, or a decoder of ATL on the CPU.
	public MediaCodecInfo(String name, String mime) {
		this.name = name;
		this.canonicalName = name;
		this.flags = FLAG_IS_VENDOR | (MediaCodecList.isSoftware(name) ? FLAG_IS_SOFTWARE_ONLY : FLAG_IS_HARDWARE_ACCELERATED);
		this.mime = mime;
	}

	public String getName() {
		return name;
	}

	public String getCanonicalName() {
		return canonicalName;
	}

	public boolean isAlias() {
		return !name.equals(canonicalName);
	}

	public boolean isEncoder() {
		return (flags & FLAG_IS_ENCODER) != 0;
	}

	public boolean isVendor() {
		return (flags & FLAG_IS_VENDOR) != 0;
	}

	public boolean isSoftwareOnly() {
		return (flags & FLAG_IS_SOFTWARE_ONLY) != 0;
	}

	public boolean isHardwareAccelerated() {
		return (flags & FLAG_IS_HARDWARE_ACCELERATED) != 0;
	}

	public String[] getSupportedTypes() {
		return new String[] {mime};
	}

	public CodecCapabilities getCapabilitiesForType(String type) {
		if (!mime.equalsIgnoreCase(type))
			throw new IllegalArgumentException("unsupported type " + type);
		Map<String, Object> details = new HashMap<String, Object>();
		String[] limits = MediaCodecList.native_getCodecLimits(withoutSecure(name));
		for (int i = 0; i + 1 < limits.length; i += 2)
			details.put(limits[i], limits[i + 1]);
		CodecCapabilities caps = new CodecCapabilities(mime, new MediaFormat(details));
		caps.secure = name.endsWith(SECURE_SUFFIX);
		int hdr = isEncoder() ? 0 : MediaCodecList.native_getHdrSupport();
		boolean hdr10 = (hdr & 1) != 0;
		boolean hdr10Plus = (hdr & 2) != 0;
		if ("video/avc".equals(mime)) {
			int level = levelFor(mime, details, CodecProfileLevel.AVCLevel51);
			caps.profileLevels = new CodecProfileLevel[] {
				new CodecProfileLevel(CodecProfileLevel.AVCProfileBaseline, level),
				new CodecProfileLevel(CodecProfileLevel.AVCProfileMain, level),
				new CodecProfileLevel(CodecProfileLevel.AVCProfileHigh, level),
			};
		} else if ("video/hevc".equals(mime)) {
			int level = levelFor(mime, details, CodecProfileLevel.HEVCMainTierLevel51);
			caps.profileLevels = new CodecProfileLevel[] {
				new CodecProfileLevel(CodecProfileLevel.HEVCProfileMain, level),
				new CodecProfileLevel(CodecProfileLevel.HEVCProfileMain10, level),
			};
			caps.profileLevels = withHdr(caps.profileLevels, hdr10, hdr10Plus, CodecProfileLevel.HEVCProfileMain10HDR10,
			                             CodecProfileLevel.HEVCProfileMain10HDR10Plus, level);
		} else if ("video/x-vnd.on2.vp9".equals(mime)) {
			int level = levelFor(mime, details, CodecProfileLevel.VP9Level51);
			caps.profileLevels = new CodecProfileLevel[] {
				new CodecProfileLevel(CodecProfileLevel.VP9Profile0, level),
				new CodecProfileLevel(CodecProfileLevel.VP9Profile2, level),
			};
			caps.profileLevels = withHdr(caps.profileLevels, hdr10, hdr10Plus, CodecProfileLevel.VP9Profile2HDR,
			                             CodecProfileLevel.VP9Profile2HDR10Plus, level);
		} else if ("video/av01".equals(mime)) {
			int level = levelFor(mime, details, AV1_LEVEL_51);
			caps.profileLevels = new CodecProfileLevel[] {
				new CodecProfileLevel(AV1_PROFILE_MAIN8, level),
				new CodecProfileLevel(AV1_PROFILE_MAIN10, level),
			};
			caps.profileLevels = withHdr(caps.profileLevels, hdr10, hdr10Plus, CodecProfileLevel.AV1ProfileMain10HDR10,
			                             CodecProfileLevel.AV1ProfileMain10HDR10Plus, level);
		} else if ("audio/mp4a-latm".equals(mime)) {
			caps.profileLevels = new CodecProfileLevel[] {
				new CodecProfileLevel(CodecProfileLevel.AACObjectLC, 0),
				new CodecProfileLevel(CodecProfileLevel.AACObjectHE, 0),
				new CodecProfileLevel(CodecProfileLevel.AACObjectHE_PS, 0),
			};
		}
		return caps;
	}

	// The TV decoders take the HDR10 static and HDR10+ dynamic metadata in the stream, so the panel sets the HDR profiles.
	private static CodecProfileLevel[] withHdr(CodecProfileLevel[] base, boolean hdr10, boolean hdr10Plus, int hdr10Profile, int hdr10PlusProfile, int level) {
		if (!hdr10)
			return base;
		CodecProfileLevel[] out = java.util.Arrays.copyOf(base, base.length + (hdr10Plus ? 2 : 1));
		out[base.length] = new CodecProfileLevel(hdr10Profile, level);
		if (hdr10Plus)
			out[base.length + 1] = new CodecProfileLevel(hdr10PlusProfile, level);
		return out;
	}

	public static class CodecCapabilities {
		public static final int COLOR_FormatMonochrome = 1;
		public static final int COLOR_Format8bitRGB332 = 2;
		public static final int COLOR_Format12bitRGB444 = 3;
		public static final int COLOR_Format16bitARGB4444 = 4;
		public static final int COLOR_Format16bitARGB1555 = 5;
		public static final int COLOR_Format16bitRGB565 = 6;
		public static final int COLOR_Format16bitBGR565 = 7;
		public static final int COLOR_Format18bitRGB666 = 8;
		public static final int COLOR_Format18bitARGB1665 = 9;
		public static final int COLOR_Format19bitARGB1666 = 0xa;
		public static final int COLOR_Format24bitRGB888 = 0xb;
		public static final int COLOR_Format24bitBGR888 = 0xc;
		public static final int COLOR_Format24bitARGB1887 = 0xd;
		public static final int COLOR_Format25bitARGB1888 = 0xe;
		public static final int COLOR_Format32bitBGRA8888 = 0xf;
		public static final int COLOR_Format32bitARGB8888 = 0x10;
		public static final int COLOR_FormatYUV411Planar = 0x11;
		public static final int COLOR_FormatYUV411PackedPlanar = 0x12;
		public static final int COLOR_FormatYUV420Planar = 0x13;
		public static final int COLOR_FormatYUV420PackedPlanar = 0x14;
		public static final int COLOR_FormatYUV420SemiPlanar = 0x15;
		public static final int COLOR_FormatYUV422Planar = 0x16;
		public static final int COLOR_FormatYUV422PackedPlanar = 0x17;
		public static final int COLOR_FormatYUV422SemiPlanar = 0x18;
		public static final int COLOR_FormatYCbYCr = 0x19;
		public static final int COLOR_FormatYCrYCb = 0x1a;
		public static final int COLOR_FormatCbYCrY = 0x1b;
		public static final int COLOR_FormatCrYCbY = 0x1c;
		public static final int COLOR_FormatYUV444Interleaved = 0x1d;
		public static final int COLOR_FormatRawBayer8bit = 0x1e;
		public static final int COLOR_FormatRawBayer10bit = 0x1f;
		public static final int COLOR_FormatRawBayer8bitcompressed = 0x20;
		public static final int COLOR_FormatL2 = 0x21;
		public static final int COLOR_FormatL4 = 0x22;
		public static final int COLOR_FormatL8 = 0x23;
		public static final int COLOR_FormatL16 = 0x24;
		public static final int COLOR_FormatL24 = 0x25;
		public static final int COLOR_FormatL32 = 0x26;
		public static final int COLOR_FormatYUV420PackedSemiPlanar = 0x27;
		public static final int COLOR_FormatYUV422PackedSemiPlanar = 0x28;
		public static final int COLOR_Format18BitBGR666 = 0x29;
		public static final int COLOR_Format24BitARGB6666 = 0x2a;
		public static final int COLOR_Format24BitABGR6666 = 0x2b;
		public static final int COLOR_TI_FormatYUV420PackedSemiPlanar = 0x7f000100;
		public static final int COLOR_QCOM_FormatYUV420SemiPlanar = 0x7fa30c00;
		public static final int COLOR_FormatSurface = 0x7f000789;
		public static final String FEATURE_AdaptivePlayback = "adaptive-playback";
		public static final int COLOR_FormatYUV420Flexible = 0x7f420888;
		public static final String FEATURE_SecurePlayback = "secure-playback";
		public static final String FEATURE_TunneledPlayback = "tunneled-playback";
		public static final int COLOR_Format32bitABGR8888 = 0x7f00a000;
		public static final int COLOR_FormatRGBAFlexible = 0x7f36a888;
		public static final int COLOR_FormatRGBFlexible = 0x7f36b888;
		public static final int COLOR_FormatYUV422Flexible = 0x7f422888;
		public static final int COLOR_FormatYUV444Flexible = 0x7f444888;
		public static final String FEATURE_IntraRefresh = "intra-refresh";
		public static final String FEATURE_PartialFrame = "partial-frame";
		public static final String FEATURE_DynamicTimestamp = "dynamic-timestamp";
		public static final String FEATURE_FrameParsing = "frame-parsing";
		public static final String FEATURE_MultipleFrames = "multiple-frames";
		public static final int COLOR_Format32bitABGR2101010 = 0x7f00aaa2;
		public static final int COLOR_Format64bitABGRFloat = 0x7f000f16;
		public static final int COLOR_FormatYUVP010 = 0x36;

		public CodecProfileLevel[] profileLevels = new CodecProfileLevel[0];
		public int[] colorFormats = new int[0];
		private String mime;
		private boolean secure;
		private final Map<String, Object> details;
		int mError;
		private AudioCapabilities mAudioCaps;

		public CodecCapabilities() {
			details = new HashMap<String, Object>();
		}

		CodecCapabilities(String mime, MediaFormat info) {
			this.mime = mime;
			details = info.getMap();
			if (mime.toLowerCase().startsWith("audio/"))
				mAudioCaps = AudioCapabilities.create(info, this);
		}

		public String getMimeType() {
			return mime;
		}

		public boolean isFormatSupported(MediaFormat format) {
			if (mime == null || !mime.equalsIgnoreCase(format.getString(MediaFormat.KEY_MIME)))
				return false;
			if (mAudioCaps != null && !mAudioCaps.supportsFormat(format))
				return false;
			VideoCapabilities video = getVideoCapabilities();
			return video == null || video.supportsFormat(format);
		}

		private static boolean supportsBitrate(
		    Range<Integer> bitrateRange, MediaFormat format) {
			Map<String, Object> map = format.getMap();

			// consider max bitrate over average bitrate for support
			Integer maxBitrate = (Integer)map.get(MediaFormat.KEY_MAX_BIT_RATE);
			Integer bitrate = (Integer)map.get(MediaFormat.KEY_BIT_RATE);
			if (bitrate == null) {
				bitrate = maxBitrate;
			} else if (maxBitrate != null) {
				bitrate = Math.max(bitrate, maxBitrate);
			}

			if (bitrate != null && bitrate > 0) {
				return bitrateRange.contains(bitrate);
			}

			return true;
		}

		// The TV player changes the video size in the stream, and audio decoders have no adaptive playback.
		public boolean isFeatureSupported(String feature) {
			if (FEATURE_SecurePlayback.equals(feature))
				return secure;
			return FEATURE_AdaptivePlayback.equals(feature) && mime != null && mime.startsWith("video/");
		}

		public boolean isFeatureRequired(String feature) {
			return secure && FEATURE_SecurePlayback.equals(feature);
		}

		public AudioCapabilities getAudioCapabilities() {
			return mAudioCaps;
		}

		public VideoCapabilities getVideoCapabilities() {
			return mime != null && mime.startsWith("video/") ? new VideoCapabilities(mime, profileLevels, details) : null;
		}

		public int getMaxSupportedInstances() {
			return 1;
		}
	}

	public static final class CodecProfileLevel {
		public static final int H263ProfileBaseline = 1;
		public static final int H263ProfileH320Coding = 2;
		public static final int H263ProfileBackwardCompatible = 4;
		public static final int H263ProfileISWV2 = 8;
		public static final int H263ProfileISWV3 = 0x10;
		public static final int H263ProfileHighCompression = 0x20;
		public static final int H263ProfileInternet = 0x40;
		public static final int H263ProfileInterlace = 0x80;
		public static final int H263ProfileHighLatency = 0x100;
		public static final int H263Level10 = 1;
		public static final int H263Level20 = 2;
		public static final int H263Level30 = 4;
		public static final int H263Level40 = 8;
		public static final int H263Level45 = 0x10;
		public static final int H263Level50 = 0x20;
		public static final int H263Level60 = 0x40;
		public static final int H263Level70 = 0x80;
		public static final int MPEG4ProfileSimple = 1;
		public static final int MPEG4ProfileSimpleScalable = 2;
		public static final int MPEG4ProfileCore = 4;
		public static final int MPEG4ProfileMain = 8;
		public static final int MPEG4ProfileNbit = 0x10;
		public static final int MPEG4ProfileScalableTexture = 0x20;
		public static final int MPEG4ProfileSimpleFace = 0x40;
		public static final int MPEG4ProfileSimpleFBA = 0x80;
		public static final int MPEG4ProfileBasicAnimated = 0x100;
		public static final int MPEG4ProfileHybrid = 0x200;
		public static final int MPEG4ProfileAdvancedRealTime = 0x400;
		public static final int MPEG4ProfileCoreScalable = 0x800;
		public static final int MPEG4ProfileAdvancedCoding = 0x1000;
		public static final int MPEG4ProfileAdvancedCore = 0x2000;
		public static final int MPEG4ProfileAdvancedScalable = 0x4000;
		public static final int MPEG4ProfileAdvancedSimple = 0x8000;
		public static final int MPEG4Level0 = 1;
		public static final int MPEG4Level0b = 2;
		public static final int MPEG4Level1 = 4;
		public static final int MPEG4Level2 = 8;
		public static final int MPEG4Level3 = 0x10;
		public static final int MPEG4Level4 = 0x20;
		public static final int MPEG4Level4a = 0x40;
		public static final int MPEG4Level5 = 0x80;
		public static final int DolbyVisionProfileDvavPen = 2;
		public static final int DolbyVisionProfileDvavPer = 1;
		public static final int DolbyVisionProfileDvheDen = 8;
		public static final int DolbyVisionProfileDvheDer = 4;
		public static final int DolbyVisionProfileDvheDtb = 0x80;
		public static final int DolbyVisionProfileDvheDth = 0x40;
		public static final int DolbyVisionProfileDvheDtr = 0x10;
		public static final int DolbyVisionProfileDvheStn = 0x20;
		public static final int VP9Profile2HDR = 0x1000;
		public static final int VP9Profile3HDR = 0x2000;
		public static final int DolbyVisionProfileDvavSe = 0x200;
		public static final int DolbyVisionProfileDvheSt = 0x100;
		public static final int AV1ProfileMain10 = 2;
		public static final int AV1ProfileMain10HDR10 = 0x1000;
		public static final int AV1ProfileMain10HDR10Plus = 0x2000;
		public static final int AV1ProfileMain8 = 1;
		public static final int HEVCProfileMain10HDR10Plus = 0x2000;
		public static final int DolbyVisionProfileDvav110 = 0x400;

		public int profile;
		public int level;

		public CodecProfileLevel() {}

		public CodecProfileLevel(int profile, int level) {
			this.profile = profile;
			this.level = level;
		}

		@Override
		public boolean equals(Object obj) {
			if (obj instanceof CodecProfileLevel) {
				CodecProfileLevel other = (CodecProfileLevel)obj;
				return other.profile == profile && other.level == level;
			}
			return false;
		}

		@Override
		public int hashCode() {
			return Long.hashCode(((long)profile << Integer.SIZE) | level);
		}

		// AVC profiles
		public static final int AVCProfileBaseline = 0x01;
		public static final int AVCProfileMain = 0x02;
		public static final int AVCProfileExtended = 0x04;
		public static final int AVCProfileHigh = 0x08;
		public static final int AVCProfileHigh10 = 0x10;
		public static final int AVCProfileHigh422 = 0x20;
		public static final int AVCProfileHigh444 = 0x40;

		// AVC levels
		public static final int AVCLevel1 = 0x01;
		public static final int AVCLevel1b = 0x02;
		public static final int AVCLevel11 = 0x04;
		public static final int AVCLevel12 = 0x08;
		public static final int AVCLevel13 = 0x10;
		public static final int AVCLevel2 = 0x20;
		public static final int AVCLevel21 = 0x40;
		public static final int AVCLevel22 = 0x80;
		public static final int AVCLevel3 = 0x100;
		public static final int AVCLevel31 = 0x200;
		public static final int AVCLevel32 = 0x400;
		public static final int AVCLevel4 = 0x800;
		public static final int AVCLevel41 = 0x1000;
		public static final int AVCLevel42 = 0x2000;
		public static final int AVCLevel5 = 0x4000;
		public static final int AVCLevel51 = 0x8000;
		public static final int AVCLevel52 = 0x10000;
		public static final int AVCLevel6 = 0x20000;
		public static final int AVCLevel61 = 0x40000;
		public static final int AVCLevel62 = 0x80000;

		// VP9 profiles
		public static final int VP9Profile0 = 0x01;
		public static final int VP9Profile1 = 0x02;
		public static final int VP9Profile2 = 0x04;
		public static final int VP9Profile3 = 0x08;
		public static final int VP9Profile2HDR10Plus = 0x4000;
		public static final int VP9Profile3HDR10Plus = 0x8000;

		// VP9 levels
		public static final int VP9Level1 = 0x1;
		public static final int VP9Level11 = 0x2;
		public static final int VP9Level2 = 0x4;
		public static final int VP9Level21 = 0x8;
		public static final int VP9Level3 = 0x10;
		public static final int VP9Level31 = 0x20;
		public static final int VP9Level4 = 0x40;
		public static final int VP9Level41 = 0x80;
		public static final int VP9Level5 = 0x100;
		public static final int VP9Level51 = 0x200;
		public static final int VP9Level52 = 0x400;
		public static final int VP9Level6 = 0x800;
		public static final int VP9Level61 = 0x1000;
		public static final int VP9Level62 = 0x2000;

		// VP8 profile/level
		public static final int VP8ProfileMain = 0x01;
		public static final int VP8LevelMain = 0x01;

		// HEVC profiles
		public static final int HEVCProfileMain = 0x01;
		public static final int HEVCProfileMain10 = 0x02;
		public static final int HEVCProfileMain10HDR10 = 0x1000;
		public static final int HEVCProfileMainStill = 0x04;

		// HEVC levels
		public static final int HEVCMainTierLevel1 = 0x1;
		public static final int HEVCMainTierLevel2 = 0x4;
		public static final int HEVCMainTierLevel21 = 0x10;
		public static final int HEVCMainTierLevel3 = 0x40;
		public static final int HEVCMainTierLevel31 = 0x100;
		public static final int HEVCMainTierLevel4 = 0x400;
		public static final int HEVCMainTierLevel41 = 0x1000;
		public static final int HEVCMainTierLevel5 = 0x4000;
		public static final int HEVCMainTierLevel51 = 0x10000;
		public static final int HEVCMainTierLevel52 = 0x40000;
		public static final int HEVCMainTierLevel6 = 0x100000;
		public static final int HEVCMainTierLevel61 = 0x400000;
		public static final int HEVCMainTierLevel62 = 0x1000000;
		public static final int HEVCHighTierLevel1 = 0x2;
		public static final int HEVCHighTierLevel2 = 0x8;
		public static final int HEVCHighTierLevel21 = 0x20;
		public static final int HEVCHighTierLevel3 = 0x80;
		public static final int HEVCHighTierLevel31 = 0x200;
		public static final int HEVCHighTierLevel4 = 0x800;
		public static final int HEVCHighTierLevel41 = 0x2000;
		public static final int HEVCHighTierLevel5 = 0x8000;
		public static final int HEVCHighTierLevel51 = 0x20000;
		public static final int HEVCHighTierLevel52 = 0x80000;
		public static final int HEVCHighTierLevel6 = 0x200000;
		public static final int HEVCHighTierLevel61 = 0x800000;
		public static final int HEVCHighTierLevel62 = 0x2000000;

		// AAC profiles
		public static final int AACObjectMain = 1;
		public static final int AACObjectLC = 2;
		public static final int AACObjectSSR = 3;
		public static final int AACObjectLTP = 4;
		public static final int AACObjectHE = 5;
		public static final int AACObjectScalable = 6;
		public static final int AACObjectERLC = 17;
		public static final int AACObjectERScalable = 20;
		public static final int AACObjectLD = 23;
		public static final int AACObjectHE_PS = 29;
		public static final int AACObjectELD = 39;
		public static final int AACObjectXHE = 42;
	}

	public static class VideoCapabilities {
		private int blockSize = 1;
		private int maxBlocks = Integer.MAX_VALUE;
		private long maxBlocksPerSecond = Long.MAX_VALUE;
		private int maxLengthInBlocks = 32768;
		private List<PerformancePoint> mPerformancePoints;

		VideoCapabilities() {}

		VideoCapabilities(String mime, CodecProfileLevel[] profileLevels, Map<String, Object> map) {
			applyLevelLimits(mime, profileLevels);
			mPerformancePoints = getPerformancePoints(map);
			applyPerformancePoints();
		}

		private void applyPerformancePoints() {
			if (mPerformancePoints == null || mPerformancePoints.isEmpty())
				return;
			long blocks = 0;
			long rate = 0;
			int area = blockSize * blockSize;
			for (PerformancePoint pp : mPerformancePoints) {
				blocks = Math.max(blocks, pp.getMaxMacroBlocks() * 256L / area);
				rate = Math.max(rate, pp.getMaxMacroBlockRate() * 256L / area);
			}
			maxBlocks = (int)Math.min(maxBlocks, blocks);
			maxBlocksPerSecond = Math.min(maxBlocksPerSecond, rate);
		}

		boolean supportsFormat(MediaFormat format) {
			Map<String, Object> map = format.getMap();
			Integer width = (Integer)map.get(MediaFormat.KEY_WIDTH);
			Integer height = (Integer)map.get(MediaFormat.KEY_HEIGHT);
			Number rate = (Number)map.get(MediaFormat.KEY_FRAME_RATE);
			if (width == null || height == null)
				return rate == null || getSupportedFrameRates().contains((int)Math.ceil(rate.doubleValue()));
			return rate == null ? supports(width, height, 0, false) : supports(width, height, rate.doubleValue(), true);
		}

		public static final class PerformancePoint {
			private Size mBlockSize;
			private int mWidth;
			private int mHeight;
			private int mMaxFrameRate;
			private long mMaxMacroBlockRate;

			public int getMaxMacroBlocks() {
				return saturateLongToInt(mWidth * (long)mHeight);
			}

			public int getMaxFrameRate() {
				return mMaxFrameRate;
			}

			public long getMaxMacroBlockRate() {
				return mMaxMacroBlockRate;
			}

			public String toString() {
				int blockWidth = 16 * mBlockSize.getWidth();
				int blockHeight = 16 * mBlockSize.getHeight();
				int origRate = (int)Utils.divUp(mMaxMacroBlockRate, getMaxMacroBlocks());
				String info = (mWidth * 16) + "x" + (mHeight * 16) + "@" + origRate;
				if (origRate < mMaxFrameRate) {
					info += ", max " + mMaxFrameRate + "fps";
				}
				if (blockWidth > 16 || blockHeight > 16) {
					info += ", " + blockWidth + "x" + blockHeight + " blocks";
				}
				return "PerformancePoint(" + info + ")";
			}

			@Override
			public int hashCode() {
				return mMaxFrameRate;
			}

			public PerformancePoint(int width, int height, int frameRate, int maxFrameRate, Size blockSize) {
				checkPowerOfTwo(blockSize.getWidth(), "block width");
				checkPowerOfTwo(blockSize.getHeight(), "block height");

				mBlockSize = new Size(Utils.divUp(blockSize.getWidth(), 16),
				                      Utils.divUp(blockSize.getHeight(), 16));
				mWidth = (int)(Utils.divUp(Math.max(1L, width),
				                           Math.max(blockSize.getWidth(), 16))
				               * mBlockSize.getWidth());
				mHeight = (int)(Utils.divUp(Math.max(1L, height),
				                            Math.max(blockSize.getHeight(), 16))
				                * mBlockSize.getHeight());
				mMaxFrameRate = Math.max(1, Math.max(frameRate, maxFrameRate));
				mMaxMacroBlockRate = Math.max(1, frameRate) * getMaxMacroBlocks();
			}

			public PerformancePoint(PerformancePoint pp, Size newBlockSize) {
				this(
				    pp.mWidth * 16, pp.mHeight * 16,
				    (int)Utils.divUp(pp.mMaxMacroBlockRate, pp.getMaxMacroBlocks()),
				    pp.mMaxFrameRate,
				    new Size(Math.max(newBlockSize.getWidth(), pp.mBlockSize.getWidth() * 16),
				             Math.max(newBlockSize.getHeight(), pp.mBlockSize.getHeight() * 16)));
			}

			public PerformancePoint(int width, int height, int frameRate) {
				this(width, height, frameRate, frameRate, new Size(16, 16));
			}

			private int saturateLongToInt(long value) {
				if (value < Integer.MIN_VALUE) {
					return Integer.MIN_VALUE;
				} else if (value > Integer.MAX_VALUE) {
					return Integer.MAX_VALUE;
				} else {
					return (int)value;
				}
			}

			private int align(int value, int alignment) {
				return Utils.divUp(value, alignment) * alignment;
			}

			private void checkPowerOfTwo2(int value, String description) {
				if (value == 0 || (value & (value - 1)) != 0) {
					throw new IllegalArgumentException(
					    description + " (" + value + ") must be a power of 2");
				}
			}

			public boolean covers(MediaFormat format) {
				PerformancePoint other = new PerformancePoint(
				    format.getInteger(MediaFormat.KEY_WIDTH, 0),
				    format.getInteger(MediaFormat.KEY_HEIGHT, 0),
				    Math.round((float)(Math.ceil(format.getNumber(MediaFormat.KEY_FRAME_RATE, 0).doubleValue()))));
				return covers(other);
			}

			public boolean covers(PerformancePoint other) {
				Size commonSize = getCommonBlockSize(other);
				PerformancePoint aligned = new PerformancePoint(this, commonSize);
				PerformancePoint otherAligned = new PerformancePoint(other, commonSize);

				return (aligned.getMaxMacroBlocks() >= otherAligned.getMaxMacroBlocks()
				        && aligned.mMaxFrameRate >= otherAligned.mMaxFrameRate
				        && aligned.mMaxMacroBlockRate >= otherAligned.mMaxMacroBlockRate);
			}

			private Size getCommonBlockSize(PerformancePoint other) {
				return new Size(
				    Math.max(mBlockSize.getWidth(), other.mBlockSize.getWidth()) * 16,
				    Math.max(mBlockSize.getHeight(), other.mBlockSize.getHeight()) * 16);
			}

			@Override
			public boolean equals(Object o) {
				if (o instanceof PerformancePoint) {
					PerformancePoint other = (PerformancePoint)o;
					Size commonSize = getCommonBlockSize(other);
					PerformancePoint aligned = new PerformancePoint(this, commonSize);
					PerformancePoint otherAligned = new PerformancePoint(other, commonSize);

					return (aligned.getMaxMacroBlocks() == otherAligned.getMaxMacroBlocks()
					        && aligned.mMaxFrameRate == otherAligned.mMaxFrameRate
					        && aligned.mMaxMacroBlockRate == otherAligned.mMaxMacroBlockRate);
				}
				return false;
			}

			public static final PerformancePoint SD_24 = new PerformancePoint(720, 480, 24);
			public static final PerformancePoint SD_25 = new PerformancePoint(720, 576, 25);
			public static final PerformancePoint SD_30 = new PerformancePoint(720, 480, 30);
			public static final PerformancePoint SD_48 = new PerformancePoint(720, 480, 48);
			public static final PerformancePoint SD_50 = new PerformancePoint(720, 576, 50);
			public static final PerformancePoint SD_60 = new PerformancePoint(720, 480, 60);
			public static final PerformancePoint HD_24 = new PerformancePoint(1280, 720, 24);
			public static final PerformancePoint HD_25 = new PerformancePoint(1280, 720, 25);
			public static final PerformancePoint HD_30 = new PerformancePoint(1280, 720, 30);
			public static final PerformancePoint HD_50 = new PerformancePoint(1280, 720, 50);
			public static final PerformancePoint HD_60 = new PerformancePoint(1280, 720, 60);
			public static final PerformancePoint HD_100 = new PerformancePoint(1280, 720, 100);
			public static final PerformancePoint HD_120 = new PerformancePoint(1280, 720, 120);
			public static final PerformancePoint HD_200 = new PerformancePoint(1280, 720, 200);
			public static final PerformancePoint HD_240 = new PerformancePoint(1280, 720, 240);
			public static final PerformancePoint FHD_24 = new PerformancePoint(1920, 1080, 24);
			public static final PerformancePoint FHD_25 = new PerformancePoint(1920, 1080, 25);
			public static final PerformancePoint FHD_30 = new PerformancePoint(1920, 1080, 30);
			public static final PerformancePoint FHD_50 = new PerformancePoint(1920, 1080, 50);
			public static final PerformancePoint FHD_60 = new PerformancePoint(1920, 1080, 60);
			public static final PerformancePoint FHD_100 = new PerformancePoint(1920, 1080, 100);
			public static final PerformancePoint FHD_120 = new PerformancePoint(1920, 1080, 120);
			public static final PerformancePoint FHD_200 = new PerformancePoint(1920, 1080, 200);
			public static final PerformancePoint FHD_240 = new PerformancePoint(1920, 1080, 240);
			public static final PerformancePoint UHD_24 = new PerformancePoint(3840, 2160, 24);
			public static final PerformancePoint UHD_25 = new PerformancePoint(3840, 2160, 25);
			public static final PerformancePoint UHD_30 = new PerformancePoint(3840, 2160, 30);
			public static final PerformancePoint UHD_50 = new PerformancePoint(3840, 2160, 50);
			public static final PerformancePoint UHD_60 = new PerformancePoint(3840, 2160, 60);
			public static final PerformancePoint UHD_100 = new PerformancePoint(3840, 2160, 100);
			public static final PerformancePoint UHD_120 = new PerformancePoint(3840, 2160, 120);
			public static final PerformancePoint UHD_200 = new PerformancePoint(3840, 2160, 200);
			public static final PerformancePoint UHD_240 = new PerformancePoint(3840, 2160, 240);
		}

		public List<PerformancePoint> getSupportedPerformancePoints() {
			return mPerformancePoints;
		}

		private List<PerformancePoint> getPerformancePoints(Map<String, Object> map) {
			Vector<PerformancePoint> ret = new Vector<>();
			final String prefix = "performance-point-";
			Set<String> keys = map.keySet();
			for (String key : keys) {
				if (!key.startsWith(prefix)) {
					continue;
				}
				String subKey = key.substring(prefix.length());
				if (subKey.equals("none") && ret.size() == 0) {
					return Collections.unmodifiableList(ret);
				}
				String[] temp = key.split("-");
				if (temp.length != 4) {
					continue;
				}
				String sizeStr = temp[2];
				Size size = Utils.parseSize(sizeStr, null);
				if (size == null || size.getWidth() * size.getHeight() <= 0) {
					continue;
				}
				if (size.getWidth() > SIZE_RANGE.getUpper()
				    || size.getHeight() > SIZE_RANGE.getUpper()) {
					size = new Size(
					    Math.min(size.getWidth(), SIZE_RANGE.getUpper()),
					    Math.min(size.getHeight(), SIZE_RANGE.getUpper()));
				}
				Range<Long> range = Utils.parseLongRange(map.get(key), null);
				if (range == null || range.getLower() < 0 || range.getUpper() < 0) {
					continue;
				}
				PerformancePoint given = new PerformancePoint(
				    size.getWidth(), size.getHeight(), range.getLower().intValue(),
				    range.getUpper().intValue(), new Size(blockSize, blockSize));
				PerformancePoint rotated = new PerformancePoint(
				    size.getHeight(), size.getWidth(), range.getLower().intValue(),
				    range.getUpper().intValue(), new Size(blockSize, blockSize));
				ret.add(given);
				if (!given.covers(rotated)) {
					ret.add(rotated);
				}
			}

			if (ret.size() == 0) {
				return null;
			}

			ret.sort(new Comparator<PerformancePoint>() {
				@Override
				public int compare(PerformancePoint a, PerformancePoint b) {
					return -((a.getMaxMacroBlocks() != b.getMaxMacroBlocks()) ? (a.getMaxMacroBlocks() < b.getMaxMacroBlocks() ? -1 : 1) : (a.getMaxMacroBlockRate() != b.getMaxMacroBlockRate()) ? (a.getMaxMacroBlockRate() < b.getMaxMacroBlockRate() ? -1 : 1)
					                                                                                                            : (a.getMaxFrameRate() != b.getMaxFrameRate()) ? (a.getMaxFrameRate() < b.getMaxFrameRate() ? -1 : 1)
					                                                                                                                                                           : 0);
				}
			});

			return Collections.unmodifiableList(ret);
		}

		private static int divUp(int num, int den) {
			return (num + den - 1) / den;
		}

		private static long divUp(long num, long den) {
			return (num + den - 1) / den;
		}

		private void applyLevelLimits(String mime, CodecProfileLevel[] profileLevels) {
			long bps = 0;
			int blocks = 0;
			int dim = 0;
			long[][] levels = levelsOf(mime);
			for (CodecProfileLevel pl : profileLevels) {
				for (int i = 0; levels != null && i < levels.length; i++) {
					if (levels[i][0] == pl.level) {
						bps = Math.max(bps, levels[i][1]);
						blocks = Math.max(blocks, (int)levels[i][2]);
						dim = Math.max(dim, (int)levels[i][3]);
					}
				}
			}
			if (blocks == 0)
				return;
			blockSize = "video/avc".equalsIgnoreCase(mime) ? 16 : 8;
			int area = blockSize * blockSize;
			maxBlocks = divUp(blocks, area);
			maxBlocksPerSecond = divUp(bps, area);
			maxLengthInBlocks = divUp(dim, blockSize);
		}

		private boolean supports(int width, int height, double rate, boolean withRate) {
			if (width < 1 || height < 1 || width > maxLengthInBlocks * blockSize || height > maxLengthInBlocks * blockSize)
				return false;
			if (withRate && (rate < 0 || Math.ceil(rate) > 960))
				return false;
			long count = (long)divUp(width, blockSize) * divUp(height, blockSize);
			if (count > maxBlocks)
				return false;
			return !withRate || count * rate <= maxBlocksPerSecond;
		}

		public int getWidthAlignment() {
			return 1;
		}

		public int getHeightAlignment() {
			return 1;
		}

		public boolean areSizeAndRateSupported(int width, int height, double frameRate) {
			return supports(width, height, frameRate, true);
		}

		public boolean isSizeSupported(int width, int height) {
			return supports(width, height, 0, false);
		}

		public Range<Integer> getSupportedWidths() {
			return new Range<>(1, Math.min(maxLengthInBlocks, maxBlocks) * blockSize);
		}

		public Range<Integer> getSupportedHeights() {
			return new Range<>(1, Math.min(maxLengthInBlocks, maxBlocks) * blockSize);
		}

		public Range<Integer> getSupportedWidthsFor(int height) {
			if (!getSupportedHeights().contains(height))
				throw new IllegalArgumentException("unsupported height");
			return new Range<>(1, Math.min(maxLengthInBlocks, maxBlocks / divUp(height, blockSize)) * blockSize);
		}

		public Range<Integer> getSupportedHeightsFor(int width) {
			if (!getSupportedWidths().contains(width))
				throw new IllegalArgumentException("unsupported width");
			return new Range<>(1, Math.min(maxLengthInBlocks, maxBlocks / divUp(width, blockSize)) * blockSize);
		}

		public Range<Integer> getSupportedFrameRates() {
			return new Range<>(0, 960);
		}

		public Range<Double> getSupportedFrameRatesFor(int width, int height) {
			if (!isSizeSupported(width, height))
				throw new IllegalArgumentException("unsupported size");
			long count = (long)divUp(width, blockSize) * divUp(height, blockSize);
			return new Range<>(Math.max(1.0 / count, 0.0), Math.min(maxBlocksPerSecond / (double)count, 960.0));
		}

		public Range<Double> getAchievableFrameRatesFor(int width, int height) {
			return null;
		}

		public Range<Integer> getBitrateRange() {
			return new Range<>(1, 500000000);
		}
	}

	public static final class AudioCapabilities {
		private static final String TAG = "AudioCapabilities";
		private CodecCapabilities mParent;
		private Range<Integer> mBitrateRange;

		private int[] mSampleRates;
		private Range<Integer>[] mSampleRateRanges;
		private Range<Integer>[] mInputChannelRanges;

		private static final int MAX_INPUT_CHANNEL_COUNT = 30;

		/* AudioSystem.OUT_CHANNEL_COUNT_MAX, which is FCC_LIMIT (FCC_12) in Android 12 */
		private static final int OUT_CHANNEL_COUNT_MAX = 12;

		public Range<Integer> getBitrateRange() {
			return mBitrateRange;
		}

		public int[] getSupportedSampleRates() {
			return mSampleRates != null ? Arrays.copyOf(mSampleRates, mSampleRates.length) : null;
		}

		public Range<Integer>[] getSupportedSampleRateRanges() {
			return Arrays.copyOf(mSampleRateRanges, mSampleRateRanges.length);
		}

		public int getMaxInputChannelCount() {
			int overall_max = 0;
			for (int i = mInputChannelRanges.length - 1; i >= 0; i--) {
				int lmax = mInputChannelRanges[i].getUpper();
				if (lmax > overall_max) {
					overall_max = lmax;
				}
			}
			return overall_max;
		}

		public int getMinInputChannelCount() {
			int overall_min = MAX_INPUT_CHANNEL_COUNT;
			for (int i = mInputChannelRanges.length - 1; i >= 0; i--) {
				int lmin = mInputChannelRanges[i].getLower();
				if (lmin < overall_min) {
					overall_min = lmin;
				}
			}
			return overall_min;
		}

		public Range<Integer>[] getInputChannelCountRanges() {
			return Arrays.copyOf(mInputChannelRanges, mInputChannelRanges.length);
		}

		private AudioCapabilities() {}

		public static AudioCapabilities create(
		    MediaFormat info, CodecCapabilities parent) {
			AudioCapabilities caps = new AudioCapabilities();
			caps.init(info, parent);
			return caps;
		}

		private void init(MediaFormat info, CodecCapabilities parent) {
			mParent = parent;
			initWithPlatformLimits();
			applyLevelLimits();
			parseFromInfo(info);
		}

		private void initWithPlatformLimits() {
			mBitrateRange = Range.create(0, Integer.MAX_VALUE);
			mInputChannelRanges = new Range[] {Range.create(1, MAX_INPUT_CHANNEL_COUNT)};
			final int minSampleRate = android.os.SystemProperties.getInt("ro.mediacodec.min_sample_rate", 7350);
			final int maxSampleRate = android.os.SystemProperties.getInt("ro.mediacodec.max_sample_rate", 192000);
			mSampleRateRanges = new Range[] {Range.create(minSampleRate, maxSampleRate)};
			mSampleRates = null;
		}

		private boolean supports(Integer sampleRate, Integer inputChannels) {
			// channels and sample rates are checked orthogonally
			if (inputChannels != null) {
				int ix = Utils.binarySearchDistinctRanges(
				    mInputChannelRanges, inputChannels);
				if (ix < 0) {
					return false;
				}
			}
			if (sampleRate != null) {
				int ix = Utils.binarySearchDistinctRanges(
				    mSampleRateRanges, sampleRate);
				if (ix < 0) {
					return false;
				}
			}
			return true;
		}

		public boolean isSampleRateSupported(int sampleRate) {
			return supports(sampleRate, null);
		}

		private void limitSampleRates(int[] rates) {
			Arrays.sort(rates);
			ArrayList<Range<Integer>> ranges = new ArrayList<Range<Integer>>();
			for (int rate : rates) {
				if (supports(rate, null /* channels */)) {
					ranges.add(Range.create(rate, rate));
				}
			}
			mSampleRateRanges = ranges.toArray(new Range[ranges.size()]);
			createDiscreteSampleRates();
		}

		private void createDiscreteSampleRates() {
			mSampleRates = new int[mSampleRateRanges.length];
			for (int i = 0; i < mSampleRateRanges.length; i++) {
				mSampleRates[i] = mSampleRateRanges[i].getLower();
			}
		}

		private void limitSampleRates(Range<Integer>[] rateRanges) {
			Utils.sortDistinctRanges(rateRanges);
			mSampleRateRanges = Utils.intersectSortedDistinctRanges(mSampleRateRanges, rateRanges);

			// check if all values are discrete
			for (Range<Integer> range : mSampleRateRanges) {
				if (!range.getLower().equals(range.getUpper())) {
					mSampleRates = null;
					return;
				}
			}
			createDiscreteSampleRates();
		}

		private void applyLevelLimits() {
			int[] sampleRates = null;
			Range<Integer> sampleRateRange = null, bitRates = null;
			int maxChannels = MAX_INPUT_CHANNEL_COUNT;
			String mime = mParent.getMimeType();

			if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_MPEG)) {
				sampleRates = new int[] {
				    8000, 11025, 12000,
				    16000, 22050, 24000,
				    32000, 44100, 48000};
				bitRates = Range.create(8000, 320000);
				maxChannels = 2;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_AMR_NB)) {
				sampleRates = new int[] {8000};
				bitRates = Range.create(4750, 12200);
				maxChannels = 1;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_AMR_WB)) {
				sampleRates = new int[] {16000};
				bitRates = Range.create(6600, 23850);
				maxChannels = 1;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_AAC)) {
				sampleRates = new int[] {
				    7350, 8000,
				    11025, 12000, 16000,
				    22050, 24000, 32000,
				    44100, 48000, 64000,
				    88200, 96000};
				bitRates = Range.create(8000, 510000);
				maxChannels = 48;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_VORBIS)) {
				bitRates = Range.create(32000, 500000);
				sampleRateRange = Range.create(8000, 192000);
				maxChannels = 255;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_OPUS)) {
				bitRates = Range.create(6000, 510000);
				sampleRates = new int[] {8000, 12000, 16000, 24000, 48000};
				maxChannels = 255;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_RAW)) {
				sampleRateRange = Range.create(1, 96000);
				bitRates = Range.create(1, 10000000);
				maxChannels = OUT_CHANNEL_COUNT_MAX;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_FLAC)) {
				sampleRateRange = Range.create(1, 655350);
				// lossless codec, so bitrate is ignored
				maxChannels = 255;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_G711_ALAW)
			           || mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_G711_MLAW)) {
				sampleRates = new int[] {8000};
				bitRates = Range.create(64000, 64000);
				// platform allows multiple channels for this format
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_MSGSM)) {
				sampleRates = new int[] {8000};
				bitRates = Range.create(13000, 13000);
				maxChannels = 1;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_AC3)) {
				maxChannels = 6;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_EAC3)) {
				maxChannels = 16;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_EAC3_JOC)) {
				sampleRates = new int[] {48000};
				bitRates = Range.create(32000, 6144000);
				maxChannels = 16;
			} else if (mime.equalsIgnoreCase(MediaFormat.MIMETYPE_AUDIO_AC4)) {
				sampleRates = new int[] {44100, 48000, 96000, 192000};
				bitRates = Range.create(16000, 2688000);
				maxChannels = 24;
			} else {
				Log.w(TAG, "Unsupported mime " + mime);
				mParent.mError |= ERROR_UNSUPPORTED;
			}

			// restrict ranges
			if (sampleRates != null) {
				limitSampleRates(sampleRates);
			} else if (sampleRateRange != null) {
				limitSampleRates(new Range[] {sampleRateRange});
			}

			Range<Integer> channelRange = Range.create(1, maxChannels);

			applyLimits(new Range[] {channelRange}, bitRates);
		}

		private void applyLimits(Range<Integer>[] inputChannels, Range<Integer> bitRates) {

			// clamp & make a local copy
			Range<Integer>[] myInputChannels = new Range[inputChannels.length];
			for (int i = 0; i < inputChannels.length; i++) {
				int lower = inputChannels[i].clamp(1);
				int upper = inputChannels[i].clamp(MAX_INPUT_CHANNEL_COUNT);
				myInputChannels[i] = Range.create(lower, upper);
			}

			// sort, intersect with existing, & save channel list
			Utils.sortDistinctRanges(myInputChannels);
			Range<Integer>[] joinedChannelList =
			    Utils.intersectSortedDistinctRanges(myInputChannels, mInputChannelRanges);
			mInputChannelRanges = joinedChannelList;

			if (bitRates != null) {
				mBitrateRange = mBitrateRange.intersect(bitRates);
			}
		}

		private void parseFromInfo(MediaFormat info) {
			int maxInputChannels = MAX_INPUT_CHANNEL_COUNT;
			Range<Integer>[] channels = new Range[] {Range.create(1, maxInputChannels)};
			Range<Integer> bitRates = POSITIVE_INTEGERS;

			if (info.containsKey("sample-rate-ranges")) {
				String[] rateStrings = info.getString("sample-rate-ranges").split(",");
				Range<Integer>[] rateRanges = new Range[rateStrings.length];
				for (int i = 0; i < rateStrings.length; i++) {
					rateRanges[i] = Utils.parseIntRange(rateStrings[i], null);
				}
				limitSampleRates(rateRanges);
			}

			// we will prefer channel-ranges over max-channel-count
			if (info.containsKey("channel-ranges")) {
				String[] channelStrings = info.getString("channel-ranges").split(",");
				Range<Integer>[] channelRanges = new Range[channelStrings.length];
				for (int i = 0; i < channelStrings.length; i++) {
					channelRanges[i] = Utils.parseIntRange(channelStrings[i], null);
				}
				channels = channelRanges;
			} else if (info.containsKey("channel-range")) {
				Range<Integer> oneRange = Utils.parseIntRange(info.getString("channel-range"),
				                                              null);
				channels = new Range[] {oneRange};
			} else if (info.containsKey("max-channel-count")) {
				maxInputChannels = Utils.parseIntSafely(
				    info.getString("max-channel-count"), maxInputChannels);
				if (maxInputChannels == 0) {
					channels = new Range[] {Range.create(0, 0)};
				} else {
					channels = new Range[] {Range.create(1, maxInputChannels)};
				}
			} else if ((mParent.mError & ERROR_UNSUPPORTED) != 0) {
				maxInputChannels = 0;
				channels = new Range[] {Range.create(0, 0)};
			}

			if (info.containsKey("bitrate-range")) {
				bitRates = bitRates.intersect(
				    Utils.parseIntRange(info.getString("bitrate-range"), bitRates));
			}

			applyLimits(channels, bitRates);
		}

		public boolean supportsFormat(MediaFormat format) {
			Map<String, Object> map = format.getMap();
			Integer sampleRate = (Integer)map.get(MediaFormat.KEY_SAMPLE_RATE);
			Integer channels = (Integer)map.get(MediaFormat.KEY_CHANNEL_COUNT);

			if (!supports(sampleRate, channels)) {
				return false;
			}

			if (!CodecCapabilities.supportsBitrate(mBitrateRange, format)) {
				return false;
			}

			// nothing to do for:
			// KEY_CHANNEL_MASK: codecs don't get this
			// KEY_IS_ADTS:      required feature for all AAC decoders
			return true;
		}
	}
}
