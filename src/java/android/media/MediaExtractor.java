package android.media;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.metrics.LogSessionId;
import android.net.Uri;
import android.os.PersistableBundle;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class MediaExtractor {

	public static final int SEEK_TO_PREVIOUS_SYNC = 0;
	public static final int SEEK_TO_NEXT_SYNC = 1;
	public static final int SEEK_TO_CLOSEST_SYNC = 2;
	public static final int SAMPLE_FLAG_SYNC = 1;
	public static final int SAMPLE_FLAG_ENCRYPTED = 2;
	public static final int SAMPLE_FLAG_PARTIAL_FRAME = 4;

	private static final byte[] START_CODE = {0, 0, 0, 1};

	private static final class Box {
		final int type;
		final ByteBuffer body;

		Box(int type, ByteBuffer body) {
			this.type = type;
			this.body = body;
		}
	}

	private static final class Track {
		MediaFormat format;
		int nalLengthSize;
		long[] offsets;
		int[] sizes;
		long[] decodeTimes;
		long[] times;
		boolean[] sync;
		int next;
		boolean selected;
	}

	private final List<Track> tracks = new ArrayList<>();
	boolean atlHasVideoTrack;
	private Source file;
	private long baseOffset;
	private byte[] scratch = new byte[0];
	/* If this is not null, all tracks and samples come from it, and "tracks" is empty. */
	private AvDemuxer demuxer;
	private Map<UUID, byte[]> pssh;
	private int unknownTracks;
	private LogSessionId logSessionId = LogSessionId.LOG_SESSION_ID_NONE;

	public static final class MetricsConstants {
		private MetricsConstants() {}

		public static final String FORMAT = "android.media.mediaextractor.fmt";
		public static final String MIME_TYPE = "android.media.mediaextractor.mime";
		public static final String TRACKS = "android.media.mediaextractor.ntrk";
	}

	public MediaExtractor() {}

	public final void setDataSource(MediaDataSource dataSource) throws IOException {
		if (dataSource == null)
			throw new IllegalArgumentException("null data source");
		open(new DataSource(dataSource), 0, Long.MAX_VALUE);
	}

	public final void setDataSource(AssetFileDescriptor afd) throws IOException {
		Objects.requireNonNull(afd);
		if (afd.getDeclaredLength() < 0)
			setDataSource(afd.getFileDescriptor());
		else
			setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getDeclaredLength());
	}

	public final void setDataSource(String path) throws IOException {
		setDataSource(path, null);
	}

	public final void setDataSource(String path, Map<String, String> headers) throws IOException {
		if (path.startsWith("http://") || path.startsWith("https://"))
			open(new HttpSource(path, headers), 0, Long.MAX_VALUE);
		else
			open(new FileSource(new File(path.startsWith("file://") ? Uri.parse(path).getPath() : path)), 0, Long.MAX_VALUE);
	}

	public final void setDataSource(Context context, Uri uri, Map<String, String> headers) throws IOException {
		String scheme = uri.getScheme();
		if (scheme == null || scheme.equals("file")) {
			setDataSource(uri.getPath());
			return;
		}
		AssetFileDescriptor fd = null;
		try {
			fd = context.getContentResolver().openAssetFileDescriptor(uri, "r");
			if (fd == null)
				return;
			if (fd.getDeclaredLength() < 0)
				setDataSource(fd.getFileDescriptor());
			else
				setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getDeclaredLength());
			return;
		} catch (SecurityException ex) {
		} catch (IOException ex) {
		} finally {
			if (fd != null)
				fd.close();
		}
		setDataSource(uri.toString(), headers);
	}

	public final void setDataSource(FileDescriptor fd) throws IOException {
		setDataSource(fd, 0, Long.MAX_VALUE);
	}

	public final void setDataSource(FileDescriptor fd, long offset, long length) throws IOException {
		int number;
		try {
			number = (Integer)FileDescriptor.class.getMethod("getInt$").invoke(fd);
		} catch (ReflectiveOperationException e) {
			throw new IOException(e);
		}
		open(new FileSource(new File("/proc/self/fd/" + number)), offset, length);
	}

	private interface Source {
		long length() throws IOException;
		void read(long position, byte[] buffer, int offset, int count) throws IOException;
		int readSome(long position, byte[] buffer, int offset, int count) throws IOException;
		void close() throws IOException;
	}

	private static final class FileSource implements Source {
		private final RandomAccessFile file;

		FileSource(File source) throws IOException {
			file = new RandomAccessFile(source, "r");
		}

		public long length() throws IOException {
			return file.length();
		}

		public void read(long position, byte[] buffer, int offset, int count) throws IOException {
			file.seek(position);
			file.readFully(buffer, offset, count);
		}

		public int readSome(long position, byte[] buffer, int offset, int count) throws IOException {
			file.seek(position);
			return file.read(buffer, offset, count);
		}

		public void close() throws IOException {
			file.close();
		}
	}

	private static final class DataSource implements Source {
		private final MediaDataSource source;

		DataSource(MediaDataSource source) {
			this.source = source;
		}

		public long length() throws IOException {
			return source.getSize();
		}

		public void read(long position, byte[] buffer, int offset, int count) throws IOException {
			while (count > 0) {
				int n = readSome(position, buffer, offset, count);
				if (n <= 0)
					throw new IOException("no data at " + position);
				position += n;
				offset += n;
				count -= n;
			}
		}

		public int readSome(long position, byte[] buffer, int offset, int count) throws IOException {
			int n = source.readAt(position, buffer, offset, count);
			if (n < -1 || n > count)
				throw new IOException("the data source returned " + n);
			return n;
		}

		public void close() throws IOException {
			source.close();
		}
	}

	/* A part of a source, which starts at position 0. */
	private static final class Part implements AvDemuxer.Source {
		private final Source source;
		private final long start;
		private final long length;

		Part(Source source, long start, long length) {
			this.source = source;
			this.start = start;
			this.length = length;
		}

		public long length() {
			return length;
		}

		public int readSome(long position, byte[] buffer, int offset, int count) throws IOException {
			return source.readSome(start + position, buffer, offset, count);
		}
	}

	/* Reads an HTTP source in ranges. It keeps a window of the stream in memory,
	   and it opens a new range only when a read is outside the window or far ahead of it. */
	private static final class HttpSource implements Source {
		private static final int WINDOW = 8 << 20;
		private static final int SKIP = 2 << 20;
		private final String url;
		private final Map<String, String> headers;
		private long length = -1;
		private HttpURLConnection connection;
		private InputStream stream;
		private long streamPosition;
		private final byte[] window = new byte[WINDOW];
		private long windowStart;
		private int windowLength;

		HttpSource(String url, Map<String, String> headers) throws IOException {
			this.url = url;
			this.headers = headers;
			connect(0);
		}

		private void connect(long position) throws IOException {
			disconnect();
			connection = (HttpURLConnection)new URL(url).openConnection();
			if (headers != null) {
				for (Map.Entry<String, String> header : headers.entrySet())
					connection.setRequestProperty(header.getKey(), header.getValue());
			}
			connection.setRequestProperty("Range", "bytes=" + position + "-");
			int code = connection.getResponseCode();
			if (code / 100 != 2)
				throw new IOException("HTTP " + code + " for " + url);
			stream = connection.getInputStream();
			streamPosition = 0;
			if (code == 206) {
				streamPosition = position;
				String range = connection.getHeaderField("Content-Range");
				int slash = range != null ? range.lastIndexOf('/') : -1;
				if (length < 0 && slash >= 0 && !range.endsWith("*"))
					length = Long.parseLong(range.substring(slash + 1).trim());
			} else if (length < 0) {
				length = connection.getContentLengthLong();
			}
			windowStart = streamPosition;
			windowLength = 0;
		}

		private void disconnect() {
			if (connection != null)
				connection.disconnect();
			connection = null;
			stream = null;
		}

		private boolean more() throws IOException {
			if (windowLength == WINDOW) {
				int drop = WINDOW / 2;
				System.arraycopy(window, drop, window, 0, WINDOW - drop);
				windowStart += drop;
				windowLength -= drop;
			}
			int n = stream.read(window, windowLength, WINDOW - windowLength);
			if (n < 0)
				return false;
			windowLength += n;
			streamPosition += n;
			return true;
		}

		private void fill(long end) throws IOException {
			while (windowStart + windowLength < end) {
				if (!more())
					throw new IOException("end of stream at " + (windowStart + windowLength) + " in " + url);
			}
		}

		public long length() {
			return length;
		}

		public void read(long position, byte[] buffer, int offset, int count) throws IOException {
			while (count > 0) {
				long windowEnd = windowStart + windowLength;
				if (position < windowStart || position > windowEnd + SKIP)
					connect(position);
				int part = Math.min(count, WINDOW / 2);
				fill(position + part);
				System.arraycopy(window, (int)(position - windowStart), buffer, offset, part);
				position += part;
				offset += part;
				count -= part;
			}
		}

		public int readSome(long position, byte[] buffer, int offset, int count) throws IOException {
			if (position < windowStart || position > windowStart + windowLength + SKIP)
				connect(position);
			while (windowStart + windowLength <= position) {
				if (!more())
					return -1;
			}
			int part = (int)Math.min(count, windowStart + windowLength - position);
			System.arraycopy(window, (int)(position - windowStart), buffer, offset, part);
			return part;
		}

		public void close() {
			disconnect();
		}
	}

	private void open(Source source, long offset, long length) throws IOException {
		if (file != null)
			throw new IOException("the extractor has a data source");
		boolean opened = false;
		try {
			file = source;
			baseOffset = offset;
			long sourceLength = file.length() < 0 ? Long.MAX_VALUE : file.length();
			long end = length == Long.MAX_VALUE ? sourceLength : Math.min(sourceLength, offset + length);
			parse(offset, end);
			if (tracks.isEmpty() || unknownTracks > 0)
				demuxer = AvDemuxer.open(new Part(source, offset, end == Long.MAX_VALUE ? -1 : end - offset));
			if (demuxer != null)
				tracks.clear();
			else if (tracks.isEmpty())
				throw new IOException("no known track in " + source);
			opened = true;
		} finally {
			if (!opened)
				release();
		}
	}

	/* Finds the tracks of an MP4 file. Another file gives no track. */
	private void parse(long offset, long end) throws IOException {
		long pos = offset;
		byte[] boxHeader = new byte[16];
		while (pos + 8 <= end) {
			file.read(pos, boxHeader, 0, 8);
			ByteBuffer b = ByteBuffer.wrap(boxHeader);
			long size = b.getInt() & 0xffffffffL;
			int type = b.getInt();
			int header = 8;
			if (size == 1) {
				file.read(pos + 8, boxHeader, 8, 8);
				size = b.getLong();
				header = 16;
			} else if (size == 0) {
				size = end - pos;
			}
			if (size < header)
				break;
			if (pos == offset && type != fourcc("ftyp") && type != fourcc("moov") && type != fourcc("mdat") && type != fourcc("free") && type != fourcc("skip") && type != fourcc("wide") && type != fourcc("uuid") && type != fourcc("styp"))
				return;
			if (type == fourcc("moov") && size - header <= end - pos) {
				byte[] moov = new byte[(int)(size - header)];
				file.read(pos + header, moov, 0, moov.length);
				parseMoov(ByteBuffer.wrap(moov));
				break;
			}
			pos += size;
		}
	}

	private static int fourcc(String name) {
		return (name.charAt(0) << 24) | (name.charAt(1) << 16) | (name.charAt(2) << 8) | name.charAt(3);
	}

	private static List<Box> boxes(ByteBuffer data) {
		List<Box> list = new ArrayList<>();
		ByteBuffer b = data.duplicate();
		while (b.remaining() >= 8) {
			int start = b.position();
			long size = b.getInt() & 0xffffffffL;
			int type = b.getInt();
			int header = 8;
			if (size == 1) {
				size = b.getLong();
				header = 16;
			} else if (size == 0) {
				size = b.limit() - start;
			}
			if (size < header || start + size > b.limit())
				break;
			ByteBuffer body = b.duplicate();
			body.position(start + header);
			body.limit((int)(start + size));
			list.add(new Box(type, body.slice()));
			b.position((int)(start + size));
		}
		return list;
	}

	private static ByteBuffer child(ByteBuffer data, String name) {
		if (data == null)
			return null;
		int type = fourcc(name);
		for (Box box : boxes(data)) {
			if (box.type == type)
				return box.body;
		}
		return null;
	}

	private void parseMoov(ByteBuffer moov) {
		for (Box box : boxes(moov)) {
			if (box.type == fourcc("pssh"))
				addPssh(box.body);
			// The samples of a fragmented file are not in this box.
			if (box.type == fourcc("mvex"))
				unknownTracks++;
			if (box.type != fourcc("trak"))
				continue;
			Track track;
			try {
				track = parseTrak(box.body);
			} catch (BufferUnderflowException | IllegalArgumentException | IndexOutOfBoundsException e) {
				track = null;
			}
			if (track != null)
				tracks.add(track);
			else if (isMedia(box.body))
				unknownTracks++;
		}
	}

	private static boolean isMedia(ByteBuffer trak) {
		ByteBuffer hdlr = child(child(trak, "mdia"), "hdlr");
		if (hdlr == null || hdlr.limit() < 12)
			return false;
		int type = hdlr.getInt(8);
		return type == fourcc("vide") || type == fourcc("soun");
	}

	private void addPssh(ByteBuffer box) {
		if (box.remaining() < 24)
			return;
		int version = box.get() & 0xff;
		box.position(4);
		UUID uuid = new UUID(box.getLong(), box.getLong());
		if (version > 0) {
			long keys = box.getInt() & 0xffffffffL;
			if (keys * 16 + 4 > box.remaining())
				return;
			box.position(box.position() + (int)keys * 16);
		}
		int size = box.getInt();
		if (size < 0 || size > box.remaining())
			return;
		byte[] data = new byte[size];
		box.get(data);
		if (pssh == null)
			pssh = new LinkedHashMap<>();
		pssh.put(uuid, data);
	}

	public Map<UUID, byte[]> getPsshInfo() {
		return pssh == null ? null : new LinkedHashMap<>(pssh);
	}

	public DrmInitData getDrmInitData() {
		if (pssh == null)
			return null;
		final DrmInitData.SchemeInitData[] schemes = new DrmInitData.SchemeInitData[pssh.size()];
		int n = 0;
		for (Map.Entry<UUID, byte[]> entry : pssh.entrySet())
			schemes[n++] = new DrmInitData.SchemeInitData(entry.getKey(), "cenc", entry.getValue());
		return new DrmInitData() {
			@Override
			public SchemeInitData get(UUID uuid) {
				for (SchemeInitData scheme : schemes) {
					if (scheme.uuid.equals(uuid))
						return scheme;
				}
				return null;
			}

			@Override
			public int getSchemeInitDataCount() {
				return schemes.length;
			}

			@Override
			public SchemeInitData getSchemeInitDataAt(int index) {
				return schemes[index];
			}
		};
	}

	public List<AudioPresentation> getAudioPresentations(int trackIndex) {
		return Collections.emptyList();
	}

	public PersistableBundle getMetrics() {
		PersistableBundle metrics = new PersistableBundle();
		metrics.putInt(MetricsConstants.TRACKS, getTrackCount());
		return metrics;
	}

	public void setLogSessionId(LogSessionId id) {
		logSessionId = Objects.requireNonNull(id);
	}

	public LogSessionId getLogSessionId() {
		return logSessionId;
	}

	private static long readVersioned(ByteBuffer b, int version) {
		return version == 1 ? b.getLong() : b.getInt() & 0xffffffffL;
	}

	private Track parseTrak(ByteBuffer trak) {
		ByteBuffer mdia = child(trak, "mdia");
		ByteBuffer mdhd = child(mdia, "mdhd");
		ByteBuffer hdlr = child(mdia, "hdlr");
		ByteBuffer stbl = child(child(mdia, "minf"), "stbl");
		ByteBuffer stsd = child(stbl, "stsd");
		if (hdlr != null && hdlr.limit() >= 12 && hdlr.getInt(8) == fourcc("vide"))
			atlHasVideoTrack = true;
		if (mdhd == null || hdlr == null || stsd == null)
			return null;
		int version = mdhd.get() & 0xff;
		mdhd.position(4 + (version == 1 ? 16 : 8));
		long timescale = mdhd.getInt() & 0xffffffffL;
		long duration = readVersioned(mdhd, version);
		if (timescale == 0)
			return null;

		stsd.position(8);
		List<Box> entries = boxes(stsd);
		if (entries.isEmpty())
			return null;
		Box entry = entries.get(0);
		Track track = new Track();
		long durationUs = duration * 1000000 / timescale;
		if (entry.type == fourcc("avc1") || entry.type == fourcc("avc3")) {
			ByteBuffer b = entry.body;
			b.position(24);
			int width = b.getShort() & 0xffff;
			int height = b.getShort() & 0xffff;
			b.position(78);
			ByteBuffer avcc = child(b.slice(), "avcC");
			if (avcc == null)
				return null;
			avcc.position(4);
			track.nalLengthSize = (avcc.get() & 3) + 1;
			int spsCount = avcc.get() & 0x1f;
			ByteBuffer sps = parameterSets(avcc, spsCount);
			int ppsCount = avcc.get() & 0xff;
			ByteBuffer pps = parameterSets(avcc, ppsCount);
			track.format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
			track.format.setByteBuffer("csd-0", sps);
			track.format.setByteBuffer("csd-1", pps);
		} else if (entry.type == fourcc("mp4a")) {
			ByteBuffer b = entry.body;
			b.position(16);
			int channels = b.getShort() & 0xffff;
			b.position(24);
			int sampleRate = (b.getInt() >>> 16) & 0xffff;
			b.position(28);
			byte[] config = decoderConfig(child(b.slice(), "esds"));
			if (config == null)
				return null;
			track.format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels);
			track.format.setByteBuffer("csd-0", ByteBuffer.wrap(config));
		} else {
			return null;
		}
		track.format.setLong(MediaFormat.KEY_DURATION, durationUs);
		if (!sampleTable(track, stbl, timescale, editOffset(trak)))
			return null;
		int max = 0;
		for (int size : track.sizes)
			max = Math.max(max, size);
		track.format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, max * 2 + 1024);
		return track;
	}

	private static ByteBuffer parameterSets(ByteBuffer avcc, int count) {
		ByteBuffer out = ByteBuffer.allocate(avcc.remaining() + count * 4);
		for (int i = 0; i < count; i++) {
			int length = avcc.getShort() & 0xffff;
			byte[] unit = new byte[length];
			avcc.get(unit);
			out.put(START_CODE).put(unit);
		}
		out.flip();
		return out;
	}

	private static int descriptorLength(ByteBuffer b) {
		int length = 0;
		for (int i = 0; i < 4; i++) {
			int c = b.get() & 0xff;
			length = (length << 7) | (c & 0x7f);
			if ((c & 0x80) == 0)
				break;
		}
		return length;
	}

	private static byte[] decoderConfig(ByteBuffer esds) {
		if (esds == null)
			return null;
		esds.position(4);
		while (esds.remaining() > 2) {
			int tag = esds.get() & 0xff;
			int length = descriptorLength(esds);
			if (tag == 3) {
				esds.getShort();
				int flags = esds.get() & 0xff;
				if ((flags & 0x80) != 0)
					esds.getShort();
				if ((flags & 0x40) != 0)
					esds.position(esds.position() + (esds.get() & 0xff));
				if ((flags & 0x20) != 0)
					esds.getShort();
			} else if (tag == 4) {
				esds.position(esds.position() + 13);
			} else if (tag == 5) {
				byte[] config = new byte[length];
				esds.get(config);
				return config;
			} else {
				esds.position(esds.position() + length);
			}
		}
		return null;
	}

	private static long editOffset(ByteBuffer trak) {
		ByteBuffer elst = child(child(trak, "edts"), "elst");
		if (elst == null)
			return 0;
		int version = elst.get() & 0xff;
		elst.position(4);
		int count = elst.getInt();
		for (int i = 0; i < count; i++) {
			readVersioned(elst, version);
			long mediaTime = version == 1 ? elst.getLong() : elst.getInt();
			elst.getInt();
			if (mediaTime >= 0)
				return mediaTime;
		}
		return 0;
	}

	private static boolean sampleTable(Track track, ByteBuffer stbl, long timescale, long editOffset) {
		ByteBuffer stsz = child(stbl, "stsz");
		ByteBuffer stts = child(stbl, "stts");
		ByteBuffer stsc = child(stbl, "stsc");
		ByteBuffer stco = child(stbl, "stco");
		ByteBuffer co64 = child(stbl, "co64");
		if (stsz == null || stts == null || stsc == null || (stco == null && co64 == null))
			return false;
		stsz.position(4);
		int fixedSize = stsz.getInt();
		int count = stsz.getInt();
		track.sizes = new int[count];
		for (int i = 0; i < count; i++)
			track.sizes[i] = fixedSize != 0 ? fixedSize : stsz.getInt();

		long[] decode = new long[count];
		stts.position(4);
		int entries = stts.getInt();
		long time = 0;
		int n = 0;
		for (int e = 0; e < entries && n < count; e++) {
			int samples = stts.getInt();
			int delta = stts.getInt();
			for (int i = 0; i < samples && n < count; i++) {
				decode[n++] = time;
				time += delta;
			}
		}
		long[] composition = new long[count];
		ByteBuffer ctts = child(stbl, "ctts");
		if (ctts != null) {
			ctts.position(4);
			entries = ctts.getInt();
			n = 0;
			for (int e = 0; e < entries && n < count; e++) {
				int samples = ctts.getInt();
				int offset = ctts.getInt();
				for (int i = 0; i < samples && n < count; i++)
					composition[n++] = offset;
			}
		}
		track.decodeTimes = new long[count];
		track.times = new long[count];
		for (int i = 0; i < count; i++) {
			track.decodeTimes[i] = (decode[i] - editOffset) * 1000000 / timescale;
			track.times[i] = (decode[i] + composition[i] - editOffset) * 1000000 / timescale;
		}

		track.sync = new boolean[count];
		ByteBuffer stss = child(stbl, "stss");
		if (stss == null) {
			java.util.Arrays.fill(track.sync, true);
		} else {
			stss.position(4);
			entries = stss.getInt();
			for (int e = 0; e < entries; e++) {
				int sample = stss.getInt() - 1;
				if (sample >= 0 && sample < count)
					track.sync[sample] = true;
			}
		}

		long[] chunks;
		if (stco != null) {
			stco.position(4);
			chunks = new long[stco.getInt()];
			for (int i = 0; i < chunks.length; i++)
				chunks[i] = stco.getInt() & 0xffffffffL;
		} else {
			co64.position(4);
			chunks = new long[co64.getInt()];
			for (int i = 0; i < chunks.length; i++)
				chunks[i] = co64.getLong();
		}
		stsc.position(4);
		entries = stsc.getInt();
		int[] firstChunk = new int[entries];
		int[] perChunk = new int[entries];
		for (int e = 0; e < entries; e++) {
			firstChunk[e] = stsc.getInt();
			perChunk[e] = stsc.getInt();
			stsc.getInt();
		}
		track.offsets = new long[count];
		n = 0;
		int e = 0;
		for (int chunk = 1; chunk <= chunks.length && n < count; chunk++) {
			while (e + 1 < entries && firstChunk[e + 1] <= chunk)
				e++;
			long offset = chunks[chunk - 1];
			for (int i = 0; i < (entries > 0 ? perChunk[e] : 0) && n < count; i++) {
				track.offsets[n] = offset;
				offset += track.sizes[n];
				n++;
			}
		}
		return n == count;
	}

	public final int getTrackCount() {
		return demuxer != null ? demuxer.count() : tracks.size();
	}

	private void checkIndex(int index) {
		if (index < 0 || index >= getTrackCount())
			throw new IllegalArgumentException("no track " + index);
	}

	public MediaFormat getTrackFormat(int index) {
		checkIndex(index);
		return demuxer != null ? demuxer.format(index) : tracks.get(index).format;
	}

	public void selectTrack(int index) {
		checkIndex(index);
		if (demuxer != null)
			demuxer.select(index, true);
		else
			tracks.get(index).selected = true;
	}

	public void unselectTrack(int index) {
		checkIndex(index);
		if (demuxer != null)
			demuxer.select(index, false);
		else
			tracks.get(index).selected = false;
	}

	private Track current() {
		Track best = null;
		for (Track track : tracks) {
			if (!track.selected || track.next >= track.sizes.length)
				continue;
			if (best == null || track.decodeTimes[track.next] < best.decodeTimes[best.next])
				best = track;
		}
		return best;
	}

	public void seekTo(long timeUs, int mode) {
		if (demuxer != null) {
			demuxer.seek(timeUs, mode);
			return;
		}
		for (Track track : tracks) {
			if (!track.selected)
				continue;
			int before = -1, after = -1;
			for (int i = 0; i < track.sizes.length; i++) {
				if (!track.sync[i])
					continue;
				if (track.times[i] <= timeUs)
					before = i;
				else if (after < 0)
					after = i;
			}
			int chosen;
			if (mode == SEEK_TO_NEXT_SYNC)
				chosen = after >= 0 ? after : track.sizes.length;
			else if (mode == SEEK_TO_CLOSEST_SYNC && after >= 0 && (before < 0 || track.times[after] - timeUs < timeUs - track.times[before]))
				chosen = after;
			else
				chosen = before >= 0 ? before : Math.max(after, 0);
			track.next = chosen;
		}
	}

	public boolean advance() {
		if (demuxer != null)
			return demuxer.advance();
		Track track = current();
		if (track == null)
			return false;
		track.next++;
		return current() != null;
	}

	public int readSampleData(ByteBuffer buffer, int offset) {
		if (demuxer != null)
			return demuxer.read(buffer, offset);
		Track track = current();
		if (track == null)
			return -1;
		int size = track.sizes[track.next];
		if (scratch.length < size)
			scratch = new byte[size];
		try {
			file.read(baseOffset + track.offsets[track.next], scratch, 0, size);
		} catch (IOException e) {
			return -1;
		}
		buffer.clear();
		buffer.position(offset);
		if (track.nalLengthSize == 0) {
			buffer.put(scratch, 0, size);
		} else {
			int at = 0;
			while (at + track.nalLengthSize <= size) {
				int length = 0;
				for (int i = 0; i < track.nalLengthSize; i++)
					length = (length << 8) | (scratch[at + i] & 0xff);
				at += track.nalLengthSize;
				length = Math.min(length, size - at);
				buffer.put(START_CODE).put(scratch, at, length);
				at += length;
			}
		}
		int written = buffer.position() - offset;
		buffer.limit(offset + written);
		buffer.position(offset);
		return written;
	}

	public int getSampleTrackIndex() {
		if (demuxer != null)
			return demuxer.track();
		Track track = current();
		return track == null ? -1 : tracks.indexOf(track);
	}

	public long getSampleTime() {
		if (demuxer != null)
			return demuxer.time();
		Track track = current();
		return track == null ? -1 : track.times[track.next];
	}

	public long getSampleSize() {
		if (demuxer != null)
			return demuxer.size();
		Track track = current();
		return track == null ? -1 : track.sizes[track.next];
	}

	public int getSampleFlags() {
		if (demuxer != null)
			return demuxer.track() < 0 ? -1 : demuxer.sync() ? SAMPLE_FLAG_SYNC : 0;
		Track track = current();
		return track == null ? -1 : (track.sync[track.next] ? SAMPLE_FLAG_SYNC : 0);
	}

	/* The extractor gives no encrypted sample. */
	public boolean getSampleCryptoInfo(MediaCodec.CryptoInfo info) {
		return false;
	}

	public long getCachedDuration() {
		return -1;
	}

	public boolean hasCacheReachedEndOfStream() {
		return true;
	}

	public final void release() {
		if (demuxer != null)
			demuxer.close();
		demuxer = null;
		try {
			if (file != null)
				file.close();
		} catch (IOException e) {
		}
		file = null;
		tracks.clear();
	}
}
