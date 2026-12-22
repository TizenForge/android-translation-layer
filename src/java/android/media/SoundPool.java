package android.media;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.util.AndroidRuntimeException;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.concurrent.atomic.AtomicReference;

public class SoundPool {
	private static final int SAMPLE_LOADED = 1;
	private static final String TAG = "SoundPool";
	private static final int MAX_STREAMS = 32;
	private static final int NO_INIT = -19;
	private static final long LOADER_IDLE_MS = 1000;

	private static final int SOUND_LOADING = 0;
	private static final int SOUND_READY = 1;
	private static final int SOUND_ERROR = 2;

	private static final int STREAM_IDLE = 0;
	private static final int STREAM_PLAYING = 1;
	private static final int STREAM_PAUSED = 2;

	private final AtomicReference<EventHandler> mEventHandler = new AtomicReference<>(null);
	private long mNativeContext;
	private boolean mReleased;

	private final HashMap<Integer, Integer> mSounds = new HashMap<>();
	private int mNextSoundID;
	private final LoadQueue mLoadQueue = new LoadQueue();

	private final Stream[] mStreamPool;
	private final ArrayList<Stream> mAvailableStreams = new ArrayList<>();
	private final ArrayList<Stream> mActiveStreams = new ArrayList<>();
	private final Stream[] mStreamHash;
	private int mNextStreamID;

	private static final class Load {
		final int soundID;
		final FileDescriptor fd;
		final long offset;
		final long length;

		Load(int soundID, FileDescriptor fd, long offset, long length) {
			this.soundID = soundID;
			this.fd = fd;
			this.offset = offset;
			this.length = length;
		}
	}

	private static final class LoadQueue {
		final LinkedList<Load> loads = new LinkedList<>();
		Thread thread;
		boolean closed;
	}

	private static final class Loader implements Runnable {
		private final LoadQueue mQueue;
		private final WeakReference<SoundPool> mPool;

		Loader(LoadQueue queue, SoundPool pool) {
			mQueue = queue;
			mPool = new WeakReference<>(pool);
		}

		public void run() {
			while (true) {
				Load load;
				synchronized (mQueue) {
					long deadline = SystemClock.uptimeMillis() + LOADER_IDLE_MS;
					long wait;
					while (mQueue.loads.isEmpty() && !mQueue.closed && (wait = deadline - SystemClock.uptimeMillis()) > 0) {
						try {
							mQueue.wait(wait);
						} catch (InterruptedException e) {
							break;
						}
					}
					if (mQueue.loads.isEmpty() || mQueue.closed) {
						mQueue.thread = null;
						return;
					}
					load = mQueue.loads.removeFirst();
				}
				SoundPool pool = mPool.get();
				if (pool == null)
					closeFd(load.fd);
				else
					pool.doLoad(load);
			}
		}
	}

	private static final class Stream {
		Stream pair;
		int streamID;
		int soundID;
		int priority;
		int loop;
		float leftVolume;
		float rightVolume;
		float rate;
		int state = STREAM_IDLE;
		boolean autoPaused;
		int handle = -1;
	}

	public SoundPool(int maxStreams, int streamType, int srcQuality) {
		this(maxStreams, new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build());
	}

	private SoundPool(int maxStreams, AudioAttributes attributes) {
		if (maxStreams > MAX_STREAMS)
			maxStreams = MAX_STREAMS;
		else if (maxStreams < 1)
			maxStreams = 1;
		mStreamPool = new Stream[maxStreams * 2];
		for (int i = 0; i < mStreamPool.length; i++)
			mStreamPool[i] = new Stream();
		for (int i = 0; i < mStreamPool.length; i += 2) {
			mStreamPool[i].pair = mStreamPool[i + 1];
			mStreamPool[i + 1].pair = mStreamPool[i];
			mAvailableStreams.add(mStreamPool[i]);
		}
		mStreamHash = new Stream[Integer.highestOneBit(mStreamPool.length * 2 - 1) << 1];
		mNativeContext = nativeCreate();
	}

	public final void release() {
		long pool;
		synchronized (this) {
			if (mReleased)
				return;
			mReleased = true;
			for (Stream stream : mStreamPool)
				stopStream(stream);
			mSounds.clear();
			pool = mNativeContext;
		}
		Thread loader;
		synchronized (mLoadQueue) {
			mLoadQueue.closed = true;
			for (Load load : mLoadQueue.loads)
				closeFd(load.fd);
			mLoadQueue.loads.clear();
			mLoadQueue.notifyAll();
			loader = mLoadQueue.thread;
		}
		if (loader != null && loader != Thread.currentThread()) {
			try {
				loader.join();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		synchronized (this) {
			mNativeContext = 0;
		}
		nativeRelease(pool);
	}

	protected void finalize() {
		release();
	}

	public int load(String path, int priority) {
		int id = 0;
		try {
			File f = new File(path);
			ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
			if (fd != null) {
				id = _load(fd.getFileDescriptor(), 0, f.length(), priority);
				fd.close();
			}
		} catch (java.io.IOException e) {
			Log.e(TAG, "error loading " + path);
		}
		return id;
	}

	public int load(Context context, int resId, int priority) {
		AssetFileDescriptor afd = context.getResources().openRawResourceFd(resId);
		int id = 0;
		if (afd != null) {
			id = _load(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength(), priority);
			try {
				afd.close();
			} catch (java.io.IOException ex) {
			}
		}
		return id;
	}

	public int load(AssetFileDescriptor afd, int priority) {
		if (afd != null) {
			long len = afd.getLength();
			if (len < 0) {
				throw new AndroidRuntimeException("no length for fd");
			}
			return _load(afd.getFileDescriptor(), afd.getStartOffset(), len, priority);
		} else {
			return 0;
		}
	}

	public int load(FileDescriptor fd, long offset, long length, int priority) {
		return _load(fd, offset, length, priority);
	}

	public final synchronized boolean unload(int soundID) {
		if (mReleased)
			return false;
		if (mSounds.remove(soundID) == null)
			return false;
		nativeUnload(mNativeContext, soundID);
		return true;
	}

	public final int play(int soundID, float leftVolume, float rightVolume, int priority, int loop, float rate) {
		return _play(soundID, leftVolume, rightVolume, priority, loop, rate);
	}

	public final synchronized void pause(int streamID) {
		Stream stream = findStream(streamID);
		if (stream != null && stream.state == STREAM_PLAYING) {
			stream.state = STREAM_PAUSED;
			nativePause(mNativeContext, stream.handle);
		}
	}

	public final synchronized void resume(int streamID) {
		Stream stream = findStream(streamID);
		if (stream != null && stream.state == STREAM_PAUSED) {
			stream.state = STREAM_PLAYING;
			nativeResume(mNativeContext, stream.handle);
			stream.autoPaused = false;
		}
	}

	public final synchronized void autoPause() {
		if (mReleased)
			return;
		reapFinishedStreams();
		for (Stream stream : mStreamPool) {
			if (stream.state == STREAM_PLAYING && stream.handle >= 0) {
				stream.state = STREAM_PAUSED;
				stream.autoPaused = true;
				nativePause(mNativeContext, stream.handle);
			}
		}
	}

	public final synchronized void autoResume() {
		if (mReleased)
			return;
		for (Stream stream : mStreamPool) {
			if (stream.autoPaused) {
				if (stream.state == STREAM_PAUSED) {
					stream.state = STREAM_PLAYING;
					nativeResume(mNativeContext, stream.handle);
				}
				stream.autoPaused = false;
			}
		}
	}

	public final synchronized void stop(int streamID) {
		Stream stream = findStream(streamID);
		if (stream != null && stream.state != STREAM_IDLE) {
			stopStream(stream);
			if (mActiveStreams.remove(stream))
				mAvailableStreams.add(stream);
		}
	}

	public final void setVolume(int streamID, float leftVolume, float rightVolume) {
		_setVolume(streamID, leftVolume, rightVolume);
	}

	public void setVolume(int streamID, float volume) {
		setVolume(streamID, volume, volume);
	}

	public final synchronized void setPriority(int streamID, int priority) {
		Stream stream = findStream(streamID);
		if (stream != null)
			stream.priority = priority;
	}

	public final synchronized void setLoop(int streamID, int loop) {
		if (loop < -1)
			loop = -1;
		Stream stream = findStream(streamID);
		if (stream != null) {
			stream.loop = loop;
			if (stream.handle >= 0)
				nativeSetLoop(mNativeContext, stream.handle, loop);
		}
	}

	public final synchronized void setRate(int streamID, float rate) {
		rate = Math.min(Math.max(rate, 0.125f), 8.f);
		Stream stream = findStream(streamID);
		if (stream != null) {
			stream.rate = rate;
			if (stream.handle >= 0)
				nativeSetRate(mNativeContext, stream.handle, rate);
		}
	}

	public interface OnLoadCompleteListener {
		public void onLoadComplete(SoundPool soundPool, int sampleId, int status);
	}

	public void setOnLoadCompleteListener(OnLoadCompleteListener listener) {
		if (listener == null) {
			mEventHandler.set(null);
			return;
		}
		Looper looper;
		if ((looper = Looper.myLooper()) != null) {
			mEventHandler.set(new EventHandler(looper, listener));
		} else if ((looper = Looper.getMainLooper()) != null) {
			mEventHandler.set(new EventHandler(looper, listener));
		} else {
			mEventHandler.set(null);
		}
	}

	private synchronized int _load(FileDescriptor fd, long offset, long length, int priority) {
		if (mReleased)
			return 0;
		do {
			mNextSoundID = mNextSoundID == Integer.MAX_VALUE ? 1 : mNextSoundID + 1;
		} while (mSounds.containsKey(mNextSoundID));
		int soundID = mNextSoundID;
		mSounds.put(soundID, SOUND_LOADING);
		FileDescriptor dup = null;
		try {
			dup = Os.dup(fd);
		} catch (ErrnoException e) {
			Log.w(TAG, "Unable to dup descriptor: " + e);
		}
		synchronized (mLoadQueue) {
			mLoadQueue.loads.add(new Load(soundID, dup, offset, length));
			mLoadQueue.notifyAll();
			if (mLoadQueue.thread == null) {
				mLoadQueue.thread = new Thread(new Loader(mLoadQueue, this), "SoundPoolLoader");
				mLoadQueue.thread.setDaemon(true);
				mLoadQueue.thread.start();
			}
		}
		return soundID;
	}

	private void doLoad(Load load) {
		long pool;
		synchronized (this) {
			if (mReleased) {
				closeFd(load.fd);
				return;
			}
			pool = mNativeContext;
			if (!mSounds.containsKey(load.soundID)) {
				closeFd(load.fd);
				load = new Load(load.soundID, null, 0, 0);
			}
		}
		int status = NO_INIT;
		if (load.fd != null) {
			status = nativeLoad(pool, load.soundID, load.fd, load.offset, load.length);
			closeFd(load.fd);
		}
		synchronized (this) {
			if (mReleased)
				return;
			if (mSounds.containsKey(load.soundID))
				mSounds.put(load.soundID, status == 0 ? SOUND_READY : SOUND_ERROR);
			else if (status == 0)
				nativeUnload(pool, load.soundID);
		}
		postEventFromNative(SAMPLE_LOADED, load.soundID, status, null);
	}

	private static void closeFd(FileDescriptor fd) {
		if (fd == null)
			return;
		try {
			Os.close(fd);
		} catch (ErrnoException e) {
		}
	}

	private synchronized int _play(int soundID, float leftVolume, float rightVolume, int priority, int loop, float rate) {
		if (mReleased)
			return 0;
		if (leftVolume != Math.min(Math.max(leftVolume, 0.f), 1.f) || rightVolume != Math.min(Math.max(rightVolume, 0.f), 1.f))
			leftVolume = rightVolume = 1.f;
		rate = Math.min(Math.max(rate, 0.125f), 8.f);
		if (loop < -1)
			loop = -1;
		Integer state = mSounds.get(soundID);
		if (state == null || state != SOUND_READY) {
			Log.w(TAG, "soundID " + soundID + " not READY");
			return 0;
		}
		reapFinishedStreams();
		Stream newStream = null;
		for (Stream stream : mAvailableStreams) {
			if (stream.soundID == soundID) {
				newStream = stream;
				break;
			}
		}
		if (newStream == null && !mAvailableStreams.isEmpty())
			newStream = mAvailableStreams.get(0);
		if (newStream != null) {
			mAvailableStreams.remove(newStream);
		} else {
			for (Stream stream : mActiveStreams) {
				if (stream.priority <= priority && (newStream == null || newStream.priority > stream.priority))
					newStream = stream;
			}
			if (newStream == null)
				return 0;
			mActiveStreams.remove(newStream);
		}
		stopStream(newStream);
		newStream.soundID = 0;
		Stream pair = newStream.pair;
		int streamID = generateStreamID(pair);
		pair.soundID = soundID;
		pair.leftVolume = leftVolume;
		pair.rightVolume = rightVolume;
		pair.priority = priority;
		pair.loop = loop;
		pair.rate = rate;
		pair.autoPaused = false;
		pair.streamID = streamID;
		pair.handle = nativePlay(mNativeContext, soundID, Math.max(leftVolume, rightVolume), loop, rate);
		if (pair.handle < 0) {
			pair.state = STREAM_IDLE;
			mAvailableStreams.add(pair);
		} else {
			pair.state = STREAM_PLAYING;
			mActiveStreams.add(pair);
		}
		return streamID;
	}

	private synchronized void _setVolume(int streamID, float leftVolume, float rightVolume) {
		if (leftVolume != Math.min(Math.max(leftVolume, 0.f), 1.f) || rightVolume != Math.min(Math.max(rightVolume, 0.f), 1.f))
			leftVolume = rightVolume = 1.f;
		Stream stream = findStream(streamID);
		if (stream != null) {
			stream.leftVolume = leftVolume;
			stream.rightVolume = rightVolume;
			if (stream.handle >= 0)
				nativeSetVolume(mNativeContext, stream.handle, Math.max(leftVolume, rightVolume));
		}
	}

	private void stopStream(Stream stream) {
		if (stream.state != STREAM_IDLE) {
			if (stream.handle >= 0)
				nativeStop(mNativeContext, stream.handle);
			stream.handle = -1;
			stream.state = STREAM_IDLE;
		}
	}

	private void reapFinishedStreams() {
		for (int i = mActiveStreams.size() - 1; i >= 0; i--) {
			Stream stream = mActiveStreams.get(i);
			if (stream.state == STREAM_PLAYING && !nativeIsActive(mNativeContext, stream.handle)) {
				stream.handle = -1;
				stream.state = STREAM_IDLE;
				mActiveStreams.remove(i);
				mAvailableStreams.add(stream);
			}
		}
	}

	private Stream findStream(int streamID) {
		if (mReleased || streamID <= 0)
			return null;
		Stream stream = mStreamHash[streamID & (mStreamHash.length - 1)];
		return stream != null && stream.streamID == streamID ? stream : null;
	}

	private int generateStreamID(Stream value) {
		int mask = mStreamHash.length - 1;
		int oldKey = value.streamID;
		if (oldKey > 0) {
			Stream v = mStreamHash[oldKey & mask];
			if (v != null) {
				int atPosition = v.streamID;
				if (atPosition < 0 || atPosition == oldKey || ((atPosition ^ oldKey) & mask) != 0)
					mStreamHash[oldKey & mask] = null;
			}
		}
		for (int tries = 0; tries < mStreamHash.length; tries++) {
			mNextStreamID = mNextStreamID == Integer.MAX_VALUE ? 1 : mNextStreamID + 1;
			Stream v = mStreamHash[mNextStreamID & mask];
			if (v == null || v.streamID < 0 || ((v.streamID ^ mNextStreamID) & mask) != 0)
				break;
		}
		mStreamHash[mNextStreamID & mask] = value;
		return mNextStreamID;
	}

	private void postEventFromNative(int msg, int arg1, int arg2, Object obj) {
		Handler eventHandler = mEventHandler.get();
		if (eventHandler == null) {
			return;
		}
		Message message = eventHandler.obtainMessage(msg, arg1, arg2, obj);
		eventHandler.sendMessage(message);
	}

	private final class EventHandler extends Handler {
		private final OnLoadCompleteListener mOnLoadCompleteListener;

		EventHandler(Looper looper, OnLoadCompleteListener onLoadCompleteListener) {
			super(looper);
			mOnLoadCompleteListener = onLoadCompleteListener;
		}

		@Override
		public void handleMessage(Message msg) {
			if (msg.what != SAMPLE_LOADED) {
				Log.e(TAG, "Unknown message type " + msg.what);
				return;
			}
			mOnLoadCompleteListener.onLoadComplete(SoundPool.this, msg.arg1, msg.arg2);
		}
	}

	public static class Builder {
		private int mMaxStreams = 1;
		private AudioAttributes mAudioAttributes;

		public Builder() {
		}

		public Builder setMaxStreams(int maxStreams) throws IllegalArgumentException {
			if (maxStreams <= 0) {
				throw new IllegalArgumentException(
				    "Strictly positive value required for the maximum number of streams");
			}
			mMaxStreams = maxStreams;
			return this;
		}

		public Builder setAudioAttributes(AudioAttributes attributes) throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Invalid null AudioAttributes");
			}
			mAudioAttributes = attributes;
			return this;
		}

		public Builder setAudioSessionId(int sessionId) {
			if ((sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE) && (sessionId < 1)) {
				throw new IllegalArgumentException("Invalid audio session ID " + sessionId);
			}
			return this;
		}

		public Builder setContext(Context context) {
			if (context == null)
				throw new NullPointerException();
			return this;
		}

		public SoundPool build() {
			if (mAudioAttributes == null) {
				mAudioAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
			}
			return new SoundPool(mMaxStreams, mAudioAttributes);
		}
	}

	private static native long nativeCreate();
	private static native int nativeLoad(long pool, int soundID, FileDescriptor fd, long offset, long length);
	private static native void nativeUnload(long pool, int soundID);
	private static native int nativePlay(long pool, int soundID, float volume, int loop, float rate);
	private static native void nativeSetLoop(long pool, int handle, int loop);
	private static native void nativeSetRate(long pool, int handle, float rate);
	private static native void nativePause(long pool, int handle);
	private static native void nativeResume(long pool, int handle);
	private static native void nativeStop(long pool, int handle);
	private static native void nativeSetVolume(long pool, int handle, float volume);
	private static native boolean nativeIsActive(long pool, int handle);
	private static native void nativeRelease(long pool);
}
