package test.junit;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.test.InstrumentationTestCase;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class DownloadResultTest extends InstrumentationTestCase {
	private static final String BODY = "0123456789";
	private static final String ZIP = "Content-Type: application/zip\r\n";
	private static final Uri ALL = Uri.parse("content://downloads/all_downloads");
	private static final long LIMIT_SECONDS = 60;

	private Context context;
	private ContentResolver resolver;
	private DownloadManager manager;
	private File folder;
	private ServerSocket server;
	private volatile String answer;
	private final LinkedBlockingQueue<Long> completed = new LinkedBlockingQueue<>();
	private final CountDownLatch finished = new CountDownLatch(1);
	private final List<Long> ids = new ArrayList<>();

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			completed.add(intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1));
		}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		resolver = context.getContentResolver();
		manager = (DownloadManager)context.getSystemService(Context.DOWNLOAD_SERVICE);
		folder = new File(context.getExternalFilesDir(null), "result");
		delete(folder);
		assertTrue(folder.mkdirs());
		context.registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
		answer = ok(ZIP, BODY);
		server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
		new Thread() {
			@Override
			public void run() {
				try {
					while (true)
						serve(server.accept());
				} catch (Exception e) {
				}
			}
		}.start();
	}

	@Override
	protected void tearDown() throws Exception {
		finished.countDown();
		server.close();
		context.unregisterReceiver(receiver);
		for (long id : ids)
			manager.remove(id);
		delete(folder);
		super.tearDown();
	}

	private static void delete(File file) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children)
				delete(child);
		}
		file.delete();
	}

	private void serve(Socket socket) throws Exception {
		BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
		String line;
		while ((line = reader.readLine()) != null && !line.isEmpty())
			continue;
		boolean hold = answer.endsWith("$HOLD");
		OutputStream out = socket.getOutputStream();
		out.write(answer.replace("$HOLD", "").getBytes("UTF-8"));
		out.flush();
		if (hold)
			finished.await();
		socket.close();
	}

	private static String ok(String headers, String body) {
		return "HTTP/1.1 200 OK\r\n" + headers + "Content-Length: " + BODY.length() + "\r\nConnection: close\r\n\r\n" + body;
	}

	private static String error(String status) {
		return "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
	}

	private DownloadManager.Request request(String path) {
		return new DownloadManager.Request(Uri.parse("http://127.0.0.1:" + server.getLocalPort() + "/" + path));
	}

	private DownloadManager.Request requestTo(String name) {
		return request("source.zip").setDestinationInExternalFilesDir(context, "result", name);
	}

	private long enqueue(DownloadManager.Request request) {
		long id = manager.enqueue(request);
		ids.add(id);
		return id;
	}

	private long download(DownloadManager.Request request) throws InterruptedException {
		long id = enqueue(request);
		assertEquals(Long.valueOf(id), completed.poll(LIMIT_SECONDS, TimeUnit.SECONDS));
		return id;
	}

	private String value(long id, String column) {
		try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
			assertEquals(1, cursor.getCount());
			assertTrue(cursor.moveToFirst());
			return cursor.getString(cursor.getColumnIndexOrThrow(column));
		}
	}

	private int number(long id, String column) {
		try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
			assertTrue(cursor.moveToFirst());
			return cursor.getInt(cursor.getColumnIndexOrThrow(column));
		}
	}

	private void assertState(long id, int status, int reason) {
		assertEquals(status, number(id, DownloadManager.COLUMN_STATUS));
		assertEquals(reason, number(id, DownloadManager.COLUMN_REASON));
	}

	private void awaitStatus(long id, int status) throws InterruptedException {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMIT_SECONDS);
		while (number(id, DownloadManager.COLUMN_STATUS) != status && System.nanoTime() < end)
			Thread.sleep(50);
		assertEquals(status, number(id, DownloadManager.COLUMN_STATUS));
	}

	private void assertSavedAs(String expected, String requested) throws InterruptedException {
		long id = download(requestTo(requested));
		assertState(id, DownloadManager.STATUS_SUCCESSFUL, 0);
		File file = new File(folder, expected);
		assertEquals(BODY.length(), file.length());
		assertEquals(expected, value(id, DownloadManager.COLUMN_TITLE));
		assertEquals(Uri.fromFile(file).toString(), value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertEquals(new File(folder, requested).getPath(), Uri.parse(value(id, "hint")).getPath());
	}

	private void assertSavedInCache(String name, String type, DownloadManager.Request request) throws Exception {
		long id = download(request);
		Uri uri = ContentUris.withAppendedId(ALL, id);
		assertState(id, DownloadManager.STATUS_SUCCESSFUL, 0);
		assertEquals(name, value(id, DownloadManager.COLUMN_TITLE));
		assertNull(value(id, "hint"));
		assertEquals(uri.toString(), value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertContent(uri, id, name, type);
	}

	private void assertContent(Uri uri, long id, String name, String type) throws Exception {
		assertEquals(uri, manager.getUriForDownloadedFile(id));
		assertEquals(type, resolver.getType(uri));
		try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r")) {
			assertEquals(BODY.length(), descriptor.getStatSize());
		}
		byte[] content = new byte[BODY.length() + 1];
		try (InputStream in = resolver.openInputStream(uri)) {
			assertEquals(BODY.length(), in.read(content));
		}
		assertEquals(BODY, new String(content, 0, BODY.length(), "UTF-8"));
		try (Cursor cursor = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
			assertTrue(cursor.moveToFirst());
			assertEquals("[_display_name, _size]", Arrays.toString(cursor.getColumnNames()));
			assertEquals(name, cursor.getString(0));
			assertEquals(BODY.length(), cursor.getInt(1));
		}
	}

	private String files() {
		String[] names = folder.list();
		Arrays.sort(names);
		return Arrays.toString(names);
	}

	public void testUsedNameGetsANumber() throws Exception {
		assertTrue(new File(folder, "a.zip").mkdir());
		assertSavedAs("a-1.zip", "a.zip");
		assertSavedAs("a-2.zip", "a.zip");
		assertTrue(new File(folder, "a.zip").isDirectory());
		try (FileOutputStream out = new FileOutputStream(new File(folder, "b.zip"))) {
			out.write(new byte[3]);
		}
		assertSavedAs("b-1.zip", "b.zip");
		assertEquals(3, new File(folder, "b.zip").length());
		assertSavedAs("c.zip", "c.zip");
		assertEquals("[a-1.zip, a-2.zip, a.zip, b-1.zip, b.zip, c.zip]", files());
	}

	public void testFileInTheFolderHasAContentUri() throws Exception {
		long id = download(requestTo("a.zip"));
		assertContent(ContentUris.withAppendedId(ALL, id), id, "a.zip", "application/zip");
	}

	public void testNameComesFromTheUrlAndTheHeaders() throws Exception {
		// the cache of the provider keeps the files of other apps, so each run needs its own names
		String name = "n" + System.currentTimeMillis();
		assertSavedInCache(name + ".zip", "application/zip", request(name + ".zip"));
		assertSavedInCache(name + ".txt", "application/zip", request(name + ".txt"));
		assertSavedInCache(name + ".bin", "application/zip", request(name));
		assertSavedInCache(name + "t.zip", "application/zip", request(name + "t").setMimeType("application/zip"));
		answer = ok("", BODY);
		assertSavedInCache(name + ".dat", "vnd.android.cursor.item/download", request(name + ".dat"));
		answer = ok(ZIP + "Content-Disposition: attachment; filename=\"" + name + "h.zip\"\r\n", BODY);
		assertSavedInCache(name + "h.zip", "application/zip", request("other"));
	}

	public void testMissingFileFails() throws Exception {
		answer = error("404 Not Found");
		assertTrue(new File(folder, "a.zip").createNewFile());
		assertTrue(new File(folder, "a-1.zip").createNewFile());
		long id = download(requestTo("a.zip"));
		assertState(id, DownloadManager.STATUS_FAILED, 404);
		assertNull(value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertNull(manager.getUriForDownloadedFile(id));
		assertEquals(1, manager.remove(id));
		assertEquals("[a-1.zip, a.zip]", files());
	}

	public void testBrokenDownloadLeavesNoFile() throws Exception {
		answer = ok(ZIP, "0123");
		long id = download(requestTo("a.zip"));
		assertState(id, DownloadManager.STATUS_FAILED, DownloadManager.ERROR_CANNOT_RESUME);
		assertEquals("4", value(id, DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
		assertEquals("a.zip", value(id, DownloadManager.COLUMN_TITLE));
		assertNull(value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertNull(manager.getUriForDownloadedFile(id));
		assertEquals("[]", files());
		answer = ok(ZIP, BODY);
		assertSavedAs("a.zip", "a.zip");
	}

	public void testRunningDownload() throws Exception {
		answer = ok(ZIP, "01$HOLD");
		long id = enqueue(request("slow.zip"));
		awaitStatus(id, DownloadManager.STATUS_RUNNING);
		assertEquals(ContentUris.withAppendedId(ALL, id).toString(), value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertNull(manager.getUriForDownloadedFile(id));
	}

	private void assertWaits(String path, String... changes) throws Exception {
		long id = enqueue(request(path));
		awaitStatus(id, DownloadManager.STATUS_PAUSED);
		assertState(id, DownloadManager.STATUS_PAUSED, DownloadManager.PAUSED_WAITING_TO_RETRY);
		assertEquals(ContentUris.withAppendedId(ALL, id).toString(), value(id, DownloadManager.COLUMN_LOCAL_URI));
		assertNull(manager.getUriForDownloadedFile(id));
		assertRow(id, changes);
		assertEquals(1, manager.remove(id));
	}

	public void testServerErrorWaitsForARetry() throws Exception {
		answer = error("503 Service Unavailable");
		assertWaits("busy", "destination=2", "errorMsg=Service Unavailable", "method=30000", "numfailed=1", "status=194");
		answer = "";
		assertWaits("drop", "destination=2", "errorMsg=*", "numfailed=1", "status=194");
	}

	private void assertRow(long id, String... changes) {
		Map<String, String> expected = new TreeMap<>();
		String[] defaults = {
			"_data=null", "_display_name=", "_size=-1", "allow_metered=1", "allow_roaming=1", "allow_write=0",
			"allowed_network_types=-1", "bypass_recommended_size_limit=0", "bytes_so_far=0", "control=null",
			"cookiedata=null", "current_bytes=0", "deleted=0", "description=", "entity=null", "errorMsg=null",
			"etag=null", "flags=0", "hint=null", "is_public_api=1", "is_visible_in_downloads_ui=0",
			"local_filename=null", "local_uri=placeholder", "media_type=null", "mediaprovider_uri=null",
			"mediastore_uri=null", "method=0", "mimetype=null", "no_integrity=null", "notificationclass=null",
			"notificationextras=null", "notificationpackage=" + context.getPackageName(), "numfailed=0",
			"otheruid=null", "reason=placeholder", "referer=null", "scanned=2", "title=", "total_bytes=-1",
			"total_size=-1", "useragent=null", "visibility=0", "_id=" + id,
		};
		for (String[] rows : new String[][] {defaults, changes}) {
			for (String row : rows) {
				int split = row.indexOf('=');
				expected.put(row.substring(0, split), row.substring(split + 1));
			}
		}
		Set<String> volatileColumns = new HashSet<>(Arrays.asList("lastmod", "last_modified_timestamp", "uid", "uri"));
		Map<String, String> actual = new TreeMap<>();
		try (Cursor cursor = resolver.query(ContentUris.withAppendedId(ALL, id), null, null, null, null)) {
			assertTrue(cursor.moveToFirst());
			for (String column : cursor.getColumnNames()) {
				String value = String.valueOf(cursor.getString(cursor.getColumnIndexOrThrow(column)));
				if (column.equals("errorMsg") && !value.equals("null") && "*".equals(expected.get(column)))
					value = "*";
				if (!volatileColumns.contains(column))
					actual.put(column, value);
			}
		}
		assertEquals(expected.toString(), actual.toString());
	}

	private static String[] finishedRow(String name, String... more) {
		List<String> rows = new ArrayList<>(Arrays.asList("_display_name=" + name, "title=" + name, "_size=10", "bytes_so_far=10",
			"current_bytes=10", "total_bytes=10", "total_size=10", "media_type=application/zip", "mimetype=application/zip", "status=200"));
		rows.addAll(Arrays.asList(more));
		return rows.toArray(new String[0]);
	}

	public void testProviderColumns() throws Exception {
		String path = new File(folder, "a.zip").getPath();
		String hint = "hint=" + Uri.fromFile(new File(path));
		assertRow(download(requestTo("a.zip")), finishedRow("a.zip", "destination=4", hint, "_data=" + path, "local_filename=" + path));
		answer = ok(ZIP, "0123");
		path = new File(folder, "b.zip").getPath();
		hint = "hint=" + Uri.fromFile(new File(path));
		assertRow(download(requestTo("b.zip")), finishedRow("b.zip", "destination=4", hint, "bytes_so_far=4", "current_bytes=4",
			"errorMsg=*", "numfailed=1", "status=489", "_size=0", "total_bytes=0", "total_size=0"));
		answer = error("404 Not Found");
		assertRow(download(requestTo("b.zip")), "destination=4", hint, "errorMsg=Unhandled HTTP response: 404 Not Found", "status=404");
	}

	public void testManagerColumns() throws Exception {
		long id = enqueue(request("source.zip"));
		try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
			assertTrue(cursor.moveToFirst());
			assertEquals("[_id, local_filename, mediaprovider_uri, destination, title, description, uri, status, hint, media_type, total_size, "
				+ "last_modified_timestamp, bytes_so_far, allow_write, local_uri, reason]", Arrays.toString(cursor.getColumnNames()));
			try {
				cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME));
				fail();
			} catch (SecurityException expected) {
			}
		}
		try {
			resolver.query(ContentUris.withAppendedId(ALL, id), new String[] {"bogus"}, null, null, null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testTypeOfAProviderUri() {
		assertEquals("vnd.android.cursor.dir/download", resolver.getType(ALL));
		assertEquals("vnd.android.cursor.dir/download", resolver.getType(Uri.parse("content://downloads/my_downloads")));
		assertNull(resolver.getType(Uri.parse("content://downloads/all_downloads/999999")));
		assertNull(resolver.getType(Uri.parse("content://downloads/other")));
	}

	public void testDestinationOutsideTheAppIsRefused() {
		try {
			enqueue(request("a").setDestinationUri(Uri.parse(Uri.fromFile(folder) + "/../dots.zip")));
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			enqueue(request("a").setDestinationUri(Uri.fromFile(new File("/data/local/tmp/outside.zip"))));
			fail();
		} catch (SecurityException expected) {
		}
		assertTrue(enqueue(request("a").setDestinationUri(Uri.fromFile(new File(folder, "a..b.zip")))) > 0);
		assertTrue(enqueue(request("a").setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "junit-public.zip")) > 0);
	}
}
