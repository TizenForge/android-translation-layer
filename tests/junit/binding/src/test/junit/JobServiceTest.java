package test.junit;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.test.InstrumentationTestCase;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class JobServiceTest extends InstrumentationTestCase {
	private static final LinkedBlockingQueue<String> greetings = new LinkedBlockingQueue<>();

	private static String greeting(Context context) {
		Resources resources = context.getResources();
		int id = resources.getIdentifier("greeting", "string", context.getPackageName());
		return context.getString(id) + " " + resources.getConfiguration().getLocales().get(0).getLanguage();
	}

	public static class TestJob extends JobService {
		@Override
		public boolean onStartJob(JobParameters parameters) {
			greetings.add(parameters.getJobId() + " " + greeting(this));
			return false;
		}

		@Override
		public boolean onStopJob(JobParameters parameters) {
			return false;
		}
	}

	private void setLocale(Locale locale) {
		final Resources resources = getInstrumentation().getTargetContext().getApplicationContext().getResources();
		final Configuration configuration = new Configuration(resources.getConfiguration());
		configuration.setLocale(locale);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				resources.updateConfiguration(configuration, null);
			}
		});
	}

	public void testJobHasTheConfigurationOfTheApplication() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		setLocale(Locale.GERMAN);
		try {
			assertEquals("hallo de", greeting(context.getApplicationContext()));
			JobScheduler scheduler = (JobScheduler)context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
			JobInfo job = new JobInfo.Builder(7, new ComponentName(context, TestJob.class)).setOverrideDeadline(0).build();
			assertEquals(JobScheduler.RESULT_SUCCESS, scheduler.schedule(job));
			assertEquals("7 hallo de", greetings.poll(20, TimeUnit.SECONDS));
		} finally {
			setLocale(Locale.US);
		}
	}
}
