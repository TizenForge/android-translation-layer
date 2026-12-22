package android.app.job;

import android.content.Intent;

final public class JobWorkItem {
	final Intent mIntent;
	int mDeliveryCount;
	int mWorkId;

	public JobWorkItem(Intent intent) {
		mIntent = intent;
	}

	public Intent getIntent() {
		return mIntent;
	}

	public int getDeliveryCount() {
		return mDeliveryCount;
	}

	public String toString() {
		return "JobWorkItem{id=" + mWorkId + " intent=" + mIntent + " dcount=" + mDeliveryCount + "}";
	}
}
