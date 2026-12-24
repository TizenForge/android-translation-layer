package android.media;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public class MediaCodecList {
	public static final int REGULAR_CODECS = 0;
	public static final int ALL_CODECS = 1;

	public MediaCodecList(int kind) {}

	static native String[] native_getCodecLimits(String name);
	static native int native_getHdrSupport();
	private static native boolean native_hasSoftwareCodec(String name);
	private static native boolean native_hasAv1();
	private static native boolean native_hasPlayer();

	// The formats that the player of the TV does not have, and that ATL decodes on the CPU.
	private static final String[][] SOFTWARE = {
		{"dts", "audio/vnd.dts"},
		{"dts.hd", "audio/vnd.dts.hd"},
		{"truehd", "audio/true-hd"},
		{"flac", "audio/flac"},
		{"alac", "audio/alac"},
		{"vorbis", "audio/vorbis"},
	};

	private static final class Software {
		static final String[][] FOUND = Arrays.stream(SOFTWARE).filter(codec -> native_hasSoftwareCodec(codec[0])).toArray(String[][]::new);
	}

	private static String[][] software() {
		return Software.FOUND;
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
	private static boolean sSecure;

	private static synchronized boolean hasSecureDecoders() {
		// A service that did not answer can answer later, so only the good answer stays.
		if (!sSecure)
			sSecure = MediaDrm.isCryptoSchemeSupported(WIDEVINE);
		return sSecure;
	}

	private static final String[][] CODECS = {
		{"aac", "audio/mp4a-latm"},
		{"h264", "video/avc"},
		{"hevc", "video/hevc"},
		{"ac3", "audio/ac3"},
		{"eac3", "audio/eac3"},
		{"vp9", "video/x-vnd.on2.vp9"},
		{"av1", "video/av01"},
		{"opus", "audio/opus"},
		{"mp3", "audio/mpeg"},
	};
	private static final String[][] SECURE = {
		{"h264" + MediaCodecInfo.SECURE_SUFFIX, "video/avc"},
		{"hevc" + MediaCodecInfo.SECURE_SUFFIX, "video/hevc"},
	};

	private static List<String[]> codecs() {
		List<String[]> codecs = new ArrayList<>();
		// The software decoders also give their sound to the player.
		if (!native_hasPlayer())
			return codecs;
		for (String[] codec : CODECS)
			if (!codec[0].equals("av1") || native_hasAv1())
				codecs.add(codec);
		codecs.addAll(Arrays.asList(software()));
		if (hasSecureDecoders())
			codecs.addAll(Arrays.asList(SECURE));
		return codecs;
	}

	public static int getCodecCount() {
		return codecs().size();
	}

	public static MediaCodecInfo getCodecInfoAt(int index) {
		List<String[]> codecs = codecs();
		if (index < 0 || index >= codecs.size())
			return null;
		return new MediaCodecInfo(codecs.get(index)[0], codecs.get(index)[1]);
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
