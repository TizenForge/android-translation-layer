package test.junit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.OsConstants;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class DocumentsTestCase extends InstrumentationTestCase {
	static final String AUTHORITY = "com.android.externalstorage.documents";
	static final String FOLDER_ID = "primary:Download/junit-picker";
	static final String USB_ROOT_PROPERTY = "atltv.usb_root";
	static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
	static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
	static final int PERSISTABLE = Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
	static final int PREFIX = Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;

	public static class TestActivity extends Activity {
		final List<String> events = Collections.synchronizedList(new ArrayList<String>());
		volatile boolean hasResult;
		volatile int resultCode;
		volatile Intent result;

		@Override
		protected void onActivityResult(int requestCode, int code, Intent data) {
			events.add("result" + requestCode);
			resultCode = code;
			result = data;
			hasResult = true;
		}

		@Override
		protected void onRestart() {
			super.onRestart();
			events.add("restart");
		}

		@Override
		protected void onStart() {
			super.onStart();
			events.add("start");
		}

		@Override
		protected void onResume() {
			super.onResume();
			events.add("resume");
		}

		@Override
		protected void onPause() {
			super.onPause();
			events.add("pause");
		}

		@Override
		protected void onStop() {
			super.onStop();
			events.add("stop");
		}
	}

	interface Condition {
		boolean holds();
	}

	TestActivity activity;
	ContentResolver resolver;
	File folder;
	private Activity picker;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		getInstrumentation().setInTouchMode(false);
		resolver = getInstrumentation().getTargetContext().getContentResolver();
		releasePermissions();
		if (!hasPicker())
			return;
		folder = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "junit-picker");
		deleteTree(folder);
		assertTrue(new File(folder, "sub").mkdirs());
		write(new File(folder, "a.zip"), "PK zip");
		write(new File(folder, "b.txt"), "hello picker\n");
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		if (picker != null)
			picker.finish();
		if (activity != null)
			activity.finish();
		if (folder != null)
			deleteTree(folder);
		releasePermissions();
		super.tearDown();
	}

	// The TV emulator has only a stub that cancels each request.
	boolean hasPicker() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
		ResolveInfo info = getInstrumentation().getTargetContext().getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
		return info == null || !"com.android.tv.frameworkpackagestubs".equals(info.activityInfo.packageName);
	}

	void releasePermissions() {
		for (UriPermission permission : resolver.getPersistedUriPermissions())
			resolver.releasePersistableUriPermission(permission.getUri(), READ | WRITE);
	}

	String persistedPermissions() {
		List<String> list = new ArrayList<String>();
		for (UriPermission permission : resolver.getPersistedUriPermissions())
			list.add((DocumentsContract.isTreeUri(permission.getUri()) ? "tree:" : "document:") + (permission.isReadPermission() ? "r" : "") + (permission.isWritePermission() ? "w" : ""));
		Collections.sort(list);
		return list.toString();
	}

	static void write(File file, String text) throws Exception {
		OutputStream out = new FileOutputStream(file);
		out.write(text.getBytes("UTF-8"));
		out.close();
	}

	void write(Uri uri, String text) throws Exception {
		OutputStream out = resolver.openOutputStream(uri, "wt");
		out.write(text.getBytes("UTF-8"));
		out.close();
	}

	String read(Uri uri) throws Exception {
		InputStream in = resolver.openInputStream(uri);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[256];
		for (int n; (n = in.read(buffer)) > 0;)
			out.write(buffer, 0, n);
		in.close();
		return out.toString("UTF-8");
	}

	static void deleteTree(File file) throws Exception {
		if (!isLink(file) && file.isDirectory())
			for (File child : file.listFiles())
				deleteTree(child);
		file.delete();
	}

	private static boolean isLink(File file) {
		try {
			return OsConstants.S_ISLNK(Os.lstat(file.getPath()).st_mode);
		} catch (android.system.ErrnoException e) {
			return false;
		}
	}

	List<String> children(Uri tree, String documentId) {
		Cursor cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId),
		    new String[] {"_display_name", "mime_type", "flags"}, null, null, null);
		List<String> names = new ArrayList<String>();
		while (cursor.moveToNext())
			names.add(cursor.getString(0) + " " + cursor.getString(1) + " " + cursor.getInt(2));
		cursor.close();
		Collections.sort(names);
		return names;
	}

	void waitFor(String what, Condition condition) {
		long end = SystemClock.uptimeMillis() + 10000;
		while (!condition.holds()) {
			if (SystemClock.uptimeMillis() > end)
				fail("no " + what);
			SystemClock.sleep(20);
		}
		getInstrumentation().waitForIdleSync();
	}

	static Uri document(String documentId) {
		return DocumentsContract.buildDocumentUri(AUTHORITY, documentId);
	}

	static Intent openText() {
		return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
		    .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/plain"}).putExtra(DocumentsContract.EXTRA_INITIAL_URI, document(FOLDER_ID));
	}

	static Intent openTree(String documentId) {
		return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, document(documentId));
	}

	static Intent create(String title) {
		return new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
		    .putExtra(Intent.EXTRA_TITLE, title).putExtra(DocumentsContract.EXTRA_INITIAL_URI, document(FOLDER_ID));
	}

	void startPicker(final Intent intent) throws Throwable {
		Instrumentation.ActivityMonitor monitor = getInstrumentation().addMonitor("android.atl.AtlDocumentPicker", null, false);
		activity.events.clear();
		activity.hasResult = false;
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.startActivityForResult(intent, 7);
			}
		});
		picker = monitor.waitForActivityWithTimeout(10000);
		getInstrumentation().removeMonitor(monitor);
		assertNotNull(picker);
		waitFor("picker", new Condition() {
			@Override
			public boolean holds() {
				return list() != null && list().hasWindowFocus() && activity.events.contains("stop");
			}
		});
	}

	ListView list() {
		return findList(picker.getWindow().getDecorView());
	}

	private static ListView findList(View view) {
		if (view instanceof ListView)
			return (ListView)view;
		if (view instanceof ViewGroup) {
			for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
				ListView found = findList(((ViewGroup)view).getChildAt(i));
				if (found != null)
					return found;
			}
		}
		return null;
	}

	List<String> rows() throws Throwable {
		final List<String> labels = new ArrayList<String>();
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				ListView list = list();
				for (int i = 0; i < list.getAdapter().getCount(); i++)
					labels.add(((TextView)list.getAdapter().getView(i, null, list)).getText().toString());
			}
		});
		return labels;
	}

	void choose(String label) throws Throwable {
		final int position = rows().indexOf(label);
		assertTrue(label + " in " + rows(), position >= 0);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				ListView list = list();
				list.performItemClick(list.getAdapter().getView(position, null, list), position, position);
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	Intent waitForResult(int code) {
		waitFor("result", new Condition() {
			@Override
			public boolean holds() {
				return activity.hasResult && activity.events.contains("resume");
			}
		});
		picker = null;
		assertEquals(code, activity.resultCode);
		return activity.result;
	}

	Uri pick(Intent intent, String label) throws Throwable {
		startPicker(intent);
		choose(label);
		return waitForResult(Activity.RESULT_OK).getData();
	}
}
