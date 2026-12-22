package android.media;

import java.util.ArrayList;

/** The VolumeHandler of frameworks/av: it combines the volumes of the shapers of one player. */
final class VolumeHandler {
	private static final int INVALID_OPERATION = -38;
	private static final int BAD_VALUE = -22;
	private static final int SYSTEM_SHAPERS = 16, USER_SHAPERS = 16;
	private static final long TICK_MS = 10;

	private static final int REVERSE = 1 << VolumeShaperOperationFlag.REVERSE;
	private static final int TERMINATE = 1 << VolumeShaperOperationFlag.TERMINATE;
	private static final int JOIN = 1 << VolumeShaperOperationFlag.JOIN;
	private static final int DELAY = 1 << VolumeShaperOperationFlag.DELAY;
	private static final int CREATE_IF_NECESSARY = 1 << VolumeShaperOperationFlag.CREATE_IF_NECESSARY;

	private final class Shaper {
		final int id;
		final VolumeShaper.Configuration configuration;
		final boolean clockTime;
		final double perUnit;
		int flags;
		boolean started;
		double offset;
		float delayX, lastX, lastVolume;

		Shaper(int id, VolumeShaper.Configuration configuration) {
			this.id = id;
			this.configuration = configuration;
			clockTime = (configuration.getOptionFlags() & VolumeShaper.Configuration.OPTION_FLAG_CLOCK_TIME) != 0;
			perUnit = 1000. / (configuration.getDuration() * (clockTime ? 1e6 : player.shaperRate()));
			lastVolume = volumeAt(0);
		}

		double now() {
			return clockTime ? System.nanoTime() / 1000. : player.shaperFrames();
		}

		boolean reverse() {
			return (flags & REVERSE) != 0;
		}

		void moveTo(double time) {
			offset = now() - time / perUnit;
		}

		/** Sets lastVolume and gives true while the curve continues. */
		boolean update() {
			if ((flags & DELAY) != 0) {
				lastVolume = volumeAt(delayX);
				return false;
			}
			if (!started) {
				moveTo(reverse() ? 1 - delayX : delayX);
				started = true;
			}
			double x = (now() - offset) * perUnit;
			boolean active = x <= 1;
			x = Math.max(0, Math.min(x, 1));
			lastX = (float)(reverse() ? 1 - x : x);
			lastVolume = volumeAt(lastX);
			return active;
		}

		VolumeShaper.State state() {
			return started ? new VolumeShaper.State(lastVolume, lastX) : new VolumeShaper.State(volumeAt(delayX), delayX);
		}

		void operate(int newFlags, float x) {
			if (started && reverse() != ((newFlags & REVERSE) != 0))
				moveTo(Math.max(0, 1 - (now() - offset) * perUnit));
			if (!Float.isNaN(x)) {
				if (started)
					moveTo((newFlags & REVERSE) != 0 ? 1 - x : x);
				else
					delayX = x;
			}
			flags = newFlags;
		}

		float volumeAt(float x) {
			float volume = interpolate(configuration.getInterpolatorType(), configuration.getTimes(), configuration.getVolumes(), x);
			if ((configuration.getOptionFlags() & VolumeShaper.Configuration.OPTION_FLAG_VOLUME_IN_DBFS) != 0)
				volume = (float)Math.pow(10, volume / 10);
			return Math.max(0.f, Math.min(volume, 1.f));
		}
	}

	private final PlayerBase player;
	private final ArrayList<Shaper> shapers = new ArrayList<>();
	private int lastId = SYSTEM_SHAPERS;
	private boolean ticking;

	VolumeHandler(PlayerBase player) {
		this.player = player;
	}

	static float interpolate(int type, float[] times, float[] values, float x) {
		int last = times.length - 1, high = 0;
		while (high <= last && times[high] < x)
			high++;
		if (high > last)
			return values[last];
		if (high == 0)
			return values[0];
		int low = high - 1;
		float interval = times[high] - times[low], t = (x - times[low]) / interval;
		if (type == VolumeShaper.Configuration.INTERPOLATOR_TYPE_STEP)
			return times[high] == x ? values[high] : values[low];
		if (type == VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
			return values[low] + (values[high] - values[low]) * t;
		float slope = slope(times, values, low, high);
		float m0, m1;
		if (type == VolumeShaper.Configuration.INTERPOLATOR_TYPE_CUBIC_MONOTONIC) {
			float before = low > 0 ? slope(times, values, low - 1, low) : 0;
			float after = high < last ? slope(times, values, high, high + 1) : 0;
			m0 = constrain(constrain((before + slope) / 2, 3 * slope), 3 * before);
			m1 = constrain(constrain((after + slope) / 2, 3 * slope), 3 * after);
		} else {
			m0 = low > 0 ? slope(times, values, low - 1, high) : 0;
			m1 = high < last ? slope(times, values, low, high + 1) : 0;
		}
		m0 *= interval;
		m1 *= interval;
		float dy = values[high] - values[low];
		return values[low] + m0 * t + (3 * dy - 2 * m0 - m1 + (m0 + m1 - 2 * dy) * t) * t * t;
	}

	private static float slope(float[] times, float[] values, int from, int to) {
		return (values[to] - values[from]) / (times[to] - times[from]);
	}

	private static float constrain(float slope, float limit) {
		return limit > 0 ? Math.max(Math.min(slope, limit), 0) : Math.min(Math.max(slope, limit), 0);
	}

	private Shaper find(int id) {
		for (Shaper shaper : shapers)
			if (shaper.id == id)
				return shaper;
		return null;
	}

	private int newId() {
		do {
			lastId = lastId == Integer.MAX_VALUE ? SYSTEM_SHAPERS : lastId + 1;
		} while (find(lastId) != null);
		return lastId;
	}

	private int userShapers() {
		int count = 0;
		for (Shaper shaper : shapers)
			if (shaper.id >= SYSTEM_SHAPERS)
				count++;
		return count;
	}

	/** Gives the id of the shaper, or a negative status. */
	synchronized int apply(VolumeShaper.Configuration configuration, VolumeShaper.Operation operation) {
		VolumeShaperOperation op = operation.toParcelable();
		boolean scale = configuration.getType() == VolumeShaper.Configuration.TYPE_SCALE;
		int id = configuration.getId();
		if (scale && id == -1)
			id = newId();
		if (id < 0)
			return BAD_VALUE;
		if (scale) {
			Shaper old = op.replaceId >= 0 ? find(op.replaceId) : null;
			if (old != null) {
				if ((op.flags & JOIN) != 0)
					configuration = join(configuration, old.state().getVolume());
				shapers.remove(old);
			}
			old = find(id);
			if (old == null || (op.flags & CREATE_IF_NECESSARY) == 0) {
				shapers.remove(old);
				if (id >= SYSTEM_SHAPERS && userShapers() >= USER_SHAPERS)
					return INVALID_OPERATION;
				shapers.add(new Shaper(id, configuration));
			}
		}
		Shaper shaper = find(id);
		if (shaper == null)
			return INVALID_OPERATION;
		if ((op.flags & TERMINATE) != 0)
			shapers.remove(shaper);
		else
			shaper.operate(op.flags, op.xOffset);
		start();
		return id;
	}

	// The native code scales with the linear volume also for a curve in dBFS, and it limits the result.
	private static VolumeShaper.Configuration join(VolumeShaper.Configuration configuration, float volume) {
		boolean log = (configuration.getOptionFlags() & VolumeShaper.Configuration.OPTION_FLAG_VOLUME_IN_DBFS) != 0;
		return new VolumeShaper.Configuration.Builder(configuration).scaleToStartVolume(log ? Math.min(volume, 0) : volume).build();
	}

	synchronized VolumeShaper.State state(int id) {
		Shaper shaper = find(id);
		return shaper == null ? null : shaper.state();
	}

	// AudioFlinger starts a shaper at the first mix of a player that plays, and it applies the volume at each mix.
	synchronized void start() {
		if (update() && !ticking) {
			ticking = true;
			Thread thread = new Thread("VolumeShaper") {
				@Override
				public void run() {
					tick();
				}
			};
			thread.setDaemon(true);
			thread.start();
		}
	}

	private boolean update() {
		if (!player.shaperPlaying())
			return false;
		boolean active = false;
		float volume = 1;
		for (Shaper shaper : shapers) {
			active |= shaper.update();
			volume *= shaper.lastVolume;
		}
		player.setShaperVolume(volume);
		return active;
	}

	private void tick() {
		for (;;) {
			android.os.SystemClock.sleep(TICK_MS);
			synchronized (this) {
				if (!update()) {
					ticking = false;
					return;
				}
			}
		}
	}
}
