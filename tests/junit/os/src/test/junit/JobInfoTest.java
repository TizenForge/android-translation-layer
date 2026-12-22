package test.junit;

import android.app.job.JobInfo;
import android.content.ComponentName;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.test.AndroidTestCase;

public class JobInfoTest extends AndroidTestCase {
	private static final String EXPEDITED = "An expedited job ";

	private JobInfo.Builder job(int id) {
		PersistableBundle extras = new PersistableBundle();
		extras.putString("spec", "s");
		return new JobInfo.Builder(id, new ComponentName(getContext(), "test.junit.Job")).setExtras(extras);
	}

	private static JobInfo.TriggerContentUri trigger() {
		return new JobInfo.TriggerContentUri(Uri.parse("content://conf/y"), 0);
	}

	private static void assertRefused(String message, JobInfo.Builder builder) {
		try {
			builder.build();
		} catch (IllegalArgumentException e) {
			assertEquals(message, e.getMessage());
			return;
		}
		fail(message);
	}

	public void testJobWithoutConstraints() {
		JobInfo job = job(6).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE).build();
		assertEquals(6, job.getId());
		assertEquals("test.junit.Job", job.getService().getClassName());
		assertEquals("(job:6/" + getContext().getPackageName() + "/test.junit.Job)", job.toString());
		assertEquals(1, job.getExtras().size());
		assertEquals(0, job.getTransientExtras().size());
		assertFalse(job.isRequireCharging() || job.isRequireDeviceIdle() || job.isRequireBatteryNotLow() || job.isRequireStorageNotLow());
		assertNull(job.getTriggerContentUris());
		assertEquals(-1, job.getTriggerContentUpdateDelay());
		assertEquals(-1, job.getTriggerContentMaxDelay());
		assertEquals(JobInfo.NETWORK_TYPE_NONE, job.getNetworkType());
		assertNull(job.getRequiredNetwork());
		assertEquals(-1, job.getEstimatedNetworkDownloadBytes());
		assertEquals(0, job.getMinLatencyMillis());
		assertEquals(0, job.getMaxExecutionDelayMillis());
		assertEquals(30000, job.getInitialBackoffMillis());
		assertEquals(JobInfo.BACKOFF_POLICY_EXPONENTIAL, job.getBackoffPolicy());
		assertFalse(job.isPeriodic() || job.isPersisted() || job.isExpedited() || job.isImportantWhileForeground() || job.isPrefetch());
	}

	public void testExpeditedJob() {
		JobInfo job = job(2).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setBackoffCriteria(5000, JobInfo.BACKOFF_POLICY_LINEAR).setRequiresStorageNotLow(true).setExpedited(true).build();
		assertTrue(job.isExpedited());
		assertTrue(job.isRequireStorageNotLow());
		assertFalse(job.isImportantWhileForeground());
		assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.getNetworkType());
		assertEquals(10000, job.getInitialBackoffMillis());
		assertEquals(JobInfo.BACKOFF_POLICY_LINEAR, job.getBackoffPolicy());
	}

	public void testJobWithDelayAndTrigger() {
		JobInfo.TriggerContentUri uri = new JobInfo.TriggerContentUri(Uri.parse("content://conf/x"), JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS);
		JobInfo job = job(3).setMinimumLatency(90000).addTriggerContentUri(uri).setTriggerContentUpdateDelay(100).setTriggerContentMaxDelay(2000).setPrefetch(true).build();
		assertEquals(90000, job.getMinLatencyMillis());
		assertEquals(1, job.getTriggerContentUris().length);
		assertEquals(Uri.parse("content://conf/x"), job.getTriggerContentUris()[0].getUri());
		assertEquals(1, job.getTriggerContentUris()[0].getFlags());
		assertEquals(100, job.getTriggerContentUpdateDelay());
		assertEquals(2000, job.getTriggerContentMaxDelay());
		assertTrue(job.isPrefetch());
	}

	public void testNetworkOfAJob() {
		JobInfo byRequest = job(4).setRequiredNetwork(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED).build()).build();
		assertEquals(JobInfo.NETWORK_TYPE_ANY, byRequest.getNetworkType());
		assertNotNull(byRequest.getRequiredNetwork());
		JobInfo cellular = job(5).setRequiredNetworkType(JobInfo.NETWORK_TYPE_CELLULAR).setEstimatedNetworkBytes(10, 20).build();
		assertEquals(JobInfo.NETWORK_TYPE_CELLULAR, cellular.getNetworkType());
		assertNotNull(cellular.getRequiredNetwork());
		assertEquals(10, cellular.getEstimatedNetworkDownloadBytes());
		assertEquals(20, cellular.getEstimatedNetworkUploadBytes());
		assertEquals(JobInfo.NETWORK_TYPE_NOT_ROAMING, job(6).setRequiredNetworkType(JobInfo.NETWORK_TYPE_NOT_ROAMING).build().getNetworkType());
	}

	public void testPeriodicJobHasAMinimumPeriod() {
		assertEquals(900000, JobInfo.getMinPeriodMillis());
		assertEquals(300000, JobInfo.getMinFlexMillis());
		JobInfo job = job(7).setPeriodic(1000).build();
		assertTrue(job.isPeriodic());
		assertEquals(900000, job.getIntervalMillis());
		assertEquals(300000, job.getFlexMillis());
		JobInfo flexible = job(8).setPeriodic(7200000, 1000).build();
		assertEquals(7200000, flexible.getIntervalMillis());
		assertEquals(360000, flexible.getFlexMillis());
	}

	public void testExpeditedJobRefusesConstraints() {
		assertRefused(EXPEDITED + "cannot have a time delay", job(1).setMinimumLatency(5).setExpedited(true));
		assertRefused(EXPEDITED + "cannot have a deadline", job(1).setOverrideDeadline(5).setExpedited(true));
		assertRefused(EXPEDITED + "can only have network and storage-not-low constraints", job(1).setRequiresCharging(true).setExpedited(true));
		assertRefused(EXPEDITED + "can only have network and storage-not-low constraints", job(1).setRequiresBatteryNotLow(true).setExpedited(true));
		assertRefused(EXPEDITED + "can only have network and storage-not-low constraints", job(1).setImportantWhileForeground(true).setExpedited(true));
		assertRefused(EXPEDITED + "cannot have a time delay", job(1).setPeriodic(1000).setExpedited(true));
		assertRefused("Can't call addTriggerContentUri() on an expedited job", job(1).addTriggerContentUri(trigger()).setExpedited(true));
	}

	public void testPeriodicJobRefusesDelaysAndTriggers() {
		assertRefused("Can't call setMinimumLatency() on a periodic job", job(1).setPeriodic(1000).setMinimumLatency(5));
		assertRefused("Can't call setOverrideDeadline() on a periodic job.", job(1).setPeriodic(1000).setOverrideDeadline(5));
		assertRefused("Can't call addTriggerContentUri() on a periodic job", job(1).setPeriodic(1000).addTriggerContentUri(trigger()));
	}

	public void testOtherRefusedJobs() {
		Bundle extras = new Bundle();
		extras.putInt("t", 1);
		assertRefused("An important while foreground job cannot have a time delay", job(1).setMinimumLatency(5).setImportantWhileForeground(true));
		assertRefused("An idle mode job will not respect any back-off policy, so calling setBackoffCriteria with setRequiresDeviceIdle is an error.", job(1).setRequiresDeviceIdle(true).setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_LINEAR));
		assertRefused("Can't provide estimated network usage without requiring a network", job(1).setEstimatedNetworkBytes(1, 1));
		assertRefused("Can't call addTriggerContentUri() on a persisted job", job(1).setPersisted(true).addTriggerContentUri(trigger()));
		assertRefused("Can't call setTransientExtras() on a persisted job", job(1).setPersisted(true).setTransientExtras(extras));
	}

	public void testTriggerNeedsAUri() {
		try {
			new JobInfo.TriggerContentUri(null, 0);
			fail();
		} catch (NullPointerException expected) {
		}
	}

	public void testEqualJobs() {
		assertEquals(job(30).setImportantWhileForeground(true).build(), job(30).setImportantWhileForeground(true).build());
		assertFalse(job(30).setExpedited(true).build().equals(job(30).build()));
		JobInfo.Builder builder = job(30);
		assertNotSame(builder.build().getExtras(), builder.build().getExtras());
	}
}
