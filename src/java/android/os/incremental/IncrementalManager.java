package android.os.incremental;

import java.io.FileDescriptor;

/** The TV has no incremental file system. */
public final class IncrementalManager {
	private IncrementalManager() {}

	public static boolean isIncrementalFileFd(FileDescriptor fd) {
		return false;
	}
}
