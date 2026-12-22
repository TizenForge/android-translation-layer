package android.app.job;

import android.app.Service;
import android.os.Binder;
import android.os.IBinder;

public abstract class JobServiceEngine {
	static final class EngineBinder extends Binder {
		final JobServiceEngine engine;

		EngineBinder(JobServiceEngine engine) {
			this.engine = engine;
		}
	}

	private final IBinder binder = new EngineBinder(this);

	public JobServiceEngine(Service service) {
	}

	public final IBinder getBinder() {
		return binder;
	}

	public abstract boolean onStartJob(JobParameters params);

	public abstract boolean onStopJob(JobParameters params);

	public void jobFinished(JobParameters params, boolean needsReschedule) {
		if (params == null)
			throw new NullPointerException("params");
		JobScheduler.finished(params.jobInfo, needsReschedule);
	}
}
