package android.app.job;

import android.app.Service;
import android.atl.AtlLoadedApp;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Slog;
import java.util.*;

public class JobScheduler {
	private static final String TAG = "JobScheduler";

	public static final int RESULT_SUCCESS = 1;

	static Map<String, JobInfo> pendingJobs = new HashMap<>();
	private static Map<String, Object> runningServices = new HashMap<>();
	private static Context sContext;
	private static Handler sHandler;

	private final Context context;
	private final String namespace;

	public JobScheduler(Context context) {
		this(context, null);
	}

	private JobScheduler(Context context, String namespace) {
		this.context = context;
		this.namespace = namespace;
	}

	public JobScheduler forNamespace(String namespace) {
		if (namespace == null)
			throw new NullPointerException("namespace cannot be null");
		namespace = namespace.trim().intern();
		if (namespace.isEmpty())
			throw new IllegalArgumentException("namespace cannot be empty");
		return new JobScheduler(context, namespace);
	}

	public String getNamespace() {
		return namespace;
	}

	private static String key(String namespace, int id) {
		return namespace == null ? String.valueOf(id) : namespace + ":" + id;
	}

	private static String key(JobInfo job) {
		return key(job.namespace, job.getId());
	}

	/**
	 * Retrieve all jobs that have been scheduled by the calling application.
	 *
	 * @return a list of all of the app's scheduled jobs.  This includes jobs that are
	 *     currently started as well as those that are still waiting to run.
	 */
	public List<JobInfo> getAllPendingJobs() {
		List<JobInfo> jobs = new ArrayList<>();
		for (JobInfo job : pendingJobs.values())
			if (Objects.equals(job.namespace, namespace))
				jobs.add(job);
		return jobs;
	}

	public JobInfo getPendingJob(int id) {
		return pendingJobs.get(key(namespace, id));
	}

	public int enqueue(JobInfo job, JobWorkItem work) {
		synchronized (JobScheduler.class) {
			if (pendingJobs.get(key(namespace, job.getId())) == job) {
				addWork(job, work);
				return RESULT_SUCCESS;
			}
		}
		return schedule(job, work);
	}

	public int schedule(JobInfo job) {
		return schedule(job, null);
	}

	private int schedule(JobInfo job, JobWorkItem work) {
		Slog.i(TAG, "JobScheduler.schedule() called with job: " + job);
		if (sContext == null) {
			sContext = context;
			sHandler = new Handler(Looper.getMainLooper());
		}
		cancel(job.getId());
		job.namespace = namespace;
		job.failures = 0;
		synchronized (JobScheduler.class) {
			job.pendingWork.clear();
			job.executingWork.clear();
			if (work != null)
				addWork(job, work);
			pendingJobs.put(key(job), job);
		}
		start(job, job.getMinLatencyMillis());
		return RESULT_SUCCESS;
	}

	private static void addWork(JobInfo job, JobWorkItem work) {
		work.mWorkId = job.nextWorkId++;
		work.mDeliveryCount = 0;
		job.pendingWork.add(work);
	}

	static JobWorkItem dequeueWork(final JobInfo job) {
		synchronized (JobScheduler.class) {
			if (!job.running)
				return null;
			if (!job.pendingWork.isEmpty()) {
				JobWorkItem work = job.pendingWork.remove(0);
				job.dequeued = true;
				work.mDeliveryCount++;
				job.executingWork.add(work);
				return work;
			}
			if (!job.executingWork.isEmpty())
				return null;
		}
		sHandler.post(new Runnable() {
			@Override
			public void run() {
				finished(job, false);
			}
		});
		return null;
	}

	static boolean completeWork(JobInfo job, JobWorkItem work) {
		synchronized (JobScheduler.class) {
			return job.running && job.executingWork.remove(work);
		}
	}

	static void start(JobInfo job, long delay) {
		sHandler.postDelayed(new Runnable() {
			@Override
			public void run() {
				if (pendingJobs.get(key(job)) != job)
					return;
				if (job.getRequiredNetwork() != null && network(job) == null) {
					waitForNetwork(job);
					return;
				}
				Object service;
				try {
					service = service(job);
				} catch (ReflectiveOperationException e) {
					e.printStackTrace();
					return;
				}
				job.running = true;
				job.dequeued = false;
				JobParameters params = new JobParameters(job);
				boolean result = service instanceof JobService ? ((JobService)service).onStartJob(params) : ((JobServiceEngine)service).onStartJob(params);
				Slog.i(TAG, "onStartJob() returned " + result);
				if (!result && job.running)
					finished(job, false);
			}
		}, delay);
	}

	/* the active network when it meets the network constraint of the job, else null */
	static Network network(JobInfo job) {
		if (sContext == null || job.getRequiredNetwork() == null)
			return null;
		ConnectivityManager connectivity = sContext.getSystemService(ConnectivityManager.class);
		Network network = connectivity.getActiveNetwork();
		if (network == null || !job.getRequiredNetwork().canBeSatisfiedBy(connectivity.getNetworkCapabilities(network)))
			return null;
		return network;
	}

	// The job runs when a network that meets its constraint comes. The other constraints always hold on a TV.
	private static void waitForNetwork(final JobInfo job) {
		Slog.i(TAG, "job " + job.getId() + " waits for a network");
		final ConnectivityManager connectivity = sContext.getSystemService(ConnectivityManager.class);
		connectivity.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
			@Override
			public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
				if (!job.getRequiredNetwork().canBeSatisfiedBy(capabilities))
					return;
				connectivity.unregisterNetworkCallback(this);
				start(job, 0);
			}
		}, sHandler);
	}

	private static Object service(JobInfo job) throws ReflectiveOperationException {
		String className = job.getService().getClassName();
		Object running = runningServices.get(className);
		if (running == null) {
			AtlLoadedApp atlLoadedApp = android.app.ContextImpl.appOf(sContext);
			Service service = atlLoadedApp.loadClass(className).asSubclass(Service.class).getConstructor().newInstance();
			service.attachContext(atlLoadedApp.createContext(0));
			service.onCreate();
			if (service instanceof JobService) {
				running = service;
			} else {
				IBinder binder = service.onBind(new Intent().setComponent(job.getService()));
				if (!(binder instanceof JobServiceEngine.EngineBinder))
					throw new ClassCastException(className + " is not a JobService and has no JobServiceEngine");
				running = ((JobServiceEngine.EngineBinder)binder).engine;
			}
			runningServices.put(className, running);
		}
		return running;
	}

	static void finished(JobInfo job, boolean needsReschedule) {
		if (pendingJobs.get(key(job)) != job || !job.running)
			return;
		job.running = false;
		boolean hasWork;
		synchronized (JobScheduler.class) {
			job.pendingWork.addAll(0, job.executingWork);
			job.executingWork.clear();
			hasWork = job.dequeued && !job.pendingWork.isEmpty();
		}
		if (needsReschedule) {
			job.failures++;
			long delay = job.getBackoffPolicy() == JobInfo.BACKOFF_POLICY_LINEAR
			                 ? job.getInitialBackoffMillis() * job.failures
			                 : (long)Math.scalb((float)job.getInitialBackoffMillis(), job.failures - 1);
			start(job, Math.min(delay, JobInfo.MAX_BACKOFF_DELAY_MILLIS));
		} else if (job.isPeriodic()) {
			job.failures = 0;
			start(job, job.getIntervalMillis());
		} else if (hasWork) {
			start(job, 0);
		} else {
			pendingJobs.remove(key(job));
		}
	}

	public void cancel(int id) {
		stop(pendingJobs.remove(key(namespace, id)));
	}

	private static void stop(final JobInfo job) {
		if (job != null && job.running) {
			job.running = false;
			sHandler.post(new Runnable() {
				@Override
				public void run() {
					Object service = runningServices.get(job.getService().getClassName());
					if (service instanceof JobService)
						((JobService)service).onStopJob(new JobParameters(job));
					else if (service instanceof JobServiceEngine)
						((JobServiceEngine)service).onStopJob(new JobParameters(job));
				}
			});
		}
	}

	public void cancelAll() {
		for (JobInfo job : getAllPendingJobs())
			cancel(job.getId());
	}

	public void cancelInAllNamespaces() {
		for (String key : new ArrayList<>(pendingJobs.keySet()))
			stop(pendingJobs.remove(key));
	}
}
