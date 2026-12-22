package test.junit;

import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.Map;
import java.util.TreeSet;

public class WebViewClientTest extends WebTestCase {
	private ServerSocket server;
	private final TreeSet<String> requests = new TreeSet<String>();

	@Override
	protected void tearDown() throws Exception {
		if (server != null)
			server.close();
		super.tearDown();
	}

	private static class Request implements WebResourceRequest {
		private final Uri url;

		Request(String url) {
			this.url = Uri.parse(url);
		}

		@Override
		public Uri getUrl() {
			return url;
		}

		@Override
		public boolean isForMainFrame() {
			return true;
		}

		@Override
		public boolean isRedirect() {
			return false;
		}

		@Override
		public boolean hasGesture() {
			return false;
		}

		@Override
		public String getMethod() {
			return "GET";
		}

		@Override
		public Map<String, String> getRequestHeaders() {
			return Collections.emptyMap();
		}
	}

	private static String describe(WebResourceRequest request) {
		return request.getMethod() + (request.isForMainFrame() ? " main" : " sub") + (request.isRedirect() ? " redirect" : "")
				+ (Looper.myLooper() == Looper.getMainLooper() ? "" : " wrong thread");
	}

	private static class Overrides extends Client {
		final StringBuffer calls = new StringBuffer();
		private final String blocked;

		Overrides(String blocked) {
			this.blocked = blocked;
		}

		@Override
		public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
			calls.append(request.getUrl().getPath() + " " + describe(request) + ";");
			return request.getUrl().getPath().startsWith(blocked);
		}
	}

	public void testDefaultOverrideCallsTheMethodWithAString() {
		WebViewClient client = new WebViewClient() {
			@Override
			public boolean shouldOverrideUrlLoading(WebView view, String url) {
				return url.startsWith("conf:");
			}
		};
		assertTrue(client.shouldOverrideUrlLoading(null, new Request("conf://x")));
		assertFalse(client.shouldOverrideUrlLoading(null, new Request("https://conf.test/")));
	}

	private void waitForCalls(final Overrides client, final String expected) {
		waitFor(expected, new Condition() {
			@Override
			public boolean done() {
				return client.calls.length() >= expected.length();
			}
		});
		assertEquals(expected, client.calls.toString());
	}

	public void testAppStopsANavigationOfThePage() {
		Overrides client = new Overrides("/blocked");
		WebView view = newView(client);
		load(view, page("text"));
		waitForPages(client, 1);
		evaluate(view, "location.href='conf://host/blocked-scheme'");
		waitForCalls(client, "/blocked-scheme GET main;");
		evaluate(view, "location.href='https://conf.test/blocked'");
		waitForCalls(client, "/blocked-scheme GET main;/blocked GET main;");
		assertEquals("\"text\"", evaluate(view, "document.body.textContent"));
		assertEquals("started;finished;", client.events.toString());
	}

	public void testRefusedConnectionGivesOneErrorBetweenStartAndEnd() {
		final StringBuffer legacy = new StringBuffer();
		Client client = new Client() {
			@Override
			public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
				events.append(error.getErrorCode() + " " + error.getDescription() + " " + request.getUrl() + " " + describe(request) + ";");
				super.onReceivedError(view, request, error);
			}

			@Override
			public void onReceivedError(WebView view, int code, String description, String url) {
				legacy.append(code + " " + description + " " + url + ";");
			}
		};
		final WebView view = newView(client);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadUrl("https://127.0.0.1:59999/conf");
			}
		});
		waitForPages(client, 1);
		assertEquals("started;-6 net::ERR_CONNECTION_REFUSED https://127.0.0.1:59999/conf GET main;finished;", client.events.toString());
		assertEquals("-6 net::ERR_CONNECTION_REFUSED https://127.0.0.1:59999/conf;", legacy.toString());
	}

	private void answer(Socket socket) throws IOException {
		BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
		String path = in.readLine().split(" ")[1];
		for (String header = in.readLine(); header != null && !header.isEmpty(); header = in.readLine()) {
		}
		synchronized (requests) {
			requests.add(path);
		}
		boolean redirect = path.startsWith("/redirect");
		byte[] body = redirect ? new byte[0] : page(path).getBytes("UTF-8");
		String head = redirect ? "HTTP/1.1 302 Found\r\nLocation: /target\r\n" : "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n";
		OutputStream out = socket.getOutputStream();
		out.write((head + "Content-Length: " + body.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
		out.write(body);
		out.flush();
		socket.close();
	}

	private String startServer() throws IOException {
		server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
		Thread thread = new Thread(new Runnable() {
			@Override
			public void run() {
				while (true) {
					Socket socket;
					try {
						socket = server.accept();
					} catch (IOException e) {
						return;
					}
					try {
						answer(socket);
					} catch (Exception e) {
						// the engine can open a connection and send nothing
					}
				}
			}
		});
		thread.setDaemon(true);
		thread.start();
		return "http://127.0.0.1:" + server.getLocalPort();
	}

	private WebView openPage(Client client, final String url) {
		final WebView view = newView(client);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadUrl(url);
			}
		});
		waitForPages(client, 1);
		return view;
	}

	private void navigateWhileTheAppIsBusy(final WebView view, final String path) {
		onMain(new Runnable() {
			@Override
			public void run() {
				view.evaluateJavascript("setTimeout(function(){location.href='" + path + "';},1)", null);
				SystemClock.sleep(1500);
			}
		});
	}

	private boolean requested(String path) {
		synchronized (requests) {
			return requests.contains(path);
		}
	}

	public void testNavigationWaitsForABusyApp() throws Exception {
		Overrides client = new Overrides("/blocked");
		WebView view = openPage(client, startServer() + "/page");
		navigateWhileTheAppIsBusy(view, "/blocked");
		waitForCalls(client, "/blocked GET main;");
		assertEquals("\"/page\"", evaluate(view, "document.body.textContent"));
		assertFalse(requested("/blocked"));
		navigateWhileTheAppIsBusy(view, "/allowed");
		waitForPages(client, 2);
		assertEquals("/blocked GET main;/allowed GET main;", client.calls.toString());
		assertTrue(requested("/allowed"));
	}

	public void testSlowAnswerOfTheAppStillStopsTheNavigation() throws Exception {
		Overrides client = new Overrides("/blocked") {
			@Override
			public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
				SystemClock.sleep(6000);
				return super.shouldOverrideUrlLoading(view, request);
			}
		};
		WebView view = openPage(client, startServer() + "/page");
		evaluate(view, "setTimeout(function(){location.href='/blocked';},1)");
		waitForCalls(client, "/blocked GET main;");
		assertEquals("\"/page\"", evaluate(view, "document.body.textContent"));
		assertFalse(requested("/blocked"));
	}

	public void testLoadUrlAsksTheAppOnlyForTheRedirect() throws Exception {
		Overrides client = new Overrides("/blocked");
		openPage(client, startServer() + "/redirect");
		assertEquals("/target GET main redirect;", client.calls.toString());
		assertTrue(requested("/target"));
	}

	public void testPageNavigationAsksTheAppForTheRedirectAlso() throws Exception {
		Overrides client = new Overrides("/blocked");
		WebView view = openPage(client, startServer() + "/page");
		evaluate(view, "location.href='/redirect'");
		waitForPages(client, 2);
		assertEquals("/redirect GET main;/target GET main redirect;", client.calls.toString());
		assertTrue(requested("/target"));
	}
}
