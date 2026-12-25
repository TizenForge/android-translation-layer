package test.junit;

import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;

public class WebViewTest extends WebTestCase {
	public void testViewReportsTheLoadedPageAndClients() {
		final WebView view = loaded("text");
		final String[] url = new String[1];
		final Object[] clients = new Object[2];
		final android.webkit.WebChromeClient chrome = new android.webkit.WebChromeClient();
		onMain(new Runnable() {
			@Override
			public void run() {
				view.setWebChromeClient(chrome);
				url[0] = view.getUrl();
				clients[0] = view.getWebViewClient();
				clients[1] = view.getWebChromeClient();
			}
		});
		assertEquals("about:blank", url[0]);
		assertNotNull(clients[0]);
		assertSame(chrome, clients[1]);
		waitFor("the height of the page", new Condition() {
			@Override
			public boolean done() {
				return view.getContentHeight() > 0;
			}
		});
	}

	public void testEvaluateJavascriptAnswersLaterOnTheMainThread() {
		final WebView view = newView(null);
		final StringBuffer log = new StringBuffer();
		onMain(new Runnable() {
			@Override
			public void run() {
				view.evaluateJavascript("1+1", new ValueCallback<String>() {
					@Override
					public void onReceiveValue(String value) {
						log.append(value + " on main " + (Looper.myLooper() == Looper.getMainLooper()));
					}
				});
				log.append("returned;");
			}
		});
		waitFor("the result", new Condition() {
			@Override
			public boolean done() {
				return log.length() > "returned;".length();
			}
		});
		assertEquals("returned;2 on main true", log.toString());
	}

	public void testEvaluateJavascriptKeepsSpecialCharacters() {
		WebView view = newView(null);
		assertEquals("null", evaluate(view, "void 0"));
		assertEquals("0", evaluate(view, "'a" + (char)0 + "b'.charCodeAt(1)"));
		assertEquals("3", evaluate(view, "'a" + (char)0 + "b'.length"));
		assertEquals("55296", evaluate(view, "'" + (char)0xd800 + "'.charCodeAt(0)"));
		assertEquals("128512", evaluate(view, "'\ud83d\ude00'.codePointAt(0)"));
	}

	public void testDestroyedViewDoesNotAnswer() {
		final WebView view = newView(null);
		final StringBuffer log = new StringBuffer();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.root.removeView(view);
				view.destroy();
				view.evaluateJavascript("1", new ValueCallback<String>() {
					@Override
					public void onReceiveValue(String value) {
						log.append(value);
					}
				});
			}
		});
		assertEquals("2", evaluate(newView(null), "1+1"));
		assertEquals("", log.toString());
	}

	public void testLoadDataKeepsTheDocument() {
		WebView view = loaded("x\u00e9\ud83d\ude00");
		assertEquals("\"CSS1Compat\"", evaluate(view, "document.compatMode"));
		assertEquals("\"html\"", evaluate(view, "document.doctype.name"));
		assertEquals("0", evaluate(view, "document.scripts.length"));
		assertEquals("\"TITLE\"", evaluate(view, "document.head.firstElementChild.tagName"));
		assertEquals("\"x\u00e9\ud83d\ude00\"", evaluate(view, "document.body.textContent"));
	}

	public void testPageUsesTheDensityOfTheDisplay() {
		final WebView view = loaded("text");
		final float[] scale = new float[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				scale[0] = view.getScale();
			}
		});
		assertEquals(2f, scale[0]);
		assertEquals("2", evaluate(view, "devicePixelRatio"));
		assertEquals("\"320x180\"", evaluate(view, "innerWidth + 'x' + innerHeight"));
	}

	private static KeyEvent key(int action, int code, int meta) {
		long now = SystemClock.uptimeMillis();
		return new KeyEvent(now, now, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
	}

	public void testPageGetsTheCharacterOfAKey() {
		final WebView view = loaded("<script>var keys=[];addEventListener('keydown',function(e){keys.push(e.key);});</script>");
		onMain(new Runnable() {
			@Override
			public void run() {
				view.requestFocus();
				int meta = KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON;
				for (int state : new int[] {meta, 0}) {
					assertTrue(view.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, state)));
					assertTrue(view.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_C, state)));
				}
			}
		});
		waitFor("two keys", new Condition() {
			@Override
			public boolean done() {
				return "2".equals(evaluate(view, "keys.length"));
			}
		});
		assertEquals("\"\u00e7 c\"", evaluate(view, "keys.join(' ')"));
	}

	public void testPageGetsTheNameAndCodeOfTheDirectionKeys() {
		final WebView view = loaded("<script>var keys=[];addEventListener('keydown',function(e){keys.push(e.key+e.keyCode);e.preventDefault();});</script>");
		onMain(new Runnable() {
			@Override
			public void run() {
				view.requestFocus();
				for (int code = KeyEvent.KEYCODE_DPAD_UP; code <= KeyEvent.KEYCODE_DPAD_CENTER; code++) {
					assertTrue(view.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, code, 0)));
					assertTrue(view.dispatchKeyEvent(key(KeyEvent.ACTION_UP, code, 0)));
				}
			}
		});
		waitFor("five keys", new Condition() {
			@Override
			public boolean done() {
				return "5".equals(evaluate(view, "keys.length"));
			}
		});
		assertEquals("\"ArrowUp38 ArrowDown40 ArrowLeft37 ArrowRight39 Enter13\"", evaluate(view, "keys.join(' ')"));
	}

	private Button button() {
		final Button[] button = new Button[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				button[0] = new Button(activity);
				button[0].setFocusableInTouchMode(true);
				activity.root.addView(button[0], new LinearLayout.LayoutParams(WIDTH, 100));
			}
		});
		return button[0];
	}

	private void assertKeyMovesFocus(final WebView view, int code, final View next) {
		onMain(new Runnable() {
			@Override
			public void run() {
				view.requestFocus();
				assertSame(view, activity.root.findFocus());
			}
		});
		getInstrumentation().sendKeyDownUpSync(code);
		waitFor("the focus leaves the view after key " + code, new Condition() {
			@Override
			public boolean done() {
				return next.isFocused();
			}
		});
	}

	public void testNewViewDoesNotTakeTheFocus() {
		final Button button = button();
		onMain(new Runnable() {
			@Override
			public void run() {
				button.requestFocus();
			}
		});
		WebView view = newView(null);
		getInstrumentation().waitForIdleSync();
		assertTrue(button.isFocused());
		assertTrue(view.isFocusable());
		assertTrue(view.isFocusableInTouchMode());
	}

	public void testDirectionKeysMoveTheFocusOutOfThePage() {
		Button top = button();
		WebView view = loaded("text");
		Button bottom = button();
		assertKeyMovesFocus(view, KeyEvent.KEYCODE_DPAD_DOWN, bottom);
		assertKeyMovesFocus(view, KeyEvent.KEYCODE_DPAD_UP, top);
	}
}
