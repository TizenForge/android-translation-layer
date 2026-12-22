package android.os;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class DropBoxManager {
	public static final String ACTION_DROPBOX_ENTRY_ADDED = "android.intent.action.DROPBOX_ENTRY_ADDED";
	public static final String EXTRA_TAG = "tag";
	public static final String EXTRA_TIME = "time";
	public static final String EXTRA_DROPPED_COUNT = "android.os.extra.DROPPED_COUNT";
	public static final int IS_EMPTY = 1;
	public static final int IS_TEXT = 2;
	public static final int IS_GZIPPED = 4;

	public static class Entry implements Closeable {
		private final String tag;
		private final long millis;
		private final byte[] data;
		private final int flags;

		public Entry(String tag, long millis) {
			this(tag, millis, (byte[]) null, IS_EMPTY);
		}

		public Entry(String tag, long millis, String text) {
			this(tag, millis, text.getBytes(StandardCharsets.UTF_8), IS_TEXT);
		}

		public Entry(String tag, long millis, byte[] data, int flags) {
			if (tag == null)
				throw new NullPointerException("tag == null");
			if (((flags & IS_EMPTY) != 0) != (data == null))
				throw new IllegalArgumentException("Bad flags: " + flags);
			this.tag = tag;
			this.millis = millis;
			this.data = data;
			this.flags = flags;
		}

		public void close() {}

		public String getTag() {
			return tag;
		}

		public long getTimeMillis() {
			return millis;
		}

		public int getFlags() {
			return flags & ~IS_GZIPPED;
		}

		public String getText(int maxBytes) {
			if ((flags & IS_TEXT) == 0 || data == null)
				return null;
			return new String(data, 0, Math.min(maxBytes, data.length), StandardCharsets.UTF_8);
		}

		public InputStream getInputStream() throws IOException {
			return data == null ? null : new ByteArrayInputStream(data);
		}
	}

	public void addText(String tag, String data) {}

	public void addData(String tag, byte[] data, int flags) {
		if (data == null)
			throw new NullPointerException("data == null");
	}

	public boolean isTagEnabled(String tag) {
		return true;
	}

	public Entry getNextEntry(String tag, long msec) {
		throw new SecurityException("DropBoxManagerService: Neither user " + Process.myUid() + " nor current process has android.permission.READ_LOGS.");
	}
}
