package android.hardware.gnss.V2_1;

// Android 12 generates this class from the HIDL files of the GNSS hardware. GnssMeasurement needs only these flags.
public final class IGnssMeasurementCallback {
	private IGnssMeasurementCallback() {}

	public static final class GnssMeasurementFlags {
		public static final int HAS_SNR = 1 << 0;
		public static final int HAS_CARRIER_FREQUENCY = 1 << 9;
		public static final int HAS_CARRIER_CYCLES = 1 << 10;
		public static final int HAS_CARRIER_PHASE = 1 << 11;
		public static final int HAS_CARRIER_PHASE_UNCERTAINTY = 1 << 12;
		public static final int HAS_AUTOMATIC_GAIN_CONTROL = 1 << 13;
		public static final int HAS_FULL_ISB = 1 << 16;
		public static final int HAS_FULL_ISB_UNCERTAINTY = 1 << 17;
		public static final int HAS_SATELLITE_ISB = 1 << 18;
		public static final int HAS_SATELLITE_ISB_UNCERTAINTY = 1 << 19;

		private GnssMeasurementFlags() {}
	}
}
