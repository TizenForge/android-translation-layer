package test.junit;

import android.app.Service;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobServiceEngine;
import android.app.job.JobWorkItem;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;

public class JobServiceEngineTest extends InstrumentationTestCase {
	private static final int ID = 41;
	private static final StringBuffer events = new StringBuffer();

	public static class EngineService extends Service {
		private JobServiceEngine engine;

		@Override
		public void onCreate() {
			super.onCreate();
			engine = new JobServiceEngine(this) {
				@Override
				public boolean onStartJob(JobParameters params) {
					events.append("start;");
					JobWorkItem item;
					while ((item = params.dequeueWork()) != null) {
						events.append(item.getIntent().getStringExtra("k")).append(';');
						params.completeWork(item);
					}
					return false;
				}

				@Override
				public boolean onStopJob(JobParameters params) {
					events.append("stop;");
					return false;
				}
			};
		}

		@Override
		public IBinder onBind(Intent intent) {
			return engine.getBinder();
		}
	}

	private static class Engine extends JobServiceEngine {
		Engine() {
			super(new Service() {
				@Override
				public Looper getMainLooper() {
					return Looper.getMainLooper();
				}

				@Override
				public IBinder onBind(Intent intent) {
					return null;
				}
			});
		}

		@Override
		public boolean onStartJob(JobParameters params) {
			return false;
		}

		@Override
		public boolean onStopJob(JobParameters params) {
			return false;
		}
	}

	private JobScheduler scheduler;

	@Override
	protected void setUp() throws Exception {
		scheduler = (JobScheduler)getInstrumentation().getTargetContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
		scheduler.cancel(ID);
		events.setLength(0);
	}

	@Override
	protected void tearDown() throws Exception {
		scheduler.cancel(ID);
	}

	private void await(String expected) {
		long end = SystemClock.uptimeMillis() + 10000;
		while (!events.toString().equals(expected) && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertEquals(expected, events.toString());
	}

	public void testBinder() {
		Engine engine = new Engine();
		assertNotNull(engine.getBinder());
		assertSame(engine.getBinder(), engine.getBinder());
	}

	public void testJobFinishedNeedsParams() {
		try {
			new Engine().jobFinished(null, false);
			fail();
		} catch (NullPointerException expected) {
		}
	}

	public void testEnqueuedWorkReachesEngine() {
		Context context = getInstrumentation().getTargetContext();
		JobInfo job = new JobInfo.Builder(ID, new ComponentName(context, EngineService.class)).setOverrideDeadline(0).build();
		assertEquals(JobScheduler.RESULT_SUCCESS, scheduler.enqueue(job, new JobWorkItem(new Intent().putExtra("k", "a"))));
		await("start;a;");
	}
}
