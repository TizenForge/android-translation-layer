package test.junit;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.app.job.JobWorkItem;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;
import android.test.InstrumentationTestCase;

public class JobSchedulerTest extends InstrumentationTestCase {
	private static final int RUNS = 1;
	private static final int ENDS = 2;
	private static final int RETRIES = 3;
	private static final int WORKS = 4;

	private static final StringBuffer events = new StringBuffer();

	public static class TestJob extends JobService {
		@Override
		public boolean onStartJob(JobParameters params) {
			events.append("start").append(params.getExtras().getString("k", "")).append(';');
			if (params.getJobId() == RETRIES)
				jobFinished(params, true);
			return params.getJobId() != ENDS;
		}

		@Override
		public boolean onStopJob(JobParameters params) {
			events.append("stop;");
			return false;
		}
	}

	public static class WorkJob extends JobService {
		@Override
		public boolean onStartJob(JobParameters params) {
			events.append("start;");
			JobWorkItem item;
			while ((item = params.dequeueWork()) != null) {
				events.append(item.getIntent().getStringExtra("k")).append(item.getDeliveryCount()).append(';');
				params.completeWork(item);
				try {
					params.completeWork(item);
					events.append("completed twice;");
				} catch (IllegalArgumentException expected) {
				}
			}
			return true;
		}

		@Override
		public boolean onStopJob(JobParameters params) {
			return false;
		}
	}

	private Context context;
	private JobScheduler scheduler;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		scheduler = (JobScheduler)context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
		scheduler.cancelAll();
		events.setLength(0);
	}

	@Override
	protected void tearDown() throws Exception {
		scheduler.cancelAll();
		super.tearDown();
	}

	private void schedule(int id, String extra) {
		PersistableBundle extras = new PersistableBundle();
		extras.putString("k", extra);
		JobInfo job = new JobInfo.Builder(id, new ComponentName(context, TestJob.class)).setMinimumLatency(10).setOverrideDeadline(200).setExtras(extras).build();
		assertEquals(JobScheduler.RESULT_SUCCESS, scheduler.schedule(job));
	}

	private void awaitEvents(final String expected) {
		new Condition() {
			@Override
			boolean met() {
				return events.toString().equals(expected);
			}
		}.await();
	}

	private void awaitPending(final int id, final boolean pending) {
		new Condition() {
			@Override
			boolean met() {
				return (scheduler.getPendingJob(id) != null) == pending;
			}
		}.await();
	}

	public void testJobInfoHasEmptyExtras() {
		JobInfo job = new JobInfo.Builder(7, new ComponentName(context, TestJob.class)).setOverrideDeadline(0).build();
		assertTrue(job.getExtras().isEmpty());
	}

	public void testCancelStopsARunningJob() {
		schedule(RUNS, "");
		awaitEvents("start;");
		scheduler.cancel(RUNS);
		awaitEvents("start;stop;");
	}

	public void testFinishedJobIsNotPendingAndCanBeScheduledAgain() {
		schedule(ENDS, "1");
		awaitEvents("start1;");
		awaitPending(ENDS, false);
		schedule(ENDS, "2");
		awaitEvents("start1;start2;");
	}

	public void testJobThatWantsARetryWaitsForTheBackoff() {
		schedule(RETRIES, "");
		awaitEvents("start;");
		awaitPending(RETRIES, true);
		assertEquals("start;", events.toString());
	}

	private void enqueue(String... works) {
		JobInfo job = new JobInfo.Builder(WORKS, new ComponentName(context, WorkJob.class)).setOverrideDeadline(0).build();
		for (String work : works)
			assertEquals(JobScheduler.RESULT_SUCCESS, scheduler.enqueue(job, new JobWorkItem(new Intent().putExtra("k", work))));
	}

	public void testWorkItemsAreDeliveredOnce() {
		enqueue("a");
		awaitEvents("start;a1;");
		awaitPending(WORKS, false);
		enqueue("b");
		awaitEvents("start;a1;start;b1;");
		awaitPending(WORKS, false);
	}
}
