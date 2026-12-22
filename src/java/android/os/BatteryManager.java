package android.os;

public class BatteryManager {
	public static final int BATTERY_STATUS_UNKNOWN = 1;
	public static final int BATTERY_STATUS_CHARGING = 2;
	public static final int BATTERY_STATUS_DISCHARGING = 3;
	public static final int BATTERY_STATUS_NOT_CHARGING = 4;
	public static final int BATTERY_STATUS_FULL = 5;

	public static final int BATTERY_PLUGGED_AC = 1;

	public static final int BATTERY_PROPERTY_CHARGE_COUNTER = 1;
	public static final int BATTERY_PROPERTY_CURRENT_NOW = 2;
	public static final int BATTERY_PROPERTY_CURRENT_AVERAGE = 3;
	public static final int BATTERY_PROPERTY_CAPACITY = 4;
	public static final int BATTERY_PROPERTY_ENERGY_COUNTER = 5;
	public static final int BATTERY_PROPERTY_STATUS = 6;

	public static final String EXTRA_PRESENT = "present";
	public static final String EXTRA_PLUGGED = "plugged";
	public static final String EXTRA_LEVEL = "level";
	public static final String EXTRA_SCALE = "scale";
	public static final String EXTRA_STATUS = "status";
	public static final String EXTRA_HEALTH = "health";

	// the same mains-powered TV that the sticky ACTION_BATTERY_CHANGED intent describes
	public int getIntProperty(int id) {
		switch (id) {
			case BATTERY_PROPERTY_CAPACITY:
				return 100;
			case BATTERY_PROPERTY_STATUS:
				return BATTERY_STATUS_UNKNOWN;
			default:
				return Integer.MIN_VALUE;
		}
	}

	public long getLongProperty(int id) {
		return Long.MIN_VALUE;
	}

	public boolean isCharging() {
		return true;
	}
}
