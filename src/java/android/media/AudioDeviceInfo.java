package android.media;

public class AudioDeviceInfo {
	public static final int TYPE_UNKNOWN = 0;
	public static final int TYPE_BUILTIN_EARPIECE = 1;
	public static final int TYPE_BUILTIN_SPEAKER = 2;
	public static final int TYPE_WIRED_HEADSET = 3;
	public static final int TYPE_WIRED_HEADPHONES = 4;
	public static final int TYPE_LINE_ANALOG = 5;
	public static final int TYPE_LINE_DIGITAL = 6;
	public static final int TYPE_BLUETOOTH_SCO = 7;
	public static final int TYPE_BLUETOOTH_A2DP = 8;
	public static final int TYPE_HDMI = 9;
	public static final int TYPE_HDMI_ARC = 10;
	public static final int TYPE_USB_DEVICE = 11;
	public static final int TYPE_USB_ACCESSORY = 12;
	public static final int TYPE_DOCK = 13;
	public static final int TYPE_FM = 14;
	public static final int TYPE_BUILTIN_MIC = 15;
	public static final int TYPE_FM_TUNER = 16;
	public static final int TYPE_TV_TUNER = 17;
	public static final int TYPE_TELEPHONY = 18;
	public static final int TYPE_AUX_LINE = 19;
	public static final int TYPE_IP = 20;
	public static final int TYPE_BUS = 21;
	public static final int TYPE_USB_HEADSET = 22;
	public static final int TYPE_HEARING_AID = 23;
	public static final int TYPE_BUILTIN_SPEAKER_SAFE = 24;
	public static final int TYPE_REMOTE_SUBMIX = 25;
	public static final int TYPE_BLE_HEADSET = 26;
	public static final int TYPE_BLE_SPEAKER = 27;
	public static final int TYPE_ECHO_REFERENCE = 28;
	public static final int TYPE_HDMI_EARC = 29;

	private final int id;
	private final int type;
	private final boolean sink;
	private final int[] channelMasks;
	private final int[] channelCounts;
	private final int[] encodings;

	AudioDeviceInfo(int id, int type, boolean sink, int[] channelMasks, int[] channelCounts, int[] encodings) {
		this.id = id;
		this.type = type;
		this.sink = sink;
		this.channelMasks = channelMasks;
		this.channelCounts = channelCounts;
		this.encodings = encodings;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o)
			return true;
		if (o == null || getClass() != o.getClass())
			return false;
		return id == ((AudioDeviceInfo)o).id;
	}

	@Override
	public int hashCode() {
		return id;
	}

	public int getId() {
		return id;
	}

	public CharSequence getProductName() {
		return android.os.Build.MODEL != null ? android.os.Build.MODEL : "";
	}

	public String getAddress() {
		return "";
	}

	public boolean isSource() {
		return !sink;
	}

	public boolean isSink() {
		return sink;
	}

	public int[] getSampleRates() {
		return new int[0];
	}

	public int[] getChannelMasks() {
		return channelMasks.clone();
	}

	public int[] getChannelIndexMasks() {
		return new int[0];
	}

	public int[] getChannelCounts() {
		return channelCounts.clone();
	}

	public int getSpeakerLayoutChannelMask() {
		return type == TYPE_BUILTIN_SPEAKER ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_INVALID;
	}

	public int[] getEncodings() {
		return encodings.clone();
	}

	public java.util.List<AudioProfile> getAudioProfiles() {
		java.util.List<AudioProfile> profiles = new java.util.ArrayList<AudioProfile>();
		for (int encoding : encodings)
			profiles.add(new AudioProfile(encoding, new int[0], channelMasks.clone(), new int[0], AudioProfile.AUDIO_ENCAPSULATION_TYPE_NONE));
		return profiles;
	}

	public java.util.List<AudioDescriptor> getAudioDescriptors() {
		return new java.util.ArrayList<AudioDescriptor>();
	}

	public int[] getEncapsulationModes() {
		return new int[0];
	}

	public int[] getEncapsulationMetadataTypes() {
		return new int[0];
	}

	public int getType() {
		return type;
	}

	static boolean isValidAudioDeviceTypeOut(int type) {
		switch (type) {
			case TYPE_BUILTIN_EARPIECE:
			case TYPE_BUILTIN_SPEAKER:
			case TYPE_WIRED_HEADSET:
			case TYPE_WIRED_HEADPHONES:
			case TYPE_BLUETOOTH_SCO:
			case TYPE_BLUETOOTH_A2DP:
			case TYPE_HDMI:
			case TYPE_DOCK:
			case TYPE_USB_ACCESSORY:
			case TYPE_USB_DEVICE:
			case TYPE_USB_HEADSET:
			case TYPE_TELEPHONY:
			case TYPE_LINE_ANALOG:
			case TYPE_HDMI_ARC:
			case TYPE_HDMI_EARC:
			case TYPE_LINE_DIGITAL:
			case TYPE_FM:
			case TYPE_AUX_LINE:
			case TYPE_IP:
			case TYPE_BUS:
			case TYPE_HEARING_AID:
			case TYPE_BUILTIN_SPEAKER_SAFE:
			case TYPE_BLE_HEADSET:
			case TYPE_BLE_SPEAKER:
				return true;
			default:
				return false;
		}
	}

	static boolean isValidAudioDeviceTypeIn(int type) {
		switch (type) {
			case TYPE_BUILTIN_MIC:
			case TYPE_BLUETOOTH_SCO:
			case TYPE_BLUETOOTH_A2DP:
			case TYPE_WIRED_HEADSET:
			case TYPE_HDMI:
			case TYPE_TELEPHONY:
			case TYPE_DOCK:
			case TYPE_USB_ACCESSORY:
			case TYPE_USB_DEVICE:
			case TYPE_USB_HEADSET:
			case TYPE_FM_TUNER:
			case TYPE_TV_TUNER:
			case TYPE_LINE_ANALOG:
			case TYPE_LINE_DIGITAL:
			case TYPE_IP:
			case TYPE_BUS:
			case TYPE_REMOTE_SUBMIX:
			case TYPE_BLE_HEADSET:
			case TYPE_HDMI_ARC:
			case TYPE_HDMI_EARC:
			case TYPE_ECHO_REFERENCE:
				return true;
			default:
				return false;
		}
	}

	/** @hide */
	public static void enforceValidAudioDeviceTypeOut(int type) {
		if (!isValidAudioDeviceTypeOut(type))
			throw new IllegalArgumentException("Illegal output device type " + type);
	}

	/** @hide */
	public static void enforceValidAudioDeviceTypeIn(int type) {
		if (!isValidAudioDeviceTypeIn(type))
			throw new IllegalArgumentException("Illegal input device type " + type);
	}

	/** @hide */
	public int getInternalType() {
		return convertDeviceTypeToInternalDevice(type);
	}

	// The type and the bit of AudioSystem for each output device.
	private static final int[] OUTPUT_DEVICES = {
		TYPE_BUILTIN_EARPIECE, 0x1,
		TYPE_BUILTIN_SPEAKER, 0x2,
		TYPE_WIRED_HEADSET, 0x4,
		TYPE_WIRED_HEADPHONES, 0x8,
		TYPE_LINE_ANALOG, 0x20000,
		TYPE_LINE_DIGITAL, 0x80000,
		TYPE_BLUETOOTH_SCO, 0x10,
		TYPE_BLUETOOTH_A2DP, 0x80,
		TYPE_HDMI, 0x400,
		TYPE_HDMI_ARC, 0x40000,
		TYPE_HDMI_EARC, 0x40001,
		TYPE_USB_DEVICE, 0x4000,
		TYPE_USB_HEADSET, 0x4000000,
		TYPE_USB_ACCESSORY, 0x2000,
		TYPE_DOCK, 0x800,
		TYPE_FM, 0x100000,
		TYPE_TELEPHONY, 0x10000,
		TYPE_AUX_LINE, 0x200000,
		TYPE_IP, 0x800000,
		TYPE_BUS, 0x1000000,
		TYPE_HEARING_AID, 0x8000000,
		TYPE_BUILTIN_SPEAKER_SAFE, 0x400000,
		TYPE_REMOTE_SUBMIX, 0x8000,
		TYPE_BLE_HEADSET, 0x20000000,
		TYPE_BLE_SPEAKER, 0x20000001,
	};

	/** @hide */
	public static int convertDeviceTypeToInternalDevice(int deviceType) {
		for (int i = 0; i < OUTPUT_DEVICES.length; i += 2) {
			if (OUTPUT_DEVICES[i] == deviceType)
				return OUTPUT_DEVICES[i + 1];
		}
		return 0;
	}

	/** @hide */
	public static int convertInternalDeviceToDeviceType(int internalDevice) {
		for (int i = 0; i < OUTPUT_DEVICES.length; i += 2) {
			if (OUTPUT_DEVICES[i + 1] == internalDevice)
				return OUTPUT_DEVICES[i];
		}
		return TYPE_UNKNOWN;
	}
}
