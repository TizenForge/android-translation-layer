package android.media;

public final class AudioProfile {
	public static final int AUDIO_ENCAPSULATION_TYPE_NONE = 0;
	public static final int AUDIO_ENCAPSULATION_TYPE_IEC61937 = 1;

	private final int format;
	private final int[] samplingRates;
	private final int[] channelMasks;
	private final int[] channelIndexMasks;
	private final int encapsulationType;

	AudioProfile(int format, int[] samplingRates, int[] channelMasks, int[] channelIndexMasks, int encapsulationType) {
		this.format = format;
		this.samplingRates = samplingRates;
		this.channelMasks = channelMasks;
		this.channelIndexMasks = channelIndexMasks;
		this.encapsulationType = encapsulationType;
	}

	public int getFormat() {
		return format;
	}

	public int[] getChannelMasks() {
		return channelMasks;
	}

	public int[] getChannelIndexMasks() {
		return channelIndexMasks;
	}

	public int[] getSampleRates() {
		return samplingRates;
	}

	public int getEncapsulationType() {
		return encapsulationType;
	}
}
