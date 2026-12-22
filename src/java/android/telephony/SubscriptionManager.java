package android.telephony;

public class SubscriptionManager {

	public static final int INVALID_SIM_SLOT_INDEX = -1;
	public static final int INVALID_SUBSCRIPTION_ID = -1;
	public static final int DEFAULT_SUBSCRIPTION_ID = Integer.MAX_VALUE;
	public static final String EXTRA_SUBSCRIPTION_INDEX = "android.telephony.extra.SUBSCRIPTION_INDEX";

	public static int getDefaultSmsSubscriptionId() {
		return INVALID_SUBSCRIPTION_ID;
	}

	public static int getSlotIndex(int subscriptionId) {
		return INVALID_SIM_SLOT_INDEX;
	}
}
