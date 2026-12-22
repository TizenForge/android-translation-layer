package android.media;

public class AudioDescriptor {
	public static final int STANDARD_NONE = 0;
	public static final int STANDARD_EDID = 1;

	private final int standard;
	private final int encapsulationType;
	private final byte[] descriptor;

	AudioDescriptor(int standard, int encapsulationType, byte[] descriptor) {
		this.standard = standard;
		this.encapsulationType = encapsulationType;
		this.descriptor = descriptor;
	}

	public int getStandard() {
		return standard;
	}

	public byte[] getDescriptor() {
		return descriptor;
	}

	public int getEncapsulationType() {
		return encapsulationType;
	}
}
