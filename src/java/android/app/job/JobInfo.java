package android.app.job;

import static android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET;
import static android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED;
import static android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING;
import static android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN;
import static android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED;
import static android.net.NetworkCapabilities.TRANSPORT_CELLULAR;

import android.content.ClipData;
import android.content.ComponentName;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.BaseBundle;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.util.Log;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;

public class JobInfo implements Parcelable {
	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(android.os.Parcel dest, int flags) {}

	private static String TAG = "JobInfo";

	public static final int NETWORK_TYPE_NONE = 0;
	public static final int NETWORK_TYPE_ANY = 1;
	public static final int NETWORK_TYPE_UNMETERED = 2;
	public static final int NETWORK_TYPE_NOT_ROAMING = 3;
	public static final int NETWORK_TYPE_CELLULAR = 4;
	@Deprecated
	public static final int NETWORK_TYPE_METERED = NETWORK_TYPE_CELLULAR;

	public static final int NETWORK_BYTES_UNKNOWN = -1;

	public static final long DEFAULT_INITIAL_BACKOFF_MILLIS = 30000L;
	public static final long MAX_BACKOFF_DELAY_MILLIS = 5 * 60 * 60 * 1000;

	public static final int BACKOFF_POLICY_LINEAR = 0;
	public static final int BACKOFF_POLICY_EXPONENTIAL = 1;

	private static final long MIN_PERIOD_MILLIS = 15 * 60 * 1000L;
	private static final long MIN_FLEX_MILLIS = 5 * 60 * 1000L;
	public static final long MIN_BACKOFF_MILLIS = 10 * 1000L;

	public static final long getMinPeriodMillis() {
		return MIN_PERIOD_MILLIS;
	}

	public static final long getMinFlexMillis() {
		return MIN_FLEX_MILLIS;
	}

	public static final long getMinBackoffMillis() {
		return MIN_BACKOFF_MILLIS;
	}

	public static final int DEFAULT_BACKOFF_POLICY = BACKOFF_POLICY_EXPONENTIAL;

	public static final int PRIORITY_DEFAULT = 0;
	public static final int PRIORITY_SYNC_EXPEDITED = 10;
	public static final int PRIORITY_SYNC_INITIALIZATION = 20;
	public static final int PRIORITY_BOUND_FOREGROUND_SERVICE = 30;
	public static final int PRIORITY_FOREGROUND_APP = PRIORITY_BOUND_FOREGROUND_SERVICE;
	public static final int PRIORITY_FOREGROUND_SERVICE = 35;
	public static final int PRIORITY_TOP_APP = 40;
	public static final int PRIORITY_ADJ_OFTEN_RUNNING = -40;
	public static final int PRIORITY_ADJ_ALWAYS_RUNNING = -80;

	public static final int FLAG_WILL_BE_FOREGROUND = 1 << 0;
	public static final int FLAG_IMPORTANT_WHILE_FOREGROUND = 1 << 1;
	public static final int FLAG_PREFETCH = 1 << 2;
	public static final int FLAG_EXEMPT_FROM_APP_STANDBY = 1 << 3;
	public static final int FLAG_EXPEDITED = 1 << 4;

	public static final int CONSTRAINT_FLAG_CHARGING = 1 << 0;
	public static final int CONSTRAINT_FLAG_BATTERY_NOT_LOW = 1 << 1;
	public static final int CONSTRAINT_FLAG_DEVICE_IDLE = 1 << 2;
	public static final int CONSTRAINT_FLAG_STORAGE_NOT_LOW = 1 << 3;

	private final int jobId;
	private final PersistableBundle extras;
	private final Bundle transientExtras;
	private final ClipData clipData;
	private final int clipGrantFlags;
	private final ComponentName service;
	private final int constraintFlags;
	private final TriggerContentUri[] triggerContentUris;
	private final long triggerContentUpdateDelay;
	private final long triggerContentMaxDelay;
	private final boolean hasEarlyConstraint;
	private final boolean hasLateConstraint;
	private final NetworkRequest networkRequest;
	private final long networkDownloadBytes;
	private final long networkUploadBytes;
	private final long minLatencyMillis;
	private final long maxExecutionDelayMillis;
	private final boolean isPeriodic;
	private final boolean isPersisted;
	private final long intervalMillis;
	private final long flexMillis;
	private final long initialBackoffMillis;
	private final int backoffPolicy;
	private final int priority;
	private final int flags;

	boolean running;
	int failures;
	final ArrayList<JobWorkItem> pendingWork = new ArrayList<>();
	final ArrayList<JobWorkItem> executingWork = new ArrayList<>();
	int nextWorkId;
	boolean dequeued;
	String namespace;

	public int getId() {
		return jobId;
	}

	public PersistableBundle getExtras() {
		return extras;
	}

	public Bundle getTransientExtras() {
		return transientExtras;
	}

	public ClipData getClipData() {
		return clipData;
	}

	public int getClipGrantFlags() {
		return clipGrantFlags;
	}

	public ComponentName getService() {
		return service;
	}

	public int getPriority() {
		return priority;
	}

	public int getFlags() {
		return flags;
	}

	public boolean isExemptedFromAppStandby() {
		return ((flags & FLAG_EXEMPT_FROM_APP_STANDBY) != 0) && !isPeriodic();
	}

	public boolean isRequireCharging() {
		return (constraintFlags & CONSTRAINT_FLAG_CHARGING) != 0;
	}

	public boolean isRequireBatteryNotLow() {
		return (constraintFlags & CONSTRAINT_FLAG_BATTERY_NOT_LOW) != 0;
	}

	public boolean isRequireDeviceIdle() {
		return (constraintFlags & CONSTRAINT_FLAG_DEVICE_IDLE) != 0;
	}

	public boolean isRequireStorageNotLow() {
		return (constraintFlags & CONSTRAINT_FLAG_STORAGE_NOT_LOW) != 0;
	}

	public int getConstraintFlags() {
		return constraintFlags;
	}

	public TriggerContentUri[] getTriggerContentUris() {
		return triggerContentUris;
	}

	public long getTriggerContentUpdateDelay() {
		return triggerContentUpdateDelay;
	}

	public long getTriggerContentMaxDelay() {
		return triggerContentMaxDelay;
	}

	@Deprecated
	public int getNetworkType() {
		if (networkRequest == null) {
			return NETWORK_TYPE_NONE;
		} else if (networkRequest.hasCapability(NET_CAPABILITY_NOT_METERED)) {
			return NETWORK_TYPE_UNMETERED;
		} else if (networkRequest.hasCapability(NET_CAPABILITY_NOT_ROAMING)) {
			return NETWORK_TYPE_NOT_ROAMING;
		} else if (networkRequest.hasTransport(TRANSPORT_CELLULAR)) {
			return NETWORK_TYPE_CELLULAR;
		} else {
			return NETWORK_TYPE_ANY;
		}
	}

	public NetworkRequest getRequiredNetwork() {
		return networkRequest;
	}

	public long getEstimatedNetworkDownloadBytes() {
		return networkDownloadBytes;
	}

	public long getEstimatedNetworkUploadBytes() {
		return networkUploadBytes;
	}

	public long getMinLatencyMillis() {
		return minLatencyMillis;
	}

	public long getMaxExecutionDelayMillis() {
		return maxExecutionDelayMillis;
	}

	public boolean isPeriodic() {
		return isPeriodic;
	}

	public boolean isPersisted() {
		return isPersisted;
	}

	public long getIntervalMillis() {
		return intervalMillis;
	}

	public long getFlexMillis() {
		return flexMillis;
	}

	public long getInitialBackoffMillis() {
		return initialBackoffMillis;
	}

	public int getBackoffPolicy() {
		return backoffPolicy;
	}

	public boolean isExpedited() {
		return (flags & FLAG_EXPEDITED) != 0;
	}

	@Deprecated
	public boolean isImportantWhileForeground() {
		return (flags & FLAG_IMPORTANT_WHILE_FOREGROUND) != 0;
	}

	public boolean isPrefetch() {
		return (flags & FLAG_PREFETCH) != 0;
	}

	public boolean hasEarlyConstraint() {
		return hasEarlyConstraint;
	}

	public boolean hasLateConstraint() {
		return hasLateConstraint;
	}

	@Override
	public boolean equals(Object o) {
		if (!(o instanceof JobInfo)) {
			return false;
		}
		JobInfo j = (JobInfo)o;
		if (jobId != j.jobId) {
			return false;
		}
		if (!BaseBundle.kindofEquals(extras, j.extras)) {
			return false;
		}
		if (!BaseBundle.kindofEquals(transientExtras, j.transientExtras)) {
			return false;
		}
		if (clipData != j.clipData) {
			return false;
		}
		if (clipGrantFlags != j.clipGrantFlags) {
			return false;
		}
		if (!Objects.equals(service, j.service)) {
			return false;
		}
		if (constraintFlags != j.constraintFlags) {
			return false;
		}
		if (!Arrays.equals(triggerContentUris, j.triggerContentUris)) {
			return false;
		}
		if (triggerContentUpdateDelay != j.triggerContentUpdateDelay) {
			return false;
		}
		if (triggerContentMaxDelay != j.triggerContentMaxDelay) {
			return false;
		}
		if (hasEarlyConstraint != j.hasEarlyConstraint) {
			return false;
		}
		if (hasLateConstraint != j.hasLateConstraint) {
			return false;
		}
		if (!Objects.equals(networkRequest, j.networkRequest)) {
			return false;
		}
		if (networkDownloadBytes != j.networkDownloadBytes) {
			return false;
		}
		if (networkUploadBytes != j.networkUploadBytes) {
			return false;
		}
		if (minLatencyMillis != j.minLatencyMillis) {
			return false;
		}
		if (maxExecutionDelayMillis != j.maxExecutionDelayMillis) {
			return false;
		}
		if (isPeriodic != j.isPeriodic) {
			return false;
		}
		if (isPersisted != j.isPersisted) {
			return false;
		}
		if (intervalMillis != j.intervalMillis) {
			return false;
		}
		if (flexMillis != j.flexMillis) {
			return false;
		}
		if (initialBackoffMillis != j.initialBackoffMillis) {
			return false;
		}
		if (backoffPolicy != j.backoffPolicy) {
			return false;
		}
		if (priority != j.priority) {
			return false;
		}
		if (flags != j.flags) {
			return false;
		}
		return true;
	}

	@Override
	public int hashCode() {
		int hashCode = jobId;
		if (extras != null) {
			hashCode = 31 * hashCode + extras.hashCode();
		}
		if (transientExtras != null) {
			hashCode = 31 * hashCode + transientExtras.hashCode();
		}
		if (clipData != null) {
			hashCode = 31 * hashCode + clipData.hashCode();
		}
		hashCode = 31 * hashCode + clipGrantFlags;
		if (service != null) {
			hashCode = 31 * hashCode + service.hashCode();
		}
		hashCode = 31 * hashCode + constraintFlags;
		if (triggerContentUris != null) {
			hashCode = 31 * hashCode + Arrays.hashCode(triggerContentUris);
		}
		hashCode = 31 * hashCode + Long.hashCode(triggerContentUpdateDelay);
		hashCode = 31 * hashCode + Long.hashCode(triggerContentMaxDelay);
		hashCode = 31 * hashCode + Boolean.hashCode(hasEarlyConstraint);
		hashCode = 31 * hashCode + Boolean.hashCode(hasLateConstraint);
		if (networkRequest != null) {
			hashCode = 31 * hashCode + networkRequest.hashCode();
		}
		hashCode = 31 * hashCode + Long.hashCode(networkDownloadBytes);
		hashCode = 31 * hashCode + Long.hashCode(networkUploadBytes);
		hashCode = 31 * hashCode + Long.hashCode(minLatencyMillis);
		hashCode = 31 * hashCode + Long.hashCode(maxExecutionDelayMillis);
		hashCode = 31 * hashCode + Boolean.hashCode(isPeriodic);
		hashCode = 31 * hashCode + Boolean.hashCode(isPersisted);
		hashCode = 31 * hashCode + Long.hashCode(intervalMillis);
		hashCode = 31 * hashCode + Long.hashCode(flexMillis);
		hashCode = 31 * hashCode + Long.hashCode(initialBackoffMillis);
		hashCode = 31 * hashCode + backoffPolicy;
		hashCode = 31 * hashCode + priority;
		hashCode = 31 * hashCode + flags;
		return hashCode;
	}

	private JobInfo(JobInfo.Builder b) {
		jobId = b.mJobId;
		extras = b.mExtras.deepCopy();
		transientExtras = b.mTransientExtras.deepCopy();
		clipData = b.mClipData;
		clipGrantFlags = b.mClipGrantFlags;
		service = b.mJobService;
		constraintFlags = b.mConstraintFlags;
		triggerContentUris = b.mTriggerContentUris != null
		                         ? b.mTriggerContentUris.toArray(new TriggerContentUri[b.mTriggerContentUris.size()])
		                         : null;
		triggerContentUpdateDelay = b.mTriggerContentUpdateDelay;
		triggerContentMaxDelay = b.mTriggerContentMaxDelay;
		networkRequest = b.mNetworkRequest;
		networkDownloadBytes = b.mNetworkDownloadBytes;
		networkUploadBytes = b.mNetworkUploadBytes;
		minLatencyMillis = b.mMinLatencyMillis;
		maxExecutionDelayMillis = b.mMaxExecutionDelayMillis;
		isPeriodic = b.mIsPeriodic;
		isPersisted = b.mIsPersisted;
		intervalMillis = b.mIntervalMillis;
		flexMillis = b.mFlexMillis;
		initialBackoffMillis = b.mInitialBackoffMillis;
		backoffPolicy = b.mBackoffPolicy;
		hasEarlyConstraint = b.mHasEarlyConstraint;
		hasLateConstraint = b.mHasLateConstraint;
		priority = b.mPriority;
		flags = b.mFlags;
	}

	@Override
	public String toString() {
		return "(job:" + jobId + "/" + service.flattenToShortString() + ")";
	}

	public static final class TriggerContentUri implements Parcelable {
	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(android.os.Parcel dest, int flags) {}

		private final Uri mUri;
		private final int mFlags;

		public static final int FLAG_NOTIFY_FOR_DESCENDANTS = 1 << 0;

		public TriggerContentUri(Uri uri, int flags) {
			mUri = Objects.requireNonNull(uri);
			mFlags = flags;
		}

		public Uri getUri() {
			return mUri;
		}

		public int getFlags() {
			return mFlags;
		}

		@Override
		public boolean equals(Object o) {
			if (!(o instanceof TriggerContentUri)) {
				return false;
			}
			TriggerContentUri t = (TriggerContentUri)o;
			return Objects.equals(t.mUri, mUri) && t.mFlags == mFlags;
		}

		@Override
		public int hashCode() {
			return (mUri == null ? 0 : mUri.hashCode()) ^ mFlags;
		}
	}

	public static final class Builder {
		private final int mJobId;
		private final ComponentName mJobService;
		private PersistableBundle mExtras = PersistableBundle.EMPTY;
		private Bundle mTransientExtras = Bundle.EMPTY;
		private ClipData mClipData;
		private int mClipGrantFlags;
		private int mPriority = PRIORITY_DEFAULT;
		private int mFlags;
		private int mConstraintFlags;
		private NetworkRequest mNetworkRequest;
		private long mNetworkDownloadBytes = NETWORK_BYTES_UNKNOWN;
		private long mNetworkUploadBytes = NETWORK_BYTES_UNKNOWN;
		private ArrayList<TriggerContentUri> mTriggerContentUris;
		private long mTriggerContentUpdateDelay = -1;
		private long mTriggerContentMaxDelay = -1;
		private boolean mIsPersisted;
		private long mMinLatencyMillis;
		private long mMaxExecutionDelayMillis;
		private boolean mIsPeriodic;
		private boolean mHasEarlyConstraint;
		private boolean mHasLateConstraint;
		private long mIntervalMillis;
		private long mFlexMillis;
		private long mInitialBackoffMillis = DEFAULT_INITIAL_BACKOFF_MILLIS;
		private int mBackoffPolicy = DEFAULT_BACKOFF_POLICY;
		private boolean mBackoffPolicySet = false;

		public Builder(int jobId, ComponentName jobService) {
			mJobService = jobService;
			mJobId = jobId;
		}

		public Builder(JobInfo job) {
			mJobId = job.getId();
			mJobService = job.getService();
			mExtras = job.getExtras();
			mTransientExtras = job.getTransientExtras();
			mClipData = job.getClipData();
			mClipGrantFlags = job.getClipGrantFlags();
			mPriority = job.getPriority();
			mFlags = job.getFlags();
			mConstraintFlags = job.getConstraintFlags();
			mNetworkRequest = job.getRequiredNetwork();
			mNetworkDownloadBytes = job.getEstimatedNetworkDownloadBytes();
			mNetworkUploadBytes = job.getEstimatedNetworkUploadBytes();
			mTriggerContentUris = job.getTriggerContentUris() != null
			                          ? new ArrayList<>(Arrays.asList(job.getTriggerContentUris()))
			                          : null;
			mTriggerContentUpdateDelay = job.getTriggerContentUpdateDelay();
			mTriggerContentMaxDelay = job.getTriggerContentMaxDelay();
			mIsPersisted = job.isPersisted();
			mMinLatencyMillis = job.getMinLatencyMillis();
			mMaxExecutionDelayMillis = job.getMaxExecutionDelayMillis();
			mIsPeriodic = job.isPeriodic();
			mHasEarlyConstraint = job.hasEarlyConstraint();
			mHasLateConstraint = job.hasLateConstraint();
			mIntervalMillis = job.getIntervalMillis();
			mFlexMillis = job.getFlexMillis();
			mInitialBackoffMillis = job.getInitialBackoffMillis();
			mBackoffPolicy = job.getBackoffPolicy();
		}

		public Builder setPriority(int priority) {
			mPriority = priority;
			return this;
		}

		public Builder setFlags(int flags) {
			mFlags = flags;
			return this;
		}

		public Builder setExtras(PersistableBundle extras) {
			mExtras = extras;
			return this;
		}

		public Builder setTransientExtras(Bundle extras) {
			mTransientExtras = extras;
			return this;
		}

		public Builder setClipData(ClipData clip, int grantFlags) {
			mClipData = clip;
			mClipGrantFlags = grantFlags;
			return this;
		}

		public Builder setRequiredNetworkType(int networkType) {
			if (networkType == NETWORK_TYPE_NONE) {
				return setRequiredNetwork(null);
			} else {
				final NetworkRequest.Builder builder = new NetworkRequest.Builder();
				builder.addCapability(NET_CAPABILITY_INTERNET);
				builder.addCapability(NET_CAPABILITY_VALIDATED);
				builder.removeCapability(NET_CAPABILITY_NOT_VPN);
				if (networkType == NETWORK_TYPE_ANY) {
				} else if (networkType == NETWORK_TYPE_UNMETERED) {
					builder.addCapability(NET_CAPABILITY_NOT_METERED);
				} else if (networkType == NETWORK_TYPE_NOT_ROAMING) {
					builder.addCapability(NET_CAPABILITY_NOT_ROAMING);
				} else if (networkType == NETWORK_TYPE_CELLULAR) {
					builder.addTransportType(TRANSPORT_CELLULAR);
				}
				return setRequiredNetwork(builder.build());
			}
		}

		public Builder setRequiredNetwork(NetworkRequest networkRequest) {
			mNetworkRequest = networkRequest;
			return this;
		}

		public Builder setEstimatedNetworkBytes(long downloadBytes, long uploadBytes) {
			mNetworkDownloadBytes = downloadBytes;
			mNetworkUploadBytes = uploadBytes;
			return this;
		}

		public Builder setRequiresCharging(boolean requiresCharging) {
			mConstraintFlags = (mConstraintFlags & ~CONSTRAINT_FLAG_CHARGING) | (requiresCharging ? CONSTRAINT_FLAG_CHARGING : 0);
			return this;
		}

		public Builder setRequiresBatteryNotLow(boolean batteryNotLow) {
			mConstraintFlags = (mConstraintFlags & ~CONSTRAINT_FLAG_BATTERY_NOT_LOW) | (batteryNotLow ? CONSTRAINT_FLAG_BATTERY_NOT_LOW : 0);
			return this;
		}

		public Builder setRequiresDeviceIdle(boolean requiresDeviceIdle) {
			mConstraintFlags = (mConstraintFlags & ~CONSTRAINT_FLAG_DEVICE_IDLE) | (requiresDeviceIdle ? CONSTRAINT_FLAG_DEVICE_IDLE : 0);
			return this;
		}

		public Builder setRequiresStorageNotLow(boolean storageNotLow) {
			mConstraintFlags = (mConstraintFlags & ~CONSTRAINT_FLAG_STORAGE_NOT_LOW) | (storageNotLow ? CONSTRAINT_FLAG_STORAGE_NOT_LOW : 0);
			return this;
		}

		public Builder addTriggerContentUri(TriggerContentUri uri) {
			if (mTriggerContentUris == null) {
				mTriggerContentUris = new ArrayList<>();
			}
			mTriggerContentUris.add(uri);
			return this;
		}

		public Builder setTriggerContentUpdateDelay(long durationMs) {
			mTriggerContentUpdateDelay = durationMs;
			return this;
		}

		public Builder setTriggerContentMaxDelay(long durationMs) {
			mTriggerContentMaxDelay = durationMs;
			return this;
		}

		public Builder setPeriodic(long intervalMillis) {
			return setPeriodic(intervalMillis, intervalMillis);
		}

		public Builder setPeriodic(long intervalMillis, long flexMillis) {
			final long minPeriod = getMinPeriodMillis();
			if (intervalMillis < minPeriod) {
				Log.w(TAG, "Requested interval " + intervalMillis + "ms for job " + mJobId + " is too small; raising to " + minPeriod + "ms");
				intervalMillis = minPeriod;
			}
			final long percentClamp = 5 * intervalMillis / 100;
			final long minFlex = Math.max(percentClamp, getMinFlexMillis());
			if (flexMillis < minFlex) {
				Log.w(TAG, "Requested flex " + flexMillis + "ms for job " + mJobId + " is too small; raising to " + minFlex + "ms");
				flexMillis = minFlex;
			}
			mIsPeriodic = true;
			mIntervalMillis = intervalMillis;
			mFlexMillis = flexMillis;
			mHasEarlyConstraint = mHasLateConstraint = true;
			return this;
		}

		public Builder setMinimumLatency(long minLatencyMillis) {
			mMinLatencyMillis = minLatencyMillis;
			mHasEarlyConstraint = true;
			return this;
		}

		public Builder setOverrideDeadline(long maxExecutionDelayMillis) {
			mMaxExecutionDelayMillis = maxExecutionDelayMillis;
			mHasLateConstraint = true;
			return this;
		}

		public Builder setBackoffCriteria(long initialBackoffMillis, int backoffPolicy) {
			final long minBackoff = getMinBackoffMillis();
			if (initialBackoffMillis < minBackoff) {
				Log.w(TAG, "Requested backoff " + initialBackoffMillis + "ms for job " + mJobId + " is too small; raising to " + minBackoff + "ms");
				initialBackoffMillis = minBackoff;
			}
			mBackoffPolicySet = true;
			mInitialBackoffMillis = initialBackoffMillis;
			mBackoffPolicy = backoffPolicy;
			return this;
		}

		public Builder setExpedited(boolean expedited) {
			if (expedited) {
				mFlags |= FLAG_EXPEDITED;
			} else {
				mFlags &= (~FLAG_EXPEDITED);
			}
			return this;
		}

		@Deprecated
		public Builder setImportantWhileForeground(boolean importantWhileForeground) {
			if (importantWhileForeground) {
				mFlags |= FLAG_IMPORTANT_WHILE_FOREGROUND;
			} else {
				mFlags &= (~FLAG_IMPORTANT_WHILE_FOREGROUND);
			}
			return this;
		}

		public Builder setPrefetch(boolean prefetch) {
			if (prefetch) {
				mFlags |= FLAG_PREFETCH;
			} else {
				mFlags &= (~FLAG_PREFETCH);
			}
			return this;
		}

		public Builder setPersisted(boolean isPersisted) {
			mIsPersisted = isPersisted;
			return this;
		}

		public JobInfo build() {
			if (mBackoffPolicySet && (mConstraintFlags & CONSTRAINT_FLAG_DEVICE_IDLE) != 0) {
				throw new IllegalArgumentException("An idle mode job will not respect any"
				                                   + " back-off policy, so calling setBackoffCriteria with"
				                                   + " setRequiresDeviceIdle is an error.");
			}
			JobInfo jobInfo = new JobInfo(this);
			jobInfo.enforceValidity();
			return jobInfo;
		}

		public String summarize() {
			final String service = (mJobService != null) ? mJobService.flattenToShortString() : "null";
			return "JobInfo.Builder{job:" + mJobId + "/" + service + "}";
		}
	}

	public void enforceValidity() {
		if ((networkDownloadBytes > 0 || networkUploadBytes > 0) && networkRequest == null) {
			throw new IllegalArgumentException("Can't provide estimated network usage without requiring a network");
		}
		if (isPeriodic) {
			if (maxExecutionDelayMillis != 0L) {
				throw new IllegalArgumentException("Can't call setOverrideDeadline() on a periodic job.");
			}
			if (minLatencyMillis != 0L) {
				throw new IllegalArgumentException("Can't call setMinimumLatency() on a periodic job");
			}
			if (triggerContentUris != null) {
				throw new IllegalArgumentException("Can't call addTriggerContentUri() on a periodic job");
			}
		}
		if (isPersisted) {
			if (triggerContentUris != null) {
				throw new IllegalArgumentException("Can't call addTriggerContentUri() on a persisted job");
			}
			if (!transientExtras.isEmpty()) {
				throw new IllegalArgumentException("Can't call setTransientExtras() on a persisted job");
			}
			if (clipData != null) {
				throw new IllegalArgumentException("Can't call setClipData() on a persisted job");
			}
		}
		if ((flags & FLAG_IMPORTANT_WHILE_FOREGROUND) != 0 && hasEarlyConstraint) {
			throw new IllegalArgumentException("An important while foreground job cannot have a time delay");
		}
		if ((flags & FLAG_EXPEDITED) != 0) {
			if (hasEarlyConstraint) {
				throw new IllegalArgumentException("An expedited job cannot have a time delay");
			}
			if (hasLateConstraint) {
				throw new IllegalArgumentException("An expedited job cannot have a deadline");
			}
			if (isPeriodic) {
				throw new IllegalArgumentException("An expedited job cannot be periodic");
			}
			if ((constraintFlags & ~CONSTRAINT_FLAG_STORAGE_NOT_LOW) != 0 || (flags & ~(FLAG_EXPEDITED | FLAG_EXEMPT_FROM_APP_STANDBY)) != 0) {
				throw new IllegalArgumentException("An expedited job can only have network and storage-not-low constraints");
			}
			if (triggerContentUris != null && triggerContentUris.length > 0) {
				throw new IllegalArgumentException("Can't call addTriggerContentUri() on an expedited job");
			}
		}
	}
}
