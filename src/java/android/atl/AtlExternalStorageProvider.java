package android.atl;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class AtlExternalStorageProvider extends ContentProvider {
	public static final String AUTHORITY = DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY;
	public static final String ROOT_ID_PRIMARY = "primary";
	public static final String USB_ROOT_PROPERTY = "atltv.usb_root";
	public static final String ATL_PRIVATE_DIR = "no_backup/.atl";
	private static final String MIME_TYPE_DEFAULT = "application/octet-stream";

	private static final String[] DEFAULT_DOCUMENT_PROJECTION = {
		Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
		Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE,
	};

	public static final class Root {
		public final String id;
		public final String title;
		public final File dir;
		public final boolean usb;

		Root(String id, String title, File dir, boolean usb) {
			this.id = id;
			this.title = title;
			this.dir = dir;
			this.usb = usb;
		}
	}

	private static File canonical(File file) {
		try {
			return file.getCanonicalFile();
		} catch (IOException e) {
			return file.getAbsoluteFile();
		}
	}

	public static File getPrimaryDir() {
		return canonical(Environment.getExternalStorageDirectory());
	}

	// Tizen mounts USB storage as /opt/media/USBDrive*; atltv.usb_root moves the folder for tests.
	public static List<Root> getRoots() {
		List<Root> roots = new ArrayList<Root>();
		roots.add(new Root(ROOT_ID_PRIMARY, "Shared storage", getPrimaryDir(), false));
		File[] mounts = new File(System.getProperty(USB_ROOT_PROPERTY, "/opt/media")).listFiles();
		if (mounts != null) {
			java.util.Arrays.sort(mounts);
			for (File mount : mounts) {
				if (mount.getName().startsWith("USBDrive") && mount.isDirectory()) {
					File dir = canonical(mount);
					String uuid = fsUuid(dir);
					roots.add(new Root(uuid != null ? uuid : mount.getName(), mount.getName(), dir, true));
				}
			}
		}
		return roots;
	}

	private static String fsUuid(File mount) {
		String device = null;
		try {
			BufferedReader reader = new BufferedReader(new FileReader("/proc/self/mounts"));
			try {
				String line;
				while ((line = reader.readLine()) != null) {
					String[] fields = line.split(" ");
					if (fields.length > 1 && fields[1].replace("\\040", " ").equals(mount.getPath()))
						device = fields[0];
				}
			} finally {
				reader.close();
			}
		} catch (IOException e) {
			return null;
		}
		if (device == null || !device.startsWith("/dev/"))
			return null;
		File[] uuids = new File("/dev/disk/by-uuid").listFiles();
		if (uuids == null)
			return null;
		File dev = canonical(new File(device));
		for (File uuid : uuids)
			if (canonical(uuid).equals(dev))
				return uuid.getName();
		return null;
	}

	private static boolean contains(File dir, File file) {
		String dirPath = dir.getPath();
		String filePath = file.getPath();
		if (dirPath.equals(filePath))
			return true;
		return filePath.startsWith(dirPath.endsWith("/") ? dirPath : dirPath + "/");
	}

	public static Root getRootForDocId(String docId) throws FileNotFoundException {
		return getRootForDocId(getRoots(), docId);
	}

	public static Root getRootForDocId(List<Root> roots, String docId) throws FileNotFoundException {
		int split = docId.indexOf(':', 1);
		if (split < 0)
			throw new FileNotFoundException("No root for " + docId);
		String tag = docId.substring(0, split);
		for (Root root : roots)
			if (root.id.equals(tag))
				return root;
		throw new FileNotFoundException("No root for " + tag);
	}

	public static String getDocIdForFile(File file) throws FileNotFoundException {
		return getDocIdForFile(getRoots(), file);
	}

	private static Root mostSpecificRoot(List<Root> roots, File file) {
		Root best = null;
		for (Root root : roots)
			if (contains(root.dir, file) && (best == null || root.dir.getPath().length() > best.dir.getPath().length()))
				best = root;
		return best;
	}

	public static String getDocIdForFile(List<Root> roots, File file) throws FileNotFoundException {
		file = file.getAbsoluteFile();
		Root best = mostSpecificRoot(roots, file);
		if (best == null) {
			file = canonical(file);
			best = mostSpecificRoot(roots, file);
		}
		if (best == null)
			throw new FileNotFoundException("Failed to find root that contains " + file);
		String rootPath = best.dir.getPath();
		String path = file.getPath();
		if (rootPath.equals(path))
			path = "";
		else
			path = path.substring(rootPath.endsWith("/") ? rootPath.length() : rootPath.length() + 1);
		return best.id + ':' + path;
	}

	public static File getFileForDocId(String docId) throws FileNotFoundException {
		return getFileForDocId(getRoots(), docId);
	}

	public static File getFileForDocId(List<Root> roots, String docId) throws FileNotFoundException {
		Root root = getRootForDocId(roots, docId);
		String path = docId.substring(docId.indexOf(':', 1) + 1);
		File target = canonical(new File(root.dir, path));
		if (!contains(root.dir, target))
			throw new FileNotFoundException("Path " + path + " is not under " + root.dir);
		if (!target.exists())
			throw new FileNotFoundException("Missing file for " + docId + " at " + target);
		return target;
	}

	private static String getPathFromDocId(String docId) {
		String path = docId.substring(docId.indexOf(':', 1) + 1);
		return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
	}

	public static boolean shouldBlockFromTree(List<Root> roots, String docId) {
		try {
			File dir = getFileForDocId(roots, docId);
			if (!dir.isDirectory() || getRootForDocId(roots, docId).usb)
				return false;
		} catch (FileNotFoundException e) {
			return false;
		}
		String path = getPathFromDocId(docId);
		return path.isEmpty() || path.equalsIgnoreCase(Environment.DIRECTORY_DOWNLOADS) || path.equalsIgnoreCase("Android");
	}

	private static boolean isUnder(String path, String dir) {
		return path.equalsIgnoreCase(dir) || path.regionMatches(true, 0, dir + "/", 0, dir.length() + 1);
	}

	public static boolean shouldHide(List<Root> roots, File file) {
		try {
			String docId = getDocIdForFile(roots, file);
			if (getRootForDocId(roots, docId).usb)
				return false;
			String path = getPathFromDocId(docId);
			return isUnder(path, "Android/data") || isUnder(path, "Android/obb") || isUnder(path, "Android/sandbox") || isUnder(path, ATL_PRIVATE_DIR);
		} catch (FileNotFoundException e) {
			return false;
		}
	}

	public static String getTypeForFile(File file) {
		if (file.isDirectory())
			return Document.MIME_TYPE_DIR;
		return getTypeForName(file.getName());
	}

	public static String getTypeForName(String name) {
		int lastDot = name.lastIndexOf('.');
		if (lastDot >= 0) {
			String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(lastDot + 1).toLowerCase());
			if (mime != null)
				return mime;
		}
		return MIME_TYPE_DEFAULT;
	}

	public static Uri buildDocumentUriMaybeUsingTree(Uri baseUri, String documentId) {
		if (DocumentsContract.isTreeUri(baseUri))
			return DocumentsContract.buildDocumentUriUsingTree(baseUri, documentId);
		return DocumentsContract.buildDocumentUri(AUTHORITY, documentId);
	}

	public static boolean isChildDocument(List<Root> roots, String parentDocId, String docId) {
		try {
			return contains(getFileForDocId(roots, parentDocId), getFileForDocId(roots, docId));
		} catch (IOException e) {
			throw new IllegalArgumentException("Failed to determine if " + docId + " is child of " + parentDocId + ": " + e);
		}
	}

	private static void enforceTree(List<Root> roots, Uri uri) {
		if (uri == null || !DocumentsContract.isTreeUri(uri))
			return;
		String parent = DocumentsContract.getTreeDocumentId(uri);
		String child = DocumentsContract.getDocumentId(uri);
		if (!parent.equals(child) && !isChildDocument(roots, parent, child))
			throw new SecurityException("Document " + child + " is not a descendant of " + parent);
	}

	private static void includeFile(List<Root> roots, MatrixCursor result, String docId, File file) throws FileNotFoundException {
		if (docId == null)
			docId = getDocIdForFile(roots, file);
		else
			file = getFileForDocId(roots, docId);
		String mimeType = getTypeForFile(file);
		boolean isDir = Document.MIME_TYPE_DIR.equals(mimeType);
		int flags = 0;
		if (file.canWrite()) {
			flags |= Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME | Document.FLAG_SUPPORTS_MOVE;
			flags |= isDir ? Document.FLAG_DIR_SUPPORTS_CREATE : Document.FLAG_SUPPORTS_WRITE;
			if (isDir && shouldBlockFromTree(roots, docId))
				flags |= Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE;
		}
		if (mimeType.startsWith("image/"))
			flags |= Document.FLAG_SUPPORTS_THUMBNAIL;
		if (isDir)
			flags |= Document.FLAG_SUPPORTS_METADATA;
		MatrixCursor.RowBuilder row = result.newRow();
		row.add(Document.COLUMN_DOCUMENT_ID, docId);
		row.add(Document.COLUMN_MIME_TYPE, mimeType);
		row.add(Document.COLUMN_FLAGS, flags);
		row.add(Document.COLUMN_DISPLAY_NAME, file.getName());
		long lastModified = file.lastModified();
		if (lastModified > 31536000000L)
			row.add(Document.COLUMN_LAST_MODIFIED, lastModified);
		row.add(Document.COLUMN_SIZE, file.length());
	}

	private static boolean isChildrenUri(Uri uri) {
		List<String> p = uri.getPathSegments();
		return (p.size() == 3 && "document".equals(p.get(0)) && "children".equals(p.get(2)))
		    || (p.size() == 5 && "tree".equals(p.get(0)) && "document".equals(p.get(2)) && "children".equals(p.get(4)));
	}

	private static boolean isDocument(Uri uri) {
		List<String> p = uri.getPathSegments();
		return (p.size() == 2 && "document".equals(p.get(0)))
		    || (p.size() == 4 && "tree".equals(p.get(0)) && "document".equals(p.get(2)));
	}

	public static List<File> listChildren(List<Root> roots, File dir) {
		List<File> children = new ArrayList<File>();
		File[] files = dir.listFiles();
		if (files != null)
			for (File file : files)
				if (!shouldHide(roots, file))
					children.add(file);
		return children;
	}

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		MatrixCursor result = new MatrixCursor(projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
		List<Root> roots = getRoots();
		try {
			if (isDocument(uri)) {
				enforceTree(roots, uri);
				includeFile(roots, result, DocumentsContract.getDocumentId(uri), null);
			} else if (isChildrenUri(uri)) {
				enforceTree(roots, uri);
				for (File file : listChildren(roots, getFileForDocId(roots, DocumentsContract.getDocumentId(uri))))
					includeFile(roots, result, null, file);
			} else {
				throw new UnsupportedOperationException("Unsupported Uri " + uri);
			}
		} catch (FileNotFoundException e) {
			return null;
		}
		return result;
	}

	@Override
	public String getType(Uri uri) {
		if (!isDocument(uri))
			return null;
		List<Root> roots = getRoots();
		enforceTree(roots, uri);
		try {
			return getTypeForFile(getFileForDocId(roots, DocumentsContract.getDocumentId(uri)));
		} catch (FileNotFoundException e) {
			return null;
		}
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		List<Root> roots = getRoots();
		enforceTree(roots, uri);
		return ParcelFileDescriptor.open(getFileForDocId(roots, DocumentsContract.getDocumentId(uri)), ParcelFileDescriptor.parseMode(mode));
	}

	private static boolean isValidFatFilenameChar(char c) {
		if (c <= 0x1f)
			return false;
		switch (c) {
			case '"':
			case '*':
			case '/':
			case ':':
			case '<':
			case '>':
			case '?':
			case '\\':
			case '|':
			case 0x7F:
				return false;
			default:
				return true;
		}
	}

	public static String buildValidFatFilename(String name) {
		if (TextUtils.isEmpty(name) || ".".equals(name) || "..".equals(name))
			return "(invalid)";
		StringBuilder res = new StringBuilder(name.length());
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			res.append(isValidFatFilenameChar(c) ? c : '_');
		}
		byte[] raw = res.toString().getBytes(StandardCharsets.UTF_8);
		if (raw.length > 255) {
			while (raw.length > 252) {
				res.deleteCharAt(res.length() / 2);
				raw = res.toString().getBytes(StandardCharsets.UTF_8);
			}
			res.insert(res.length() / 2, "...");
		}
		return res.toString();
	}

	private static String[] splitFileName(String mimeType, String displayName) {
		String name;
		String ext;
		if (Document.MIME_TYPE_DIR.equals(mimeType)) {
			name = displayName;
			ext = null;
		} else {
			String mimeTypeFromExt;
			int lastDot = displayName.lastIndexOf('.');
			if (lastDot >= 0) {
				name = displayName.substring(0, lastDot);
				ext = displayName.substring(lastDot + 1);
				mimeTypeFromExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase());
			} else {
				name = displayName;
				ext = null;
				mimeTypeFromExt = null;
			}
			if (mimeTypeFromExt == null)
				mimeTypeFromExt = MIME_TYPE_DEFAULT;
			String extFromMimeType = MIME_TYPE_DEFAULT.equals(mimeType) ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
			if (!Objects.equals(mimeType, mimeTypeFromExt) && !Objects.equals(ext, extFromMimeType)) {
				name = displayName;
				ext = extFromMimeType;
			}
		}
		return new String[] {name, ext == null ? "" : ext};
	}

	private static File buildFile(File parent, String name, String ext) {
		return TextUtils.isEmpty(ext) ? new File(parent, name) : new File(parent, name + "." + ext);
	}

	public static File buildUniqueFile(File parent, String mimeType, String displayName) throws FileNotFoundException {
		String[] parts = splitFileName(mimeType, displayName);
		File file = buildFile(parent, parts[0], parts[1]);
		int n = 0;
		while (file.exists()) {
			if (n++ >= 32)
				throw new FileNotFoundException("Failed to create unique file");
			file = buildFile(parent, parts[0] + " (" + n + ")", parts[1]);
		}
		return file;
	}

	public static String createDocument(String parentDocId, String mimeType, String displayName) throws FileNotFoundException {
		displayName = buildValidFatFilename(displayName);
		File parent = getFileForDocId(parentDocId);
		if (!parent.isDirectory())
			throw new IllegalArgumentException("Parent document isn't a directory");
		File file = buildUniqueFile(parent, mimeType, displayName);
		if (Document.MIME_TYPE_DIR.equals(mimeType)) {
			if (!file.mkdir())
				throw new IllegalStateException("Failed to mkdir " + file);
		} else {
			try {
				if (!file.createNewFile())
					throw new IllegalStateException("Failed to touch " + file);
			} catch (IOException e) {
				throw new IllegalStateException("Failed to touch " + file + ": " + e);
			}
		}
		return getDocIdForFile(file);
	}

	private static boolean isSymlink(File file) {
		try {
			return OsConstants.S_ISLNK(Os.lstat(file.getPath()).st_mode);
		} catch (ErrnoException e) {
			return false;
		}
	}

	private static void deleteContents(File dir) {
		File[] files = dir.listFiles();
		if (files == null)
			return;
		for (File file : files) {
			// Unlike FileUtils.deleteContents, do not follow a symlink: ATL has no FUSE layer that stops it.
			if (file.isDirectory() && !isSymlink(file))
				deleteContents(file);
			file.delete();
		}
	}

	public static void deleteDocument(String docId) throws FileNotFoundException {
		File file = getFileForDocId(docId);
		if (file.isDirectory())
			deleteContents(file);
		if (file.exists() && !file.delete())
			throw new IllegalStateException("Failed to delete " + file);
		AtlUriGrants.revokeDocument(AUTHORITY, docId);
	}

	@Override
	public Bundle call(String method, String arg, Bundle extras) {
		if (!method.startsWith("android:"))
			return super.call(method, arg, extras);
		try {
			return callUnchecked(method, extras);
		} catch (FileNotFoundException e) {
			throw new ParcelableException(e);
		}
	}

	private Bundle callUnchecked(String method, Bundle extras) throws FileNotFoundException {
		Uri documentUri = extras.getParcelable(DocumentsContract.EXTRA_URI);
		Uri targetUri = extras.getParcelable(DocumentsContract.EXTRA_TARGET_URI);
		List<Root> roots = getRoots();
		enforceTree(roots, documentUri);
		enforceTree(roots, targetUri);
		String documentId = DocumentsContract.getDocumentId(documentUri);
		if (!AUTHORITY.equals(documentUri.getAuthority()))
			throw new SecurityException("Requested authority " + documentUri.getAuthority() + " doesn't match provider " + AUTHORITY);
		Bundle out = new Bundle();
		if (DocumentsContract.METHOD_IS_CHILD_DOCUMENT.equals(method)) {
			out.putBoolean(DocumentsContract.EXTRA_RESULT, AUTHORITY.equals(targetUri.getAuthority()) && isChildDocument(roots, documentId, DocumentsContract.getDocumentId(targetUri)));
		} else if (DocumentsContract.METHOD_CREATE_DOCUMENT.equals(method)) {
			String newId = createDocument(documentId, extras.getString(Document.COLUMN_MIME_TYPE), extras.getString(Document.COLUMN_DISPLAY_NAME));
			out.putParcelable(DocumentsContract.EXTRA_URI, buildDocumentUriMaybeUsingTree(documentUri, newId));
		} else if (DocumentsContract.METHOD_DELETE_DOCUMENT.equals(method)) {
			deleteDocument(documentId);
		} else {
			throw new UnsupportedOperationException("Method not supported " + method);
		}
		return out;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		throw new UnsupportedOperationException("Insert not supported");
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		throw new UnsupportedOperationException("Update not supported");
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		throw new UnsupportedOperationException("Delete not supported");
	}
}
