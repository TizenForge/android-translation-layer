package test.junit;

import android.os.Bundle;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import java.io.ByteArrayInputStream;
import java.util.Collections;

public class WebHistoryTest extends WebTestCase {
	/** Gives a page for each URL of conf.test, with the path as the title. */
	private static class Site extends Client {
		@Override
		public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
			String path = request.getUrl().getPath();
			String html = "<!DOCTYPE html><title>" + path + "</title><body>needle needle";
			return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(html.getBytes()));
		}

		@Override
		public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
			events.append("visited " + url.substring(url.lastIndexOf('/')) + " " + reload + ";");
		}
	}

	private void open(final WebView view, Client client, final String path) {
		int pages = client.finished;
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadUrl("https://conf.test" + path);
			}
		});
		waitForPages(client, pages + 1);
	}

	private String state(final WebView view) {
		final StringBuilder out = new StringBuilder();
		onMain(new Runnable() {
			@Override
			public void run() {
				WebBackForwardList list = view.copyBackForwardList();
				for (int i = 0; i < list.getSize(); i++)
					out.append(i == list.getCurrentIndex() ? "*" : "").append(list.getItemAtIndex(i).getTitle()).append(" ");
				out.append(view.canGoBack()).append(view.canGoForward()).append(" ").append(view.getTitle());
			}
		});
		return out.toString();
	}

	private void waitForState(final WebView view, final String expected) {
		waitFor(expected + ", last " + state(view), new Condition() {
			@Override
			public boolean done() {
				return expected.equals(state(view));
			}
		});
	}

	public void testHistoryMovesBackAndForward() {
		final Site site = new Site();
		final WebView view = newView(site);
		open(view, site, "/a");
		open(view, site, "/b");
		open(view, site, "/c");
		waitForState(view, "/a /b */c truefalse /c");
		onMain(new Runnable() {
			@Override
			public void run() {
				view.goBackOrForward(-2);
			}
		});
		waitForState(view, "*/a /b /c falsetrue /a");
		onMain(new Runnable() {
			@Override
			public void run() {
				view.goForward();
			}
		});
		waitForState(view, "/a */b /c truetrue /b");
		open(view, site, "/d");
		waitForState(view, "/a /b */d truefalse /d");
	}

	public void testReloadKeepsTheHistory() {
		final Site site = new Site();
		final WebView view = newView(site);
		open(view, site, "/a");
		waitForState(view, "*/a falsefalse /a");
		site.events.setLength(0);
		int pages = site.finished;
		onMain(new Runnable() {
			@Override
			public void run() {
				view.reload();
			}
		});
		waitForPages(site, pages + 1);
		assertTrue(site.events.toString(), site.events.indexOf("visited /a true;") >= 0);
		assertEquals("*/a falsefalse /a", state(view));
	}

	public void testScriptAddsAPageWithoutALoad() {
		final Site site = new Site();
		final WebView view = newView(site);
		open(view, site, "/a");
		evaluate(view, "history.pushState(1, '', '/p')");
		waitFor("the new page", new Condition() {
			@Override
			public boolean done() {
				return site.events.indexOf("visited /p false;") >= 0;
			}
		});
		final String[] url = new String[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				url[0] = view.getUrl();
			}
		});
		assertEquals("https://conf.test/p", url[0]);
	}

	public void testChromeClientGetsTheTitleAndTheProgress() {
		final StringBuffer titles = new StringBuffer();
		final int[] progress = new int[1];
		final Site site = new Site();
		final WebView view = newView(site);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.setWebChromeClient(new WebChromeClient() {
					@Override
					public void onReceivedTitle(WebView view, String title) {
						titles.append(title + ";");
					}

					@Override
					public void onProgressChanged(WebView view, int newProgress) {
						progress[0] = newProgress;
					}
				});
			}
		});
		open(view, site, "/a");
		waitFor("the title", new Condition() {
			@Override
			public boolean done() {
				return titles.indexOf("/a;") >= 0 && progress[0] == 100;
			}
		});
		evaluate(view, "document.title = 'new'");
		waitFor("the new title", new Condition() {
			@Override
			public boolean done() {
				return titles.indexOf("new;") >= 0;
			}
		});
	}

	public void testFindCountsTheText() {
		final Site site = new Site();
		final WebView view = newView(site);
		open(view, site, "/a");
		final int[] found = {-1};
		onMain(new Runnable() {
			@Override
			public void run() {
				view.setFindListener(new WebView.FindListener() {
					@Override
					public void onFindResultReceived(int activeMatch, int matches, boolean done) {
						if (done)
							found[0] = matches;
					}
				});
				view.findAllAsync("NEEDLE");
			}
		});
		waitFor("two matches", new Condition() {
			@Override
			public boolean done() {
				return found[0] == 2;
			}
		});
	}

	public void testUserAgentOfTheAppReachesThePage() {
		final Site site = new Site();
		final WebView view = newView(site);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.getSettings().setUserAgentString("test agent");
			}
		});
		open(view, site, "/a");
		assertEquals("\"test agent\"", evaluate(view, "navigator.userAgent"));
	}

	public void testHeadersDoNotStopTheLoad() {
		final Site site = new Site();
		final WebView view = newView(site);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadUrl("https://conf.test/h", Collections.singletonMap("X-Test", "value"));
			}
		});
		waitForPages(site, 1);
		assertEquals("\"/h\"", evaluate(view, "document.title"));
	}

	public void testStateKeepsTheCurrentPage() {
		final Site site = new Site();
		final WebView view = newView(site);
		open(view, site, "/a");
		waitForState(view, "*/a falsefalse /a");
		final Bundle state = new Bundle();
		onMain(new Runnable() {
			@Override
			public void run() {
				assertEquals(1, view.saveState(state).getSize());
			}
		});
		final Site second = new Site();
		final WebView restored = newView(second);
		onMain(new Runnable() {
			@Override
			public void run() {
				assertNull(restored.restoreState(new Bundle()));
				assertEquals(1, restored.restoreState(state).getSize());
			}
		});
		waitForPages(second, 1);
		waitForState(restored, "*/a falsefalse /a");
	}
}
