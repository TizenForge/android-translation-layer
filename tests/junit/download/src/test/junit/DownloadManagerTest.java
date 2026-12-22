package test.junit;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.test.InstrumentationTestCase;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class DownloadManagerTest extends InstrumentationTestCase {
	private static final String BODY = "0123456789";
	private static final long RETRY_SECONDS = 120;

	private Context context;
	private DownloadManager manager;
	private ServerSocket server;
	private final List<List<String>> requests = new ArrayList<>();
	private final List<String> answers = new ArrayList<>();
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
		manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
		context.registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
		server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
		new Thread() {
			@Override
			public void run() {
				try {
					while (true)
						answer(server.accept());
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
		super.tearDown();
	}

	// An answer holds the header and the body. "$HOLD" at its end keeps the connection open until the test ends.
	private void answer(Socket socket) throws Exception {
		BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
		List<String> request = new ArrayList<>();
		String line;
		while ((line = reader.readLine()) != null && !line.isEmpty())
			request.add(line);
		String answer;
		synchronized (requests) {
			requests.add(request);
			answer = answers.size() > 1 ? answers.remove(0) : answers.get(0);
		}
		boolean hold = answer.endsWith("$HOLD");
		OutputStream out = socket.getOutputStream();
		out.write((hold ? answer.substring(0, answer.length() - 5) : answer).getBytes("UTF-8"));
		out.flush();
		if (hold)
			finished.await();
		socket.close();
	}

	private static String ok(String headers, String body) {
		return "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: " + BODY.length() + "\r\n" + headers
			+ "Connection: close\r\n\r\n" + body;
	}

	private static String redirect(String status, String location) {
		return "HTTP/1.1 " + status + "\r\nLocation: " + location + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
	}

	private DownloadManager.Request request() {
		return new DownloadManager.Request(Uri.parse("http://127.0.0.1:" + server.getLocalPort() + "/file.txt"));
	}

	private long enqueue(DownloadManager.Request request) {
		long id = manager.enqueue(request);
		ids.add(id);
		return id;
	}

	private void awaitCompletion(long id) throws InterruptedException {
		assertEquals(Long.valueOf(id), completed.poll(RETRY_SECONDS, TimeUnit.SECONDS));
	}

	private int column(long id, String name) {
		try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
			assertTrue(cursor.moveToFirst());
			return cursor.getInt(cursor.getColumnIndexOrThrow(name));
		}
	}

	private void assertFailed(long id, int reason) throws InterruptedException {
		awaitCompletion(id);
		assertEquals(DownloadManager.STATUS_FAILED, column(id, DownloadManager.COLUMN_STATUS));
		assertEquals(reason, column(id, DownloadManager.COLUMN_REASON));
	}

	private void assertDownloaded(long id) throws Exception {
		awaitCompletion(id);
		assertEquals(DownloadManager.STATUS_SUCCESSFUL, column(id, DownloadManager.COLUMN_STATUS));
		byte[] content = new byte[BODY.length() + 1];
		try (InputStream in = context.getContentResolver().openInputStream(manager.getUriForDownloadedFile(id))) {
			assertEquals(BODY.length(), in.read(content));
		}
		assertEquals(BODY, new String(content, 0, BODY.length(), "UTF-8"));
	}

	private static String header(List<String> request, String name) {
		for (String line : request) {
			if (line.toLowerCase().startsWith(name.toLowerCase() + ": "))
				return line.substring(name.length() + 2);
		}
		return null;
	}

	public void testRedirectsLeadToTheFile() throws Exception {
		answers.add(redirect("302 Found", "/second"));
		answers.add(redirect("301 Moved Permanently", "third?a=b"));
		answers.add(redirect("307 Temporary Redirect", "/fourth"));
		answers.add(ok("", BODY));
		assertDownloaded(enqueue(request()));
		assertEquals(4, requests.size());
		assertEquals("GET /second HTTP/1.1", requests.get(1).get(0));
		assertEquals("GET /third?a=b HTTP/1.1", requests.get(2).get(0));
		assertEquals("GET /fourth HTTP/1.1", requests.get(3).get(0));
	}

	public void testFifthRedirectStopsTheDownload() throws Exception {
		answers.add(redirect("302 Found", "/again"));
		assertFailed(enqueue(request()), DownloadManager.ERROR_TOO_MANY_REDIRECTS);
		assertEquals(5, requests.size());
	}

	public void testBrokenDownloadContinuesWithETag() throws Exception {
		answers.add(ok("ETag: \"one\"\r\n", "0123"));
		answers.add("HTTP/1.1 206 Partial Content\r\nContent-Length: 6\r\nContent-Range: bytes 4-9/10\r\nConnection: close\r\n\r\n456789");
		assertDownloaded(enqueue(request()));
		assertEquals(2, requests.size());
		assertNull(header(requests.get(0), "Range"));
		assertEquals("bytes=4-", header(requests.get(1), "Range"));
		assertEquals("\"one\"", header(requests.get(1), "If-Match"));
	}

	public void testBrokenDownloadWithoutETagCannotContinue() throws Exception {
		answers.add(ok("", "0123"));
		assertFailed(enqueue(request()), DownloadManager.ERROR_CANNOT_RESUME);
		assertEquals(1, requests.size());
	}

	public void testChangedFileCannotContinue() throws Exception {
		answers.add(ok("ETag: \"one\"\r\n", "0123"));
		answers.add("HTTP/1.1 412 Precondition Failed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
		assertFailed(enqueue(request()), DownloadManager.ERROR_CANNOT_RESUME);
	}

	public void testRequestHeaders() throws Exception {
		answers.add(ok("", BODY));
		assertDownloaded(enqueue(request().addRequestHeader("X-Test", "value")));
		List<String> first = requests.get(0);
		assertEquals("value", header(first, "X-Test"));
		assertEquals("identity", header(first, "Accept-Encoding"));
		assertEquals("close", header(first, "Connection"));
		String agent = header(first, "User-Agent");
		assertTrue(agent, agent.startsWith("AndroidDownloadManager/12 (Linux; U; Android 12; "));
	}

	public void testUserAgentOfTheRequestWins() throws Exception {
		answers.add(ok("", BODY));
		assertDownloaded(enqueue(request().addRequestHeader("User-Agent", "test/1")));
		assertEquals("test/1", header(requests.get(0), "User-Agent"));
	}

	public void testRemoveOfRunningDownloadSendsTheBroadcast() throws Exception {
		answers.add(ok("", "0123$HOLD"));
		long id = enqueue(request());
		for (int i = 0; i < 300 && column(id, DownloadManager.COLUMN_STATUS) != DownloadManager.STATUS_RUNNING; i++)
			Thread.sleep(100);
		assertEquals(1, manager.remove(id));
		awaitCompletion(id);
	}

	public void testRemoveOfFinishedDownloadSendsNoBroadcast() throws Exception {
		answers.add(ok("", BODY));
		long id = enqueue(request());
		assertDownloaded(id);
		assertEquals(1, manager.remove(id));
		assertNull(completed.poll(2, TimeUnit.SECONDS));
	}

	public void testDestinationInTheInternalFolderIsRefused() {
		File[] folders = {context.getFilesDir(), context.getCacheDir(), context.getNoBackupFilesDir(), context.getDatabasePath("a").getParentFile()};
		for (File folder : folders) {
			try {
				enqueue(request().setDestinationUri(Uri.fromFile(new File(folder, "file.txt"))));
				fail(folder.getPath());
			} catch (SecurityException expected) {
			}
		}
	}

	public void testDestinationInTheExternalFolderOfTheApp() throws Exception {
		answers.add(ok("", BODY));
		File file = new File(context.getExternalFilesDir(null), "destination.txt");
		file.delete();
		assertDownloaded(enqueue(request().setDestinationUri(Uri.fromFile(file))));
		assertEquals(BODY.length(), file.length());
	}

	public void testCompletedDownloadIsListed() throws Exception {
		File file = new File(context.getExternalFilesDir(null), "completed.txt");
		FileOutputStream out = new FileOutputStream(file);
		out.write(BODY.getBytes("US-ASCII"));
		out.close();
		long id = manager.addCompletedDownload("title", "description", false, "text/plain", file.getPath(), BODY.length(), true);
		try {
			assertEquals(DownloadManager.STATUS_SUCCESSFUL, column(id, DownloadManager.COLUMN_STATUS));
			assertEquals(BODY.length(), column(id, DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
			assertEquals("text/plain", manager.getMimeTypeForDownloadedFile(id));
			manager.openDownloadedFile(id).close();
		} finally {
			manager.remove(id);
			file.delete();
		}
	}
}
