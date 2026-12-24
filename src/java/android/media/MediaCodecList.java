package android.media;

import java.util.UUID;

public class MediaCodecList {
	public static final int REGULAR_CODECS = 0;
	public static final int ALL_CODECS = 1;

	public MediaCodecList(int kind) {}

	static native String[] native_getCodecLimits(String name);
	static native int native_getHdrSupport();
	private static native boolean native_hasSoftwareCodecs();
	private static native boolean native_hasAv1();

	// The formats that the player of the TV does not have, and that ATL decodes on the CPU.
	private static final String[][] SOFTWARE = {
		{"dts", "audio/vnd.dts"},
		{"dts.hd", "audio/vnd.dts.hd"},
		{"truehd", "audio/true-hd"},
		{"flac", "audio/flac"},
		{"alac", "audio/alac"},
		{"vorbis", "audio/vorbis"},
	};

	private static String[][] software() {
		return native_hasSoftwareCodecs() ? SOFTWARE : new String[0][];
	}

	static boolean isSoftware(String name) {
		for (String[] codec : SOFTWARE)
			if (codec[0].equals(name))
				return true;
		return false;
	}

	static String softwareName(String mime) {
		for (String[] codec : software())
			if (codec[1].equals(mime))
				return codec[0];
		return null;
	}

	private static final UUID WIDEVINE = new UUID(0xedef8ba979d64aceL, 0xa3c827dcd51d21edL);
	private static final int CLEAR_CODECS = 9;
	private static final int AV1 = 6;

	private static boolean sSecure;

	private static synchronized boolean hasSecureDecoders() {
		// A service that did not answer can answer later, so only the good answer stays.
		if (!sSecure)
			sSecure = MediaDrm.isCryptoSchemeSupported(WIDEVINE);
		return sSecure;
	}

	public static int getCodecCount() {
		return CLEAR_CODECS + software().length + (hasSecureDecoders() ? 2 : 0) - (native_hasAv1() ? 0 : 1);
	}

	public static MediaCodecInfo getCodecInfoAt(int index) {
		// Without an AV1 decoder, the codecs after it move up by one number.
		if (index >= AV1 && !native_hasAv1())
			index++;
		String[][] software = software();
		if (index >= CLEAR_CODECS && index < CLEAR_CODECS + software.length)
			return new MediaCodecInfo(software[index - CLEAR_CODECS][0], software[index - CLEAR_CODECS][1]);
		// The numbers of the secure codecs follow the ones of the software codecs.
		switch (index < CLEAR_CODECS ? index : index - software.length) {
			case 0:
				return new MediaCodecInfo("aac", "audio/mp4a-latm");
			case 1:
				return new MediaCodecInfo("h264", "video/avc");
			case 2:
				return new MediaCodecInfo("hevc", "video/hevc");
			case 3:
				return new MediaCodecInfo("ac3", "audio/ac3");
			case 4:
				return new MediaCodecInfo("eac3", "audio/eac3");
			case 5:
				return new MediaCodecInfo("vp9", "video/x-vnd.on2.vp9");
			case AV1:
				return new MediaCodecInfo("av1", "video/av01");
			case 7:
				return new MediaCodecInfo("opus", "audio/opus");
			case 8:
				return new MediaCodecInfo("mp3", "audio/mpeg");
			case CLEAR_CODECS:
				return new MediaCodecInfo("h264" + MediaCodecInfo.SECURE_SUFFIX, "video/avc");
			case CLEAR_CODECS + 1:
				return new MediaCodecInfo("hevc" + MediaCodecInfo.SECURE_SUFFIX, "video/hevc");
			default:
				return null;
		}
	}

	public MediaCodecInfo[] getCodecInfos() {
		MediaCodecInfo[] infos = new MediaCodecInfo[getCodecCount()];
		for (int i = 0; i < infos.length; i++)
			infos[i] = getCodecInfoAt(i);
		return infos;
	}

	public String findDecoderForFormat(MediaFormat format) {
		return findCodecForFormat(false, format);
	}

	public String findEncoderForFormat(MediaFormat format) {
		return findCodecForFormat(true, format);
	}

	/* Copyright (C) 2012 The Android Open Source Project */
	private String findCodecForFormat(boolean encoder, MediaFormat format) {
		String mime = format.getString(MediaFormat.KEY_MIME);
		for (MediaCodecInfo info : getCodecInfos()) {
			if (info.isEncoder() != encoder)
				continue;
			try {
				MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(mime);
				if (caps != null && caps.isFormatSupported(format))
					return info.getName();
			} catch (IllegalArgumentException e) {
				// The codec does not support the type.
			}
		}
		return null;
	}
}
