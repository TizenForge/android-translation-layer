package android.app.job;

import android.app.Service;
import android.util.Slog;

public abstract class JobService extends Service {
	private static final String TAG = "JobService";

	public abstract boolean onStartJob(JobParameters params);

	public abstract boolean onStopJob(JobParameters params);

	public void jobFinished(JobParameters params, boolean needsReschedule) {
		Slog.i(TAG, "jobFinished(" + params + ", " + needsReschedule + ") called");
		JobScheduler.finished(params.jobInfo, needsReschedule);
	}
}
