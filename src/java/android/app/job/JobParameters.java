package android.app.job;

import android.net.Uri;
import android.os.Parcelable;
import android.os.PersistableBundle;

public class JobParameters implements Parcelable {
	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(android.os.Parcel dest, int flags) {}


	public static final Creator<JobParameters> CREATOR = null;

	JobInfo jobInfo;

	JobParameters(JobInfo jobInfo) {
		this.jobInfo = jobInfo;
	}

	public int getJobId() {
		return jobInfo.getId();
	}

	public PersistableBundle getExtras() {
		return jobInfo.getExtras();
	}

	public Uri[] getTriggeredContentUris() {
		return new Uri[0];
	}

	public String[] getTriggeredContentAuthorities() {
		return new String[0];
	}

	public JobWorkItem dequeueWork() {
		return JobScheduler.dequeueWork(jobInfo);
	}

	public void completeWork(JobWorkItem work) {
		if (!JobScheduler.completeWork(jobInfo, work))
			throw new IllegalArgumentException("Given work is not active: " + work);
	}

	public static final int STOP_REASON_UNDEFINED = 0;

	public android.net.Network getNetwork() {
		return JobScheduler.network(jobInfo);
	}

	public int getStopReason() {
		return STOP_REASON_UNDEFINED;
	}
}
