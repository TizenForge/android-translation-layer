package android.media;

import java.io.InputStream;
import android.atl.annotation.Export;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.HttpCookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/* Plays a file through MediaExtractor and the MediaCodec of the backend. The
   backend hands the elementary streams to the platform player, which also
   renders them, so no output buffers come back. */
public class MediaPlayer extends PlayerBase implements SubtitleController.Listener, VolumeAutomation, AudioRouting {
	private static final String TAG = "MediaPlayer";
	private static final int STATE_PREPARED = 1;
	private static final int STATE_EOS = 2;
	private static final int STATE_ERROR = 4;
	private static final int STATE_SEEK_DONE = 8;

	public static final int MEDIA_ERROR_UNKNOWN = 1;
	public static final int MEDIA_ERROR_SERVER_DIED = 100;
	public static final int MEDIA_ERROR_IO = -1004;
	public static final int MEDIA_ERROR_SYSTEM = -2147483648;
	private static final int BAD_VALUE = -22;
	private static final int INVALID_OPERATION = -38;
	private static final int NO_INIT = -19;
	public static final int MEDIA_ERROR_MALFORMED = -1007;
	public static final int MEDIA_ERROR_UNSUPPORTED = -1010;
	public static final int MEDIA_ERROR_TIMED_OUT = -110;
	public static final int MEDIA_INFO_UNKNOWN = 1;
	public static final int MEDIA_INFO_STARTED_AS_NEXT = 2;
	public static final int MEDIA_INFO_VIDEO_TRACK_LAGGING = 700;
	public static final int MEDIA_INFO_NETWORK_BANDWIDTH = 703;
	public static final int MEDIA_INFO_BAD_INTERLEAVING = 800;
	public static final int MEDIA_INFO_NOT_SEEKABLE = 801;
	public static final int MEDIA_INFO_METADATA_UPDATE = 802;
	public static final int MEDIA_INFO_EXTERNAL_METADATA_UPDATE = 803;
	public static final int MEDIA_INFO_AUDIO_NOT_PLAYING = 804;
	public static final int MEDIA_INFO_VIDEO_NOT_PLAYING = 805;
	public static final int MEDIA_INFO_TIMED_TEXT_ERROR = 900;
	public static final int MEDIA_INFO_SUBTITLE_TIMED_OUT = 902;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT = 1;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING = 2;
	public static final String MEDIA_MIMETYPE_TEXT_SUBRIP = MediaFormat.MIMETYPE_TEXT_SUBRIP;
	public static final String MEDIA_MIMETYPE_TEXT_VTT = MediaFormat.MIMETYPE_TEXT_VTT;
	public static final int PREPARE_DRM_STATUS_SUCCESS = 0;
	public static final int PREPARE_DRM_STATUS_PROVISIONING_NETWORK_ERROR = 1;
	public static final int PREPARE_DRM_STATUS_PROVISIONING_SERVER_ERROR = 2;
	public static final int PREPARE_DRM_STATUS_PREPARATION_ERROR = 3;
	public static final int MEDIA_INFO_VIDEO_RENDERING_START = 3;
	public static final int MEDIA_INFO_BUFFERING_START = 701;
	public static final int MEDIA_INFO_BUFFERING_END = 702;
	public static final int SEEK_PREVIOUS_SYNC = 0;
	public static final int SEEK_NEXT_SYNC = 1;
	public static final int SEEK_CLOSEST_SYNC = 2;
	public static final int SEEK_CLOSEST = 3;

	public interface OnCompletionListener {
		@Export
		void onCompletion(MediaPlayer mp);
	}

	public interface OnErrorListener {
		boolean onError(MediaPlayer mp, int what, int extra);
	}

	public interface OnPreparedListener {
		void onPrepared(MediaPlayer mp);
	}

	public interface OnBufferingUpdateListener {
		void onBufferingUpdate(MediaPlayer mp, int percent);
	}

	public interface OnInfoListener {
		boolean onInfo(MediaPlayer mp, int what, int extra);
	}

	public interface OnSeekCompleteListener {
		void onSeekComplete(MediaPlayer mp);
	}

	public interface OnVideoSizeChangedListener {
		void onVideoSizeChanged(MediaPlayer mp, int width, int height);
	}

	public interface MediaPlayerControl {
	}

	public interface OnTimedTextListener {
		void onTimedText(MediaPlayer mp, TimedText text);
	}

	public interface OnSubtitleDataListener {
		void onSubtitleData(MediaPlayer mp, SubtitleData data);
	}

	public interface OnTimedMetaDataAvailableListener {
		void onTimedMetaDataAvailable(MediaPlayer mp, TimedMetaData data);
	}

	public interface OnMediaTimeDiscontinuityListener {
		void onMediaTimeDiscontinuity(MediaPlayer mp, MediaTimestamp mts);
	}

	public interface OnDrmConfigHelper {
		void onDrmConfig(MediaPlayer mp);
	}

	public interface OnDrmInfoListener {
		void onDrmInfo(MediaPlayer mp, DrmInfo drmInfo);
	}

	public interface OnDrmPreparedListener {
		void onDrmPrepared(MediaPlayer mp, int status);
	}

	private static final class Feed {
		final MediaExtractor extractor;
		final MediaCodec codec;
		final boolean video;
		final SoftAudioPlayer soft;
		int track = -1;
		boolean eos;

		Feed(MediaExtractor extractor, MediaCodec codec, boolean video) {
			this.extractor = extractor;
			this.codec = codec;
			this.video = video;
			this.soft = null;
		}

		Feed(MediaExtractor extractor, SoftAudioPlayer soft) {
			this.extractor = extractor;
			this.codec = null;
			this.video = false;
			this.soft = soft;
		}

		int state() {
			return soft != null ? soft.state() : codec.atlPlayerState();
		}

		// Goes to the position from which the player needs packets after a seek.
		boolean followSeek() {
			long target = soft != null ? -1 : codec.atlPlayerTakeSeek();
			if (target < 0)
				return false;
			codec.flush();
			extractor.seekTo(target * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
			eos = false;
			return true;
		}

		// Gives one packet to the player. Gives false when the player takes none.
		boolean step() {
			if (soft != null)
				return soft.step();
			int index = eos ? -1 : codec.dequeueInputBuffer(0);
			if (index < 0)
				return false;
			int size = extractor.readSampleData(codec.getInputBuffer(index), 0);
			if (size < 0) {
				codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
				eos = true;
			} else {
				codec.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
				extractor.advance();
			}
			return true;
		}

		void play(boolean play) {
			if (soft != null)
				soft.play(play);
			else
				codec.atlPlayerPlay(play);
		}

		void seek(long ms) {
			if (soft != null)
				soft.seek(ms);
			else
				codec.atlPlayerSeek(ms);
		}

		// The hardware player has one volume, and it must also follow the app volume, so the worker sets it again at each pass.
		void volume(float left, float right) {
			if (soft != null)
				soft.volume(left, right);
			else
				codec.atlPlayerVolume((left + right) / 2);
		}

		// The hardware player keeps the pitch at every speed.
		void speed(PlaybackParams params) {
			if (soft != null)
				soft.speed(params);
			else
				codec.atlPlayerSpeed(params.speed);
		}

		long position() {
			return soft != null ? soft.position() : codec.atlPlayerPosition();
		}

		void release() {
			if (soft != null)
				soft.release();
			else
				codec.release();
			extractor.release();
		}
	}

	private final Handler handler;
	private OnCompletionListener onCompletion;
	private OnErrorListener onError;
	private OnPreparedListener onPrepared;
	private OnBufferingUpdateListener onBufferingUpdate;
	private OnInfoListener onInfo;
	private OnSeekCompleteListener onSeekComplete;
	private OnVideoSizeChangedListener onVideoSizeChanged;

	private OnTimedTextListener onTimedText;
	private OnMediaTimeDiscontinuityListener onDiscontinuity;
	private Handler discontinuityHandler;
	private MediaPlayer next;

	private GuardedSource source;
	private String path;
	private Map<String, String> headers;
	private FileDescriptor fd;
	private ParcelFileDescriptor ownFd;
	private long fdOffset, fdLength;

	/* A worker that does not stop in release() releases its own codecs when it ends. */
	private final class Worker extends Thread {
		private final boolean openFirst;
		private Feed[] owned;
		private boolean abandoned, done;

		Worker(boolean openFirst, Feed[] owned) {
			super("MediaPlayer");
			this.openFirst = openFirst;
			this.owned = owned;
		}

		@Override
		public void run() {
			try {
				if (openFirst) {
					Feed[] list;
					try {
						list = open();
					} catch (Exception e) {
						Log.w(TAG, "prepareAsync: " + e);
						synchronized (this) {
							if (!abandoned)
								postError(MEDIA_ERROR_UNKNOWN, MEDIA_ERROR_SYSTEM);
						}
						return;
					}
					boolean keep;
					synchronized (this) {
						owned = list;
						keep = !abandoned;
						if (keep)
							feeds = list;
					}
					if (!keep)
						return;
					if (playing)
						list[0].play(true);
				}
				feedLoop();
			} finally {
				Feed[] list;
				synchronized (this) {
					done = true;
					list = abandoned ? owned : null;
				}
				releaseFeeds(list);
			}
		}

		synchronized boolean abandon() {
			abandoned = !done;
			return abandoned;
		}
	}

	private volatile Feed[] feeds;
	private volatile Worker worker;
	private volatile boolean running;
	private volatile boolean prepared;
	private volatile boolean playing;
	private volatile int pendingSeek = -1;
	// The player reports its old position until a seek is done.
	private volatile long seekTarget = -1;
	private volatile long[] syncSeek;
	private boolean paused;
	private long playedMs, playingSince = -1;
	private volatile boolean atEnd;
	private boolean looping;
	private volatile PlaybackParams playbackParams = new PlaybackParams().allowDefaults();
	private SyncParams syncParams = new SyncParams().allowDefaults();
	private AudioAttributes audioAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
	private AudioDeviceInfo preferredDevice;
	private PowerManager.WakeLock wakeLock;
	private SurfaceHolder display;
	private boolean screenOnWhilePlaying;
	private volatile List<TrackInfo> tracks = Collections.emptyList();
	private final List<TextTrack> textTracks = new ArrayList<>();
	private volatile TextTrack selectedText;
	private volatile int requestedAudio = -1;
	private int durationMs = -1;
	private int videoWidth, videoHeight;

	private final Object volumeLock = new Object();
	private float leftVolume = 1, rightVolume = 1, shaperVolume = 1;

	private int audioSessionId = AudioManager.newAudioSessionId();
	private boolean released;

	public MediaPlayer() {
		Looper looper = Looper.myLooper();
		handler = new Handler(looper != null ? looper : Looper.getMainLooper());
	}

	public static MediaPlayer create(Context context, Uri uri) {
		return create(context, uri, null);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder) {
		return create(context, uri, holder, null, 0);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder, AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = new MediaPlayer();
		try {
			if (audioAttributes != null)
				mp.setAudioAttributes(audioAttributes);
			mp.setAudioSessionId(audioSessionId);
			mp.setDataSource(context, uri);
			if (holder != null)
				mp.setDisplay(holder);
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException e) {
			Log.d(TAG, "create failed:", e);
		}
		mp.release();
		return null;
	}

	public static MediaPlayer create(Context context, int resid) {
		return create(context, resid, null, 0);
	}

	public static MediaPlayer create(Context context, int resid, AudioAttributes audioAttributes, int audioSessionId) {
		AssetFileDescriptor afd = context.getResources().openRawResourceFd(resid);
		if (afd == null)
			return null;
		MediaPlayer mp = new MediaPlayer();
		try {
			if (audioAttributes != null)
				mp.setAudioAttributes(audioAttributes);
			mp.setAudioSessionId(audioSessionId);
			mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
			afd.close();
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException e) {
			Log.d(TAG, "create failed:", e);
		}
		mp.release();
		return null;
	}

	public void setDataSource(String path) throws IOException {
		setDataSource(path, null);
	}

	public void setDataSource(String path, Map<String, String> headers) throws IOException {
		if (path == null)
			throw new IllegalArgumentException("null path");
		if (path.startsWith("data:")) {
			setDataSource(new BytesSource(dataOf(path)));
			return;
		}
		if (!path.contains("://") || path.startsWith("file://")) {
			File file = new File(path.startsWith("file://") ? Uri.parse(path).getPath() : path);
			if (!file.exists())
				throw new FileNotFoundException(file + ": open failed: ENOENT (No such file or directory)");
		}
		this.path = path;
		this.headers = headers;
	}

	private static byte[] dataOf(String uri) throws IOException {
		int comma = uri.indexOf(',');
		if (comma < 0)
			throw new IOException("malformed data URI");
		try {
			String data = Uri.decode(uri.substring(comma + 1));
			return uri.substring(0, comma).endsWith(";base64") ? Base64.decode(data, Base64.DEFAULT) : data.getBytes(StandardCharsets.ISO_8859_1);
		} catch (IllegalArgumentException e) {
			throw new IOException(e);
		}
	}

	private static final class BytesSource extends MediaDataSource {
		private final byte[] data;

		BytesSource(byte[] data) {
			this.data = data;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset, int size) {
			if (position >= data.length)
				return -1;
			int count = (int)Math.min(size, data.length - position);
			System.arraycopy(data, (int)position, buffer, offset, count);
			return count;
		}

		@Override
		public long getSize() {
			return data.length;
		}

		@Override
		public void close() {}
	}

	// The video and the audio have one extractor each, and an error of the app code must become an error of the player.
	private static final class GuardedSource extends MediaDataSource {
		final MediaDataSource source;
		volatile boolean failed;

		GuardedSource(MediaDataSource source) {
			this.source = source;
		}

		@Override
		public synchronized int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
			if (failed)
				return -1;
			int count;
			try {
				count = source.readAt(position, buffer, offset, size);
			} catch (IOException | RuntimeException e) {
				Log.w(TAG, "the data source failed", e);
				count = -2;
			}
			failed = count < -1;
			return Math.max(count, -1);
		}

		@Override
		public synchronized long getSize() throws IOException {
			try {
				return source.getSize();
			} catch (RuntimeException e) {
				throw new IOException(e);
			}
		}

		@Override
		public void close() {}
	}

	public void setDataSource(MediaDataSource dataSource) throws IllegalArgumentException, IllegalStateException {
		if (dataSource == null)
			throw new IllegalArgumentException("null data source");
		source = new GuardedSource(dataSource);
	}

	public void setDataSource(Context context, Uri uri, Map<String, String> headers, List<HttpCookie> cookies) throws IOException {
		if (cookies != null && !cookies.isEmpty()) {
			StringBuilder line = new StringBuilder();
			for (HttpCookie cookie : cookies)
				line.append(line.length() == 0 ? "" : "; ").append(cookie.getName()).append('=').append(cookie.getValue());
			headers = headers == null ? new HashMap<String, String>() : new HashMap<>(headers);
			headers.put("Cookie", line.toString());
		}
		setDataSource(context, uri, headers);
	}

	private boolean hasDataSource() {
		return path != null || fd != null || source != null;
	}

	public void setDataSource(Context context, Uri uri) throws IOException {
		setDataSource(context, uri, null);
	}

	public void setDataSource(Context context, Uri uri, Map<String, String> headers) throws IOException {
		if (context == null)
			throw new NullPointerException("context param can not be null.");
		if (uri == null)
			throw new NullPointerException("uri param can not be null.");
		if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
			setDataSource(uri.getPath());
			return;
		}
		if (attemptDataSource(context.getContentResolver(), uri))
			return;
		setDataSource(uri.toString(), headers);
	}

	private boolean attemptDataSource(ContentResolver resolver, Uri uri) {
		try (AssetFileDescriptor afd = resolver.openAssetFileDescriptor(uri, "r")) {
			setDataSource(afd);
			return true;
		} catch (NullPointerException | SecurityException | IOException ex) {
			Log.w(TAG, "Error setting data source via ContentResolver", ex);
			return false;
		}
	}

	public void setDataSource(FileDescriptor fd) throws IOException {
		setDataSource(fd, 0, Long.MAX_VALUE);
	}

	public void setDataSource(FileDescriptor fd, long offset, long length) throws IOException {
		closeFd();
		ownFd = ParcelFileDescriptor.dup(fd);
		this.fd = ownFd.getFileDescriptor();
		this.fdOffset = offset;
		this.fdLength = length;
	}

	public void setDataSource(AssetFileDescriptor afd) throws IOException {
		setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
	}

	private MediaExtractor openExtractor() throws IOException {
		MediaExtractor extractor = new MediaExtractor();
		if (source != null)
			extractor.setDataSource(source);
		else if (fd != null)
			extractor.setDataSource(fd, fdOffset, fdLength);
		else if (path != null)
			extractor.setDataSource(path, headers);
		else
			throw new IllegalStateException("no data source");
		return extractor;
	}

	private static MediaCodec decoderFor(String mime, MediaCodec group) {
		try {
			return MediaCodec.atlCreateDecoderByType(mime, group);
		} catch (IOException e) {
			Log.w(TAG, "no decoder for " + mime + ": " + e);
			return null;
		}
	}

	private Feed[] open() throws IOException {
		MediaExtractor probe = openExtractor();
		List<TrackInfo> found = new ArrayList<>();
		for (int i = 0; i < probe.getTrackCount(); i++)
			found.add(new TrackInfo(probe.getTrackFormat(i)));
		tracks = found;
		int videoTrack = -1, audioTrack = -1;
		MediaCodec videoCodec = null, audioCodec = null;
		Feed[] list = null;
		try {
			Feed soft = openSoft(probe);
			if (soft != null)
				return new Feed[] {soft};
			for (int i = 0; i < probe.getTrackCount(); i++) {
				String mime = probe.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
				if (mime == null)
					continue;
				if (videoTrack < 0 && mime.startsWith("video/")) {
					videoCodec = decoderFor(mime, audioCodec);
					if (videoCodec != null)
						videoTrack = i;
				} else if (audioTrack < 0 && mime.startsWith("audio/")) {
					audioCodec = decoderFor(mime, videoCodec);
					if (audioCodec != null)
						audioTrack = i;
				}
			}
			int count = (videoTrack >= 0 ? 1 : 0) + (audioTrack >= 0 ? 1 : 0);
			if (count == 0)
				throw new IOException("no playable track");
			list = new Feed[count];
			int n = 0;
			long duration = 0;
			for (int track : new int[] {videoTrack, audioTrack}) {
				if (track < 0)
					continue;
				MediaExtractor extractor = n == 0 ? probe : openExtractor();
				boolean video = track == videoTrack;
				MediaCodec codec = video ? videoCodec : audioCodec;
				list[n] = new Feed(extractor, codec, video);
				list[n++].track = track;
				MediaFormat format = extractor.getTrackFormat(track);
				extractor.selectTrack(track);
				codec.configure(format, null, null, 0);
				codec.start();
				if (video) {
					videoWidth = format.getInteger(MediaFormat.KEY_WIDTH, 0);
					videoHeight = format.getInteger(MediaFormat.KEY_HEIGHT, 0);
				}
				duration = Math.max(duration, format.getLong(MediaFormat.KEY_DURATION, 0));
			}
			durationMs = (int)(duration / 1000);
			return list;
		} catch (IOException | RuntimeException e) {
			if (list == null || list[0] == null)
				probe.release();
			if (list != null) {
				for (Feed feed : list) {
					if (feed != null && feed.extractor != probe)
						feed.extractor.release();
				}
			}
			if (videoCodec != null)
				videoCodec.release();
			if (audioCodec != null)
				audioCodec.release();
			throw e;
		}
	}

	private Feed openSoft(MediaExtractor probe) {
		int audioTrack = -1;
		for (int i = 0; i < probe.getTrackCount(); i++) {
			String mime = probe.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
			if (mime == null)
				continue;
			if (mime.startsWith("video/"))
				return null;
			if (audioTrack < 0 && mime.startsWith("audio/"))
				audioTrack = i;
		}
		if (audioTrack < 0)
			return null;
		MediaFormat format = probe.getTrackFormat(audioTrack);
		SoftAudioPlayer soft = SoftAudioPlayer.open(probe, format);
		if (soft == null)
			return null;
		probe.selectTrack(audioTrack);
		durationMs = (int)(format.getLong(MediaFormat.KEY_DURATION, 0) / 1000);
		Feed feed = new Feed(probe, soft);
		feed.track = audioTrack;
		return feed;
	}

	// After stop() an app prepares the player again.
	private void closeOldPlayer() {
		if (feeds == null && worker == null)
			return;
		shutdown();
		prepared = false;
		atEnd = false;
		seekTarget = -1;
		syncSeek = null;
	}

	public void prepare() throws IOException {
		closeOldPlayer();
		Feed[] list = open();
		feeds = list;
		startWorker(new Worker(false, list));
		long deadline = System.currentTimeMillis() + 10000;
		IOException failure = null;
		while (!prepared && failure == null) {
			int state = list[0].state();
			if ((state & STATE_ERROR) != 0)
				failure = new IOException("the player failed");
			else if ((state & STATE_PREPARED) != 0)
				prepared = true;
			else if (System.currentTimeMillis() >= deadline)
				failure = new IOException("prepare timed out");
			else
				sleep(10);
		}
		if (failure != null) {
			shutdown();
			throw failure;
		}
	}

	public void prepareAsync() {
		if (!hasDataSource())
			throw new IllegalStateException();
		closeOldPlayer();
		startWorker(new Worker(true, null));
	}

	private void startWorker(Worker thread) {
		running = true;
		worker = thread;
		thread.start();
	}

	private static void sleep(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void postError(final int what, final int extra) {
		handler.post(new Runnable() {
			@Override
			public void run() {
				if (onError == null || !onError.onError(MediaPlayer.this, what, extra)) {
					if (onCompletion != null)
						onCompletion.onCompletion(MediaPlayer.this);
				}
			}
		});
	}

	private void postInfo(final int what, final int extra) {
		handler.post(new Runnable() {
			@Override
			public void run() {
				if (onInfo != null)
					onInfo.onInfo(MediaPlayer.this, what, extra);
			}
		});
	}

	// Two audio tracks of one file usually differ only in the language, so the open decoder can read both.
	private void switchAudio(Feed feed, int track) {
		MediaFormat old = feed.extractor.getTrackFormat(feed.track), format = feed.extractor.getTrackFormat(track);
		for (String key : new String[] {MediaFormat.KEY_MIME, MediaFormat.KEY_SAMPLE_RATE, MediaFormat.KEY_CHANNEL_COUNT}) {
			if (!String.valueOf(old.getMap().get(key)).equals(String.valueOf(format.getMap().get(key)))) {
				Log.w(TAG, "cannot change the audio from " + old + " to " + format);
				postInfo(MEDIA_INFO_AUDIO_NOT_PLAYING, 0);
				return;
			}
		}
		feed.extractor.unselectTrack(feed.track);
		feed.extractor.selectTrack(track);
		feed.track = track;
		feeds[0].seek(feeds[0].position());
	}

	private void feedLoop() {
		boolean announced = false, completed = false, failed = false, rendering = false, sped = false;
		while (running && !Thread.currentThread().isInterrupted()) {
			Feed[] list = feeds;
			if (list == null)
				break;
			boolean idle = true;
			applyVolume();
			if (!sped) {
				sped = true;
				if (playbackParams.speed != 1 || playbackParams.pitch != 1)
					list[0].speed(playbackParams);
			}
			int audio = requestedAudio;
			if (audio >= 0) {
				requestedAudio = -1;
				for (Feed feed : list)
					if (!feed.video && feed.track != audio)
						switchAudio(feed, audio);
			}
			long[] sync = syncSeek;
			if (sync != null) {
				syncSeek = null;
				seekToSync(list[0], sync[0], (int)sync[1]);
			}
			// A failed player takes no more packets.
			if (!failed) {
				try {
					for (Feed feed : list) {
						if (feed.followSeek())
							completed = false;
						if (feed.step())
							idle = false;
					}
				} catch (MediaCodec.CodecException e) {
					Log.e(TAG, "the player failed", e);
				}
			}
			int state = list[0].state();
			if (source != null && source.failed)
				state |= STATE_ERROR;
			if (prepared && playing) {
				long position = list[0].position();
				if (!rendering && list[0].video && position > 0) {
					rendering = true;
					postInfo(MEDIA_INFO_VIDEO_RENDERING_START, 0);
				}
				TextTrack text = selectedText;
				if (text != null)
					text.show(position);
			}
			if ((state & STATE_SEEK_DONE) != 0 && list[0].soft != null)
				completed = false;
			if ((state & STATE_PREPARED) != 0 && !announced) {
				announced = true;
				prepared = true;
				startShapers();
				final int seek = pendingSeek;
				handler.post(new Runnable() {
					@Override
					public void run() {
						if (seek >= 0)
							seekTo(seek);
						if (onVideoSizeChanged != null && videoWidth > 0)
							onVideoSizeChanged.onVideoSizeChanged(MediaPlayer.this, videoWidth, videoHeight);
						if (onPrepared != null)
							onPrepared.onPrepared(MediaPlayer.this);
					}
				});
			}
			if ((state & STATE_SEEK_DONE) != 0) {
				if (syncSeek == null)
					seekTarget = -1;
				TextTrack text = selectedText;
				if (text != null)
					text.shown = -1;
				postDiscontinuity();
				handler.post(new Runnable() {
					@Override
					public void run() {
						if (onSeekComplete != null)
							onSeekComplete.onSeekComplete(MediaPlayer.this);
					}
				});
			}
			if ((state & STATE_EOS) != 0 && !completed) {
				completed = true;
				handler.post(new Runnable() {
					@Override
					public void run() {
						if (looping) {
							seekTo(0);
							return;
						}
						setPlaying(false);
						paused = true;
						atEnd = true;
						stayAwake(false);
						AudioManager.playerStopped(MediaPlayer.this);
						MediaPlayer follower = next;
						if (follower != null && !follower.released) {
							follower.start();
							follower.postInfo(MEDIA_INFO_STARTED_AS_NEXT, 0);
						}
						if (onCompletion != null)
							onCompletion.onCompletion(MediaPlayer.this);
					}
				});
			}
			if ((state & STATE_ERROR) != 0 && !failed) {
				failed = true;
				setPlaying(false);
				stayAwake(false);
				AudioManager.playerStopped(MediaPlayer.this);
				postError(MEDIA_ERROR_UNKNOWN, 0);
			}
			if (idle)
				sleep(5);
		}
	}

	private synchronized void setPlaying(boolean play) {
		long now = SystemClock.elapsedRealtime();
		if (playingSince >= 0)
			playedMs += now - playingSince;
		playingSince = play ? now : -1;
		playing = play;
	}

	private synchronized long playedMs() {
		return playedMs + (playingSince >= 0 ? SystemClock.elapsedRealtime() - playingSince : 0);
	}

	public void start() {
		if (atEnd)
			seekTo(0);
		paused = false;
		setPlaying(true);
		stayAwake(true);
		AudioManager.playerStarted(this, audioAttributes);
		startShapers();
		Feed[] list = feeds;
		if (list != null)
			list[0].play(true);
		postDiscontinuity();
	}

	public void pause() {
		paused = true;
		setPlaying(false);
		stayAwake(false);
		AudioManager.playerStopped(this);
		Feed[] list = feeds;
		if (list != null)
			list[0].play(false);
		postDiscontinuity();
	}

	public void stop() {
		pause();
	}

	public boolean isPlaying() {
		return playing;
	}

	public void seekTo(int msec) {
		seekTo(msec, SEEK_CLOSEST);
	}

	private void requestSeek(long msec, int mode) {
		atEnd = false;
		Feed[] list = feeds;
		if (!prepared || list == null) {
			pendingSeek = (int)msec;
			return;
		}
		pendingSeek = -1;
		long target = Math.max(0, Math.min(msec, durationMs > 0 ? durationMs : msec));
		seekTarget = target;
		if (mode != SEEK_CLOSEST && list[0].video) {
			syncSeek = new long[] {target, mode};
		} else {
			syncSeek = null;
			list[0].seek(target);
		}
	}

	public void seekTo(long msec, int mode) {
		if (mode < SEEK_PREVIOUS_SYNC || mode > SEEK_CLOSEST)
			throw new IllegalArgumentException("Illegal seek mode: " + mode);
		requestSeek(Math.max(Integer.MIN_VALUE, Math.min(msec, Integer.MAX_VALUE)), mode);
	}

	// The player seeks to an exact position, so it gets the time of the sync sample.
	private static void seekToSync(Feed feed, long target, int mode) {
		feed.extractor.seekTo(target * 1000, mode);
		long time = feed.extractor.getSampleTime();
		feed.seek(time >= 0 ? (time + 999) / 1000 : target);
	}

	public int getCurrentPosition() {
		Feed[] list = feeds;
		if (list == null)
			return 0;
		if (!prepared)
			return Math.max(pendingSeek, 0);
		long target = seekTarget;
		return (int)(target >= 0 ? target : list[0].position());
	}

	public int getDuration() {
		return durationMs;
	}

	public int getVideoWidth() {
		return videoWidth;
	}

	public int getVideoHeight() {
		return videoHeight;
	}

	public void reset() {
		shutdown();
		stayAwake(false);
		forgetMedia();
		prepared = false;
		setPlaying(false);
		AudioManager.playerStopped(this);
		closeFd();
		path = null;
		headers = null;
		pendingSeek = -1;
		seekTarget = -1;
		syncSeek = null;
		durationMs = -1;
	}

	public void release() {
		released = true;
		shutdown();
		stayAwake(false);
		forgetMedia();
		onTimedText = null;
		onDiscontinuity = null;
		prepared = false;
		setPlaying(false);
		AudioManager.playerStopped(this);
		closeFd();
		onPrepared = null;
		onBufferingUpdate = null;
		onCompletion = null;
		onSeekComplete = null;
		onError = null;
		onInfo = null;
		onVideoSizeChanged = null;
	}

	private void forgetMedia() {
		atEnd = false;
		paused = false;
		synchronized (this) {
			playedMs = 0;
			playingSince = -1;
		}
		next = null;
		tracks = Collections.emptyList();
		synchronized (textTracks) {
			textTracks.clear();
		}
		selectedText = null;
		requestedAudio = -1;
		playbackParams = new PlaybackParams().allowDefaults();
		videoWidth = 0;
		videoHeight = 0;
		GuardedSource old = source;
		source = null;
		if (old != null) {
			try {
				old.source.close();
			} catch (IOException e) {
				Log.w(TAG, "close: " + e);
			}
		}
	}

	private void shutdown() {
		running = false;
		Worker thread = worker;
		worker = null;
		if (thread != null && thread != Thread.currentThread()) {
			thread.interrupt();
			try {
				thread.join(2000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			if (thread.abandon()) {
				feeds = null;
				Log.w(TAG, "release: the worker did not stop, it releases its codecs when it ends");
				return;
			}
		}
		Feed[] list = feeds;
		feeds = null;
		releaseFeeds(list);
	}

	private static void releaseFeeds(Feed[] list) {
		if (list == null)
			return;
		for (Feed feed : list)
			feed.release();
	}

	private void closeFd() {
		fd = null;
		if (ownFd == null)
			return;
		try {
			ownFd.close();
		} catch (IOException e) {
		}
		ownFd = null;
	}

	public void setLooping(boolean looping) {
		this.looping = looping;
	}

	public boolean isLooping() {
		return looping;
	}

	public void setOnCompletionListener(OnCompletionListener listener) {
		onCompletion = listener;
	}

	public void setOnErrorListener(OnErrorListener listener) {
		onError = listener;
	}

	public void setOnPreparedListener(OnPreparedListener listener) {
		onPrepared = listener;
	}

	public void setOnBufferingUpdateListener(OnBufferingUpdateListener listener) {
		onBufferingUpdate = listener;
	}

	public void setOnInfoListener(OnInfoListener listener) {
		onInfo = listener;
	}

	public void setOnSeekCompleteListener(OnSeekCompleteListener listener) {
		onSeekComplete = listener;
	}

	public void setOnVideoSizeChangedListener(OnVideoSizeChangedListener listener) {
		onVideoSizeChanged = listener;
	}

	public void setAudioAttributes(AudioAttributes attributes) {
		if (attributes == null)
			throw new IllegalArgumentException("Cannot set AudioAttributes to null");
		audioAttributes = attributes;
	}

	public void setAudioStreamType(int streamType) {
		deprecateStreamTypeForPlayback(streamType, "MediaPlayer", "setAudioStreamType()");
		audioAttributes = new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build();
	}

	public void setNextMediaPlayer(MediaPlayer next) {
		if (released)
			throw new IllegalStateException();
		if (next != null && (next.released || next == this))
			throw new IllegalArgumentException("the next player is " + (next == this ? "this player" : "released"));
		if (next != null && !next.prepared)
			throw new IllegalStateException("the next player is not prepared");
		this.next = next;
	}

	public void setPlaybackParams(PlaybackParams params) {
		if (params == null)
			throw new IllegalArgumentException("null params");
		if (released || !hasDataSource())
			throw new IllegalStateException();
		if ((params.set & PlaybackParams.SET_SPEED) != 0 && params.speed == 0) {
			pause();
			return;
		}
		PlaybackParams merged = new PlaybackParams().allowDefaults();
		PlaybackParams old = playbackParams;
		// The platform player accepts this range.
		merged.setSpeed((params.set & PlaybackParams.SET_SPEED) != 0 ? Math.max(0.25f, Math.min(params.speed, 4)) : old.speed);
		merged.setPitch((params.set & PlaybackParams.SET_PITCH) != 0 ? params.pitch : old.pitch);
		merged.setAudioFallbackMode((params.set & PlaybackParams.SET_AUDIO_FALLBACK_MODE) != 0 ? params.audioFallbackMode : old.audioFallbackMode);
		merged.setAudioStretchMode((params.set & PlaybackParams.SET_AUDIO_STRETCH_MODE) != 0 ? params.audioStretchMode : old.audioStretchMode);
		playbackParams = merged;
		Feed[] list = feeds;
		if (list != null)
			list[0].speed(merged);
		if (prepared && !playing)
			start();
		else
			postDiscontinuity();
	}

	public PlaybackParams getPlaybackParams() {
		if (released || !hasDataSource())
			throw new IllegalStateException();
		PlaybackParams params = playbackParams;
		return new PlaybackParams().setSpeed(paused ? 0 : params.speed).setPitch(params.pitch).setAudioFallbackMode(params.audioFallbackMode).setAudioStretchMode(params.audioStretchMode);
	}

	// The platform player synchronizes to its own audio clock and has no setting for it.
	public void setSyncParams(SyncParams params) {
		if (params == null)
			throw new IllegalArgumentException("null params");
		syncParams = params;
	}

	public SyncParams getSyncParams() {
		return syncParams;
	}

	public MediaTimestamp getTimestamp() {
		Feed[] list = feeds;
		if (!prepared || list == null)
			return null;
		return new MediaTimestamp(list[0].position() * 1000, System.nanoTime(), playing ? playbackParams.speed : 0);
	}

	public void setOnMediaTimeDiscontinuityListener(OnMediaTimeDiscontinuityListener listener, Handler handler) {
		if (listener == null)
			throw new IllegalArgumentException("Illegal null listener");
		if (handler == null)
			throw new IllegalArgumentException("Illegal null handler");
		discontinuityHandler = handler;
		onDiscontinuity = listener;
	}

	public void setOnMediaTimeDiscontinuityListener(OnMediaTimeDiscontinuityListener listener) {
		if (listener == null)
			throw new IllegalArgumentException("Illegal null listener");
		discontinuityHandler = null;
		onDiscontinuity = listener;
	}

	public void clearOnMediaTimeDiscontinuityListener() {
		onDiscontinuity = null;
	}

	private void postDiscontinuity() {
		final OnMediaTimeDiscontinuityListener listener = onDiscontinuity;
		final MediaTimestamp timestamp = listener != null ? getTimestamp() : null;
		if (timestamp == null)
			return;
		Handler target = discontinuityHandler != null ? discontinuityHandler : handler;
		target.post(new Runnable() {
			@Override
			public void run() {
				listener.onMediaTimeDiscontinuity(MediaPlayer.this, timestamp);
			}
		});
	}

	@Override
	public boolean setPreferredDevice(AudioDeviceInfo deviceInfo) {
		if (deviceInfo != null && !deviceInfo.isSink())
			return false;
		preferredDevice = deviceInfo;
		return true;
	}

	@Override
	public AudioDeviceInfo getPreferredDevice() {
		return preferredDevice;
	}

	@Override
	public AudioDeviceInfo getRoutedDevice() {
		AudioDeviceInfo[] outputs = feeds != null ? AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_OUTPUTS) : new AudioDeviceInfo[0];
		return outputs.length > 0 ? outputs[0] : null;
	}

	// Every player uses the one output of AudioManager, so its route never changes.
	@Override
	public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener, Handler handler) {}

	@Override
	public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener) {}

	public void attachAuxEffect(int effectId) {}

	public void setAuxEffectSendLevel(float level) {}

	public PersistableBundle getMetrics() {
		PersistableBundle metrics = new PersistableBundle();
		for (TrackInfo info : tracks) {
			String mime = info.mFormat.getString(MediaFormat.KEY_MIME);
			if (info.mTrackType == TrackInfo.MEDIA_TRACK_TYPE_VIDEO)
				metrics.putString(MetricsConstants.MIME_TYPE_VIDEO, mime);
			else if (info.mTrackType == TrackInfo.MEDIA_TRACK_TYPE_AUDIO)
				metrics.putString(MetricsConstants.MIME_TYPE_AUDIO, mime);
		}
		if (metrics.isEmpty())
			return null;
		if (videoWidth > 0) {
			metrics.putInt(MetricsConstants.WIDTH, videoWidth);
			metrics.putInt(MetricsConstants.HEIGHT, videoHeight);
		}
		metrics.putLong(MetricsConstants.DURATION, durationMs);
		metrics.putLong(MetricsConstants.PLAYING, playedMs());
		return metrics;
	}

	// The worker thread shows a cue when the player reaches it.
	private final class TextTrack {
		final List<long[]> times = new ArrayList<>();
		final List<String> texts = new ArrayList<>();
		final TrackInfo info = new TrackInfo(TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, MediaFormat.createSubtitleFormat(MEDIA_MIMETYPE_TEXT_SUBRIP, "und"));
		volatile int shown = -1;

		TextTrack(String subRip) {
			String[] lines = subRip.split("\\r?\\n");
			for (int i = 0; i < lines.length; i++) {
				String[] span = lines[i].split("-->");
				if (span.length != 2)
					continue;
				StringBuilder text = new StringBuilder();
				for (i++; i < lines.length && !lines[i].trim().isEmpty(); i++)
					text.append(lines[i]).append('\n');
				try {
					times.add(new long[] {parseMs(span[0]), parseMs(span[1])});
					texts.add(text.toString());
				} catch (RuntimeException e) {
					Log.w(TAG, "bad SubRip time: " + span[0] + "-->" + span[1]);
				}
			}
		}

		private long parseMs(String text) {
			String[] parts = text.trim().split("[:,. ]");
			return Long.parseLong(parts[0]) * 3600000 + Long.parseLong(parts[1]) * 60000 + Long.parseLong(parts[2]) * 1000 + Long.parseLong(parts[3]);
		}

		void show(long position) {
			for (int i = 0; i < times.size(); i++) {
				long[] span = times.get(i);
				if (i == shown || position < span[0] || position >= span[1])
					continue;
				shown = i;
				final Parcel parcel = Parcel.obtain();
				parcel.writeInt(102); // TimedText.KEY_LOCAL_SETTING
				parcel.writeInt(7); // TimedText.KEY_START_TIME
				parcel.writeInt((int)span[0]);
				parcel.writeInt(16); // TimedText.KEY_STRUCT_TEXT
				byte[] text = texts.get(i).getBytes(StandardCharsets.UTF_8);
				parcel.writeInt(text.length);
				parcel.writeByteArray(text);
				parcel.setDataPosition(0);
				final TimedText timed = new TimedText(parcel);
				parcel.recycle();
				handler.post(new Runnable() {
					@Override
					public void run() {
						if (onTimedText != null && selectedText == TextTrack.this)
							onTimedText.onTimedText(MediaPlayer.this, timed);
					}
				});
				return;
			}
		}
	}

	public void addTimedTextSource(String path, String mimeType) throws IOException {
		if (!MEDIA_MIMETYPE_TEXT_SUBRIP.equals(mimeType))
			throw new IllegalArgumentException("Illegal mimeType for timed text source: " + mimeType);
		try (FileInputStream in = new FileInputStream(path)) {
			addTimedTextSource(in.getFD(), mimeType);
		}
	}

	public void addTimedTextSource(Context context, Uri uri, String mimeType) throws IOException {
		if (uri.getScheme() == null || "file".equals(uri.getScheme())) {
			addTimedTextSource(uri.getPath(), mimeType);
			return;
		}
		try (AssetFileDescriptor fd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
			if (fd != null)
				addTimedTextSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength(), mimeType);
		}
	}

	public void addTimedTextSource(FileDescriptor fd, String mimeType) {
		addTimedTextSource(fd, 0, Long.MAX_VALUE, mimeType);
	}

	public void addTimedTextSource(FileDescriptor fd, long offset, long length, String mime) {
		if (!MEDIA_MIMETYPE_TEXT_SUBRIP.equals(mime))
			throw new IllegalArgumentException("Illegal mimeType for timed text source: " + mime);
		ByteArrayOutputStream text = new ByteArrayOutputStream();
		try (ParcelFileDescriptor copy = ParcelFileDescriptor.dup(fd); FileInputStream in = new FileInputStream(copy.getFileDescriptor())) {
			in.getChannel().position(offset);
			byte[] buffer = new byte[4096];
			long left = length < 0 ? Long.MAX_VALUE : length;
			int count;
			while (left > 0 && (count = in.read(buffer, 0, (int)Math.min(buffer.length, left))) > 0) {
				text.write(buffer, 0, count);
				left -= count;
			}
		} catch (IOException e) {
			throw new IllegalArgumentException("cannot read the timed text", e);
		}
		synchronized (textTracks) {
			textTracks.add(new TextTrack(new String(text.toByteArray(), StandardCharsets.UTF_8)));
		}
	}

	public void setOnTimedTextListener(OnTimedTextListener listener) {
		onTimedText = listener;
	}

	// No extractor of ATL gives subtitle or metadata tracks.
	public void setOnSubtitleDataListener(OnSubtitleDataListener listener, Handler handler) {
		if (listener == null || handler == null)
			throw new IllegalArgumentException("Illegal null " + (listener == null ? "listener" : "handler"));
	}

	public void setOnSubtitleDataListener(OnSubtitleDataListener listener) {
		if (listener == null)
			throw new IllegalArgumentException("Illegal null listener");
	}

	public void clearOnSubtitleDataListener() {}

	public void setOnTimedMetaDataAvailableListener(OnTimedMetaDataAvailableListener listener) {}

	public TrackInfo[] getTrackInfo() {
		if (released || !hasDataSource())
			throw new IllegalStateException();
		List<TrackInfo> all = new ArrayList<>(tracks);
		synchronized (textTracks) {
			for (TextTrack text : textTracks)
				all.add(text.info);
		}
		return all.toArray(new TrackInfo[0]);
	}

	private TextTrack textTrack(int index) {
		synchronized (textTracks) {
			int text = index - tracks.size();
			if (index < 0 || text >= textTracks.size())
				throw new IllegalStateException("no track " + index);
			return text >= 0 ? textTracks.get(text) : null;
		}
	}

	private int playingTrack(boolean video) {
		Feed[] list = feeds;
		if (list != null)
			for (Feed feed : list)
				if (feed.video == video)
					return feed.track;
		return -1;
	}

	public int getSelectedTrack(int trackType) {
		if (released || !hasDataSource())
			throw new IllegalStateException();
		switch (trackType) {
			case TrackInfo.MEDIA_TRACK_TYPE_VIDEO:
				return playingTrack(true);
			case TrackInfo.MEDIA_TRACK_TYPE_AUDIO:
				return requestedAudio >= 0 ? requestedAudio : playingTrack(false);
			case TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT:
				synchronized (textTracks) {
					int text = textTracks.indexOf(selectedText);
					return text < 0 ? -1 : tracks.size() + text;
				}
			default:
				return -1;
		}
	}

	public void selectTrack(int index) {
		TextTrack text = textTrack(index);
		if (text != null) {
			text.shown = -1;
			selectedText = text;
		} else if (tracks.get(index).mTrackType == TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
			requestedAudio = index;
		} else if (index != playingTrack(true)) {
			throw new IllegalStateException("cannot select track " + index);
		}
	}

	public void deselectTrack(int index) {
		TextTrack text = textTrack(index);
		if (text == null || text != selectedText)
			throw new IllegalStateException("cannot deselect track " + index);
		selectedText = null;
	}

	// The player opens no protected content, so each call is out of order as on Android for a clear file.
	public void setOnDrmConfigHelper(OnDrmConfigHelper listener) {}

	public void setOnDrmInfoListener(OnDrmInfoListener listener) {}

	public void setOnDrmInfoListener(OnDrmInfoListener listener, Handler handler) {}

	public void setOnDrmPreparedListener(OnDrmPreparedListener listener) {}

	public void setOnDrmPreparedListener(OnDrmPreparedListener listener, Handler handler) {}

	public DrmInfo getDrmInfo() {
		return null;
	}

	public void prepareDrm(UUID uuid) throws UnsupportedSchemeException, ResourceBusyException, ProvisioningNetworkErrorException, ProvisioningServerErrorException {
		throw new IllegalStateException("prepareDrm(): The player has no DRM info.");
	}

	public void releaseDrm() throws NoDrmSchemeException {
		throw noDrm("releaseDrm");
	}

	public MediaDrm.KeyRequest getKeyRequest(byte[] keySetId, byte[] initData, String mimeType, int keyType, Map<String, String> optionalParameters) throws NoDrmSchemeException {
		throw noDrm("getKeyRequest");
	}

	public byte[] provideKeyResponse(byte[] keySetId, byte[] response) throws NoDrmSchemeException, DeniedByServerException {
		throw noDrm("provideKeyResponse");
	}

	public void restoreKeys(byte[] keySetId) throws NoDrmSchemeException {
		throw noDrm("restoreKeys");
	}

	public String getDrmPropertyString(String propertyName) throws NoDrmSchemeException {
		throw noDrm("getDrmPropertyString");
	}

	public void setDrmPropertyString(String propertyName, String value) throws NoDrmSchemeException {
		throw noDrm("setDrmPropertyString");
	}

	private static NoDrmSchemeException noDrm(String call) {
		return new NoDrmSchemeException(call + ": Has to set a DRM scheme first.");
	}

	public static final class DrmInfo {
		private DrmInfo() {}

		public Map<UUID, byte[]> getPssh() {
			return Collections.emptyMap();
		}

		public UUID[] getSupportedSchemes() {
			return new UUID[0];
		}
	}

	public static final class NoDrmSchemeException extends MediaDrmException {
		public NoDrmSchemeException(String detailMessage) {
			super(detailMessage);
		}
	}

	public static final class ProvisioningNetworkErrorException extends MediaDrmException {
		public ProvisioningNetworkErrorException(String detailMessage) {
			super(detailMessage);
		}
	}

	public static final class ProvisioningServerErrorException extends MediaDrmException {
		public ProvisioningServerErrorException(String detailMessage) {
			super(detailMessage);
		}
	}

	public void setVolume(float leftVolume, float rightVolume) {
		if (released)
			throw new IllegalStateException();
		synchronized (volumeLock) {
			this.leftVolume = limitVolume(leftVolume);
			this.rightVolume = limitVolume(rightVolume);
		}
		applyVolume();
	}

	public void setVolume(float volume) {
		setVolume(volume, volume);
	}

	// AudioFlinger limits the volume of a track in the same way.
	private static float limitVolume(float volume) {
		return Float.isNaN(volume) ? 0 : Math.max(0, Math.min(volume, 1));
	}

	private void applyVolume() {
		Feed[] list = feeds;
		if (list == null)
			return;
		synchronized (volumeLock) {
			list[0].volume(leftVolume * shaperVolume, rightVolume * shaperVolume);
		}
	}

	@Override
	public VolumeShaper createVolumeShaper(VolumeShaper.Configuration configuration) {
		return new VolumeShaper(configuration, this);
	}

	@Override
	int playerApplyVolumeShaper(VolumeShaper.Configuration configuration, VolumeShaper.Operation operation) {
		if (released)
			return INVALID_OPERATION;
		return !hasDataSource() ? NO_INIT : super.playerApplyVolumeShaper(configuration, operation);
	}

	@Override
	VolumeShaper.State playerGetVolumeShaperState(int id) {
		return released ? null : super.playerGetVolumeShaperState(id);
	}

	@Override
	long shaperFrames() {
		return getCurrentPosition();
	}

	@Override
	int shaperRate() {
		return 1000;
	}

	@Override
	boolean shaperPlaying() {
		return playing && prepared;
	}

	@Override
	void setShaperVolume(float volume) {
		synchronized (volumeLock) {
			shaperVolume = volume;
		}
		applyVolume();
	}

	public int getAudioSessionId() {
		if (released)
			throw new IllegalStateException();
		return audioSessionId;
	}

	// The JNI of Android 12 reports a refused session as an error event, not as an exception, and the emulator accepts a session after setDataSource.
	public void setAudioSessionId(int sessionId) {
		if (released)
			throw new IllegalStateException();
		if (hasDataSource())
			postError(INVALID_OPERATION, 0);
		else if (sessionId < 0)
			postError(BAD_VALUE, 0);
		else
			audioSessionId = sessionId;
	}

	public void setWakeMode(Context context, int mode) {
		boolean wasHeld = wakeLock != null && wakeLock.isHeld();
		if (wasHeld)
			wakeLock.release();
		wakeLock = context.getSystemService(PowerManager.class).newWakeLock(mode | PowerManager.ON_AFTER_RELEASE, MediaPlayer.class.getName());
		wakeLock.setReferenceCounted(false);
		if (wasHeld)
			wakeLock.acquire();
	}

	public void setScreenOnWhilePlaying(boolean screenOn) {
		screenOnWhilePlaying = screenOn;
		updateScreenOn();
	}

	private void stayAwake(boolean awake) {
		PowerManager.WakeLock lock = wakeLock;
		if (lock != null && awake != lock.isHeld()) {
			if (awake)
				lock.acquire();
			else
				lock.release();
		}
		updateScreenOn();
	}

	private void updateScreenOn() {
		SurfaceHolder holder = display;
		if (holder != null)
			holder.setKeepScreenOn(screenOnWhilePlaying && playing);
	}

	// The platform player shows the video behind the window, so it needs no surface.
	public void setDisplay(SurfaceHolder holder) {
		display = holder;
		updateScreenOn();
	}

	public void setSurface(Surface surface) {
		display = null;
	}

	public void setVideoScalingMode(int mode) {
		if (mode != VIDEO_SCALING_MODE_SCALE_TO_FIT && mode != VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
			throw new IllegalArgumentException("Scaling mode " + mode + " is not supported");
	}

	public static final boolean METADATA_ALL = false;
	public static final boolean BYPASS_METADATA_FILTER = false;
	public static final String MEDIA_MIMETYPE_TEXT_CEA_708 = MediaFormat.MIMETYPE_TEXT_CEA_708;
	public static final int MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK = 200;
	public static final int MEDIA_INFO_UNSUPPORTED_SUBTITLE = 901;

	public void addSubtitleSource(InputStream is, MediaFormat format) {
		try {
			is.close();
		} catch (IOException ignored) {
		}
	}

	public MediaTimeProvider getMediaTimeProvider() {
		return null;
	}

	public void setSubtitleAnchor(SubtitleController controller, SubtitleController.Anchor anchor) {}

	@Override
	public void onSubtitleTrackSelected(SubtitleTrack track) {}

	public Metadata getMetadata(boolean updateOnly, boolean applyFilter) {
		return null;
	}

	static public class TrackInfo implements Parcelable {
		public int getTrackType() {
			return mTrackType;
		}
		public String getLanguage() {
			String language = mFormat.getString(MediaFormat.KEY_LANGUAGE);
			return language == null ? "und" : language;
		}
		public MediaFormat getFormat() {
			if (mTrackType == MEDIA_TRACK_TYPE_TIMEDTEXT
					|| mTrackType == MEDIA_TRACK_TYPE_SUBTITLE) {
				return mFormat;
			}
			return null;
		}

		public static final int MEDIA_TRACK_TYPE_UNKNOWN = 0;
		public static final int MEDIA_TRACK_TYPE_VIDEO = 1;
		public static final int MEDIA_TRACK_TYPE_AUDIO = 2;
		public static final int MEDIA_TRACK_TYPE_TIMEDTEXT = 3;
		public static final int MEDIA_TRACK_TYPE_SUBTITLE = 4;
		public static final int MEDIA_TRACK_TYPE_METADATA = 5;


		final int mTrackType;
		final MediaFormat mFormat;

		TrackInfo(MediaFormat format) {
			this(typeOf(format.getString(MediaFormat.KEY_MIME)), format);
		}

		private static int typeOf(String mime) {
			if (mime == null)
				return MEDIA_TRACK_TYPE_UNKNOWN;
			if (mime.startsWith("video/"))
				return MEDIA_TRACK_TYPE_VIDEO;
			if (mime.startsWith("audio/"))
				return MEDIA_TRACK_TYPE_AUDIO;
			return mime.startsWith("text/") ? MEDIA_TRACK_TYPE_TIMEDTEXT : MEDIA_TRACK_TYPE_UNKNOWN;
		}

		TrackInfo(Parcel in) {
			mTrackType = in.readInt();
			// TODO: parcel in the full MediaFormat; currently we are using createSubtitleFormat
			// even for audio/video tracks, meaning we only set the mime and language.
			String mime = in.readString();
			String language = in.readString();
			mFormat = MediaFormat.createSubtitleFormat(mime, language);

			if (mTrackType == MEDIA_TRACK_TYPE_SUBTITLE) {
				mFormat.setInteger(MediaFormat.KEY_IS_AUTOSELECT, in.readInt());
				mFormat.setInteger(MediaFormat.KEY_IS_DEFAULT, in.readInt());
				mFormat.setInteger(MediaFormat.KEY_IS_FORCED_SUBTITLE, in.readInt());
			}
		}
		TrackInfo(int type, MediaFormat format) {
			mTrackType = type;
			mFormat = format;
		}
		@Override
		public int describeContents() {
			return 0;
		}
		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(mTrackType);
			dest.writeString(mFormat.getString(MediaFormat.KEY_MIME));
			dest.writeString(getLanguage());

			if (mTrackType == MEDIA_TRACK_TYPE_SUBTITLE) {
				dest.writeInt(mFormat.getInteger(MediaFormat.KEY_IS_AUTOSELECT));
				dest.writeInt(mFormat.getInteger(MediaFormat.KEY_IS_DEFAULT));
				dest.writeInt(mFormat.getInteger(MediaFormat.KEY_IS_FORCED_SUBTITLE));
			}
		}

		@Override
		public String toString() {
			StringBuilder out = new StringBuilder(128);
			out.append(getClass().getName());
			out.append('{');
			switch (mTrackType) {
			case MEDIA_TRACK_TYPE_VIDEO:
				out.append("VIDEO");
				break;
			case MEDIA_TRACK_TYPE_AUDIO:
				out.append("AUDIO");
				break;
			case MEDIA_TRACK_TYPE_TIMEDTEXT:
				out.append("TIMEDTEXT");
				break;
			case MEDIA_TRACK_TYPE_SUBTITLE:
				out.append("SUBTITLE");
				break;
			default:
				out.append("UNKNOWN");
				break;
			}
			out.append(", " + mFormat.toString());
			out.append("}");
			return out.toString();
		}
		static final Parcelable.Creator<TrackInfo> CREATOR
				= new Parcelable.Creator<TrackInfo>() {
					@Override
					public TrackInfo createFromParcel(Parcel in) {
						return new TrackInfo(in);
					}

					@Override
					public TrackInfo[] newArray(int size) {
						return new TrackInfo[size];
					}
				};

	}

	public final static class MetricsConstants {
		private MetricsConstants() {}
		public static final String MIME_TYPE_VIDEO = "android.media.mediaplayer.video.mime";
		public static final String CODEC_VIDEO = "android.media.mediaplayer.video.codec";
		public static final String WIDTH = "android.media.mediaplayer.width";
		public static final String HEIGHT = "android.media.mediaplayer.height";
		public static final String FRAMES = "android.media.mediaplayer.frames";
		public static final String FRAMES_DROPPED = "android.media.mediaplayer.dropped";
		public static final String MIME_TYPE_AUDIO = "android.media.mediaplayer.audio.mime";
		public static final String CODEC_AUDIO = "android.media.mediaplayer.audio.codec";
		public static final String DURATION = "android.media.mediaplayer.durationMs";
		public static final String PLAYING = "android.media.mediaplayer.playingMs";
		public static final String ERRORS = "android.media.mediaplayer.err";
		public static final String ERROR_CODE = "android.media.mediaplayer.errcode";

	}
}
