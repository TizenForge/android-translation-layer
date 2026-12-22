package test.junit;

import android.net.Uri;
import android.os.Looper;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;

public class WebMessageTest extends WebTestCase {
	static class Collector extends WebMessagePort.WebMessageCallback {
		final StringBuffer log = new StringBuffer();

		@Override
		public void onMessage(WebMessagePort port, WebMessage message) {
			log.append(message.getData()).append(Looper.myLooper() == Looper.getMainLooper() ? ";" : " off main;");
		}

		void waitFor(final String text) {
			WebTestCase.waitFor(text, new Condition() {
				@Override
				public boolean done() {
					return log.toString().contains(text);
				}
			});
		}
	}

	private static final String ECHO = "<script>addEventListener('message',function(e){window.got=e.data+' '+e.ports.length;" +
		"var p=e.ports[0];if(!p)return;p.onmessage=function(m){p.postMessage('echo:'+m.data);};p.postMessage('ready');});</script>";

	WebMessagePort[] channel(final WebView view) {
		final WebMessagePort[][] ports = new WebMessagePort[1][];
		onMain(new Runnable() {
			@Override
			public void run() {
				ports[0] = view.createWebMessageChannel();
			}
		});
		return ports[0];
	}

	/* Gives the exception of postWebMessage, or null. */
	RuntimeException post(final WebView view, final WebMessage message, final Uri origin) {
		final RuntimeException[] thrown = new RuntimeException[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				try {
					view.postWebMessage(message, origin);
				} catch (RuntimeException e) {
					thrown[0] = e;
				}
			}
		});
		return thrown[0];
	}

	public void testPortsOfAChannelSendToEachOther() {
		WebView view = newView(null);
		WebMessagePort[] ports = channel(view);
		assertEquals(2, ports.length);
		Collector collector = new Collector();
		ports[1].setWebMessageCallback(collector);
		ports[0].postMessage(new WebMessage("a"));
		ports[0].postMessage(new WebMessage("b"));
		collector.waitFor("b;");
		assertEquals("a;b;", collector.log.toString());
	}

	public void testMessagesWaitForTheCallback() {
		WebView view = newView(null);
		WebMessagePort[] ports = channel(view);
		ports[0].postMessage(new WebMessage("early"));
		Collector collector = new Collector();
		ports[1].setWebMessageCallback(collector);
		collector.waitFor("early;");
	}

	static String result(Runnable code) {
		try {
			code.run();
			return "ok";
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName();
		}
	}

	public void testClosedPortRefusesMessages() {
		WebView view = newView(null);
		final WebMessagePort[] ports = channel(view);
		ports[0].close();
		String log = "post on closed " + result(new Runnable() {
			@Override
			public void run() {
				ports[0].postMessage(new WebMessage("z"));
			}
		});
		log += ", close again " + result(new Runnable() {
			@Override
			public void run() {
				ports[0].close();
			}
		});
		assertEquals("post on closed IllegalStateException, close again ok", log);
	}

	public void testPageGetsTheMessageAndUsesThePort() {
		WebView view = loaded(ECHO);
		WebMessagePort[] ports = channel(view);
		Collector collector = new Collector();
		ports[0].setWebMessageCallback(collector);
		assertNull(post(view, new WebMessage("hello", new WebMessagePort[] {ports[1]}), Uri.EMPTY));
		collector.waitFor("ready;");
		assertEquals("\"hello 1\"", evaluate(view, "window.got"));
		ports[0].postMessage(new WebMessage("q\"'\\\n"));
		collector.waitFor("echo:q\"'\\\n;");
	}

	public void testTransferredPortWithAPage() {
		WebView view = loaded(ECHO);
		final WebMessagePort[] ports = channel(view);
		Collector collector = new Collector();
		ports[0].setWebMessageCallback(collector);
		assertNull(post(view, new WebMessage("hello", new WebMessagePort[] {ports[1]}), Uri.EMPTY));
		collector.waitFor("ready;");
		RuntimeException second = post(view, new WebMessage("again", new WebMessagePort[] {ports[1]}), Uri.EMPTY);
		String log = "second transfer " + (second == null ? "ok" : second.getClass().getSimpleName());
		log += ", post on transferred " + result(new Runnable() {
			@Override
			public void run() {
				ports[1].postMessage(new WebMessage("lost"));
			}
		});
		log += ", page got " + evaluate(view, "window.got");
		assertEquals("second transfer IllegalStateException, post on transferred IllegalStateException, page got \"hello 1\"", log);
	}

	public void testMessageForAnotherOriginDoesNotArrive() {
		WebView view = loaded(ECHO);
		assertNull(post(view, new WebMessage("other"), Uri.parse("https://other.test")));
		assertNull(post(view, new WebMessage("same"), Uri.parse("https://conf.test")));
		assertEquals("\"same 0\"", evaluate(view, "window.got"));
	}

	public void testVisualStateCallbackRunsOnTheMainThread() {
		final WebView view = loaded("x");
		final StringBuffer log = new StringBuffer();
		onMain(new Runnable() {
			@Override
			public void run() {
				view.postVisualStateCallback(7, new WebView.VisualStateCallback() {
					@Override
					public void onComplete(long requestId) {
						log.append(requestId).append(Looper.myLooper() == Looper.getMainLooper());
					}
				});
			}
		});
		waitFor("the visual state", new Condition() {
			@Override
			public boolean done() {
				return log.length() > 0;
			}
		});
		assertEquals("7true", log.toString());
	}
}
