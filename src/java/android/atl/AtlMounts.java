package android.atl;

import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Slog;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.nio.charset.StandardCharsets;
import libcore.io.ForwardingOs;
import libcore.io.Libcore;
import libcore.io.Os;

/**
 * Shows each USB drive of Tizen in /proc/mounts also as a FUSE mount, as Android shows its public volumes.
 * Apps such as VLC find drives only in /proc/mounts and accept only the devices that Android uses.
 */
public final class AtlMounts extends ForwardingOs {
	private static final String TAG = "AtlMounts";
	public static final String FUSE_DEVICE = "/dev/fuse";

	private AtlMounts(Os os) {
		super(os);
	}

	public static void install() {
		Os os = Libcore.getOs();
		if (!(os instanceof AtlMounts))
			Libcore.compareAndSetOs(os, new AtlMounts(os));
	}

	@Override
	public FileDescriptor open(String path, int flags, int mode) throws ErrnoException {
		FileDescriptor fd = super.open(path, flags, mode);
		if ((flags & OsConstants.O_ACCMODE) != OsConstants.O_RDONLY || !(path.equals("/proc/mounts") || path.equals("/proc/self/mounts")))
			return fd;
		try {
			byte[] text = androidView(read(fd));
			FileDescriptor view = super.memfd_create("mounts", OsConstants.MFD_CLOEXEC);
			for (int done = 0; done < text.length;)
				done += super.write(view, text, done, text.length - done);
			super.lseek(view, 0, OsConstants.SEEK_SET);
			super.close(fd);
			return view;
		} catch (ErrnoException | java.io.InterruptedIOException e) {
			Slog.w(TAG, "no Android view of " + path + ": " + e);
			super.lseek(fd, 0, OsConstants.SEEK_SET);
			return fd;
		}
	}

	private byte[] read(FileDescriptor fd) throws ErrnoException, java.io.InterruptedIOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		int count;
		while ((count = super.read(fd, buffer, 0, buffer.length)) > 0)
			out.write(buffer, 0, count);
		return out.toByteArray();
	}

	private static byte[] androidView(byte[] mounts) {
		String root = System.getProperty(AtlExternalStorageProvider.USB_ROOT_PROPERTY, "/opt/media") + "/USBDrive";
		StringBuilder view = new StringBuilder();
		for (String line : new String(mounts, StandardCharsets.UTF_8).split("\n")) {
			if (line.isEmpty())
				continue;
			view.append(line).append('\n');
			String[] fields = line.split(" ");
			if (fields.length > 1 && fields[1].startsWith(root) && fields[1].indexOf('/', root.length()) < 0)
				view.append(FUSE_DEVICE).append(' ').append(fields[1]).append(" fuse rw,nosuid,nodev,noexec,relatime,user_id=0,group_id=0,allow_other 0 0\n");
		}
		return view.toString().getBytes(StandardCharsets.UTF_8);
	}
}
