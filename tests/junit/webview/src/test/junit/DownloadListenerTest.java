package test.junit;

import android.os.Looper;
import android.webkit.DownloadListener;
import android.webkit.WebView;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DownloadListenerTest extends WebTestCase {
	private ServerSocket server;
	private String base;

	private static class Listener implements DownloadListener {
		final List<String> urls = Collections.synchronizedList(new ArrayList<String>());
		volatile boolean onMain;

		@Override
		public void onDownloadStart(String url, String userAgent, String disposition, String type, long length) {
			onMain = Looper.myLooper() == Looper.getMainLooper();
			urls.add(url);
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
		base = "http://127.0.0.1:" + server.getLocalPort();
		new Thread() {
			@Override
			public void run() {
				while (true) {
					try (Socket socket = server.accept()) {
						answer(socket);
					} catch (IOException e) {
						if (server.isClosed())
							return;
					}
				}
			}
		}.start();
	}

	private static void answer(Socket socket) throws IOException {
		socket.setSoTimeout(2000);
		BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
		String request = in.readLine();
		if (request == null)
			return;
		for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine());
		boolean file = request.contains("/file");
		String body = file ? "data" : page("page");
		String head = file
				? "Content-Type: application/octet-stream\r\nContent-Disposition: attachment; filename=\"a.bin\"\r\n"
				: "Content-Type: text/html\r\n";
		socket.getOutputStream().write(("HTTP/1.1 200 OK\r\n" + head + "Content-Length: " + body.length()
				+ "\r\nConnection: close\r\n\r\n" + body).getBytes("UTF-8"));
		socket.getOutputStream().flush();
	}

	@Override
	protected void tearDown() throws Exception {
		server.close();
		super.tearDown();
	}

	private WebView open(final Listener listener) {
		Client client = new Client();
		final WebView view = newView(client);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.setDownloadListener(listener);
				view.loadUrl(base + "/page");
			}
		});
		waitForPages(client, 1);
		return view;
	}

	private void waitForDownload(final Listener listener, final int count) {
		waitFor("download " + count, new Condition() {
			@Override
			public boolean done() {
				return listener.urls.size() >= count;
			}
		});
	}

	public void testAttachmentOfAPageStartsOneDownloadOnTheMainThread() {
		Listener listener = new Listener();
		final WebView view = open(listener);
		evaluate(view, "location.href = '/file1'; 1");
		waitForDownload(listener, 1);
		assertEquals(Collections.singletonList(base + "/file1"), listener.urls);
		assertTrue(listener.onMain);
		assertEquals("\"" + base + "/page\"", evaluate(view, "location.href"));
		final String[] url = new String[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				url[0] = view.getUrl();
			}
		});
		assertEquals(base + "/page", url[0]);
	}

	public void testLoadUrlOfAnAttachmentStartsADownload() {
		Listener listener = new Listener();
		final WebView view = open(listener);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadUrl(base + "/file2");
			}
		});
		waitForDownload(listener, 1);
		assertEquals(base + "/file2", listener.urls.get(0));
	}

	public void testDownloadGoesToTheViewThatStartedIt() {
		Listener first = new Listener();
		Listener second = new Listener();
		WebView firstView = open(first);
		WebView secondView = open(second);
		evaluate(firstView, "location.href = '/file3'; 1");
		waitForDownload(first, 1);
		evaluate(secondView, "location.href = '/file4'; 1");
		waitForDownload(second, 1);
		assertEquals(Collections.singletonList(base + "/file3"), first.urls);
		assertEquals(Collections.singletonList(base + "/file4"), second.urls);
	}

	public void testRemovedListenerGetsNoDownload() {
		final Listener removed = new Listener();
		final Listener next = new Listener();
		final WebView view = open(removed);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.setDownloadListener(next);
			}
		});
		evaluate(view, "location.href = '/file5'; 1");
		waitForDownload(next, 1);
		assertTrue(removed.urls.isEmpty());
	}
}
