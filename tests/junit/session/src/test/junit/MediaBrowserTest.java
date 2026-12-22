package test.junit;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.test.InstrumentationTestCase;
import java.util.List;
import java.util.concurrent.Callable;

public class MediaBrowserTest extends InstrumentationTestCase {
	private Context context;
	private MediaBrowser browser;
	private final StringBuffer connection = new StringBuffer();
	private final StringBuffer loaded = new StringBuffer();

	@Override
	protected void setUp() {
		context = getInstrumentation().getTargetContext();
	}

	@Override
	protected void tearDown() throws Exception {
		if (browser != null)
			onMain(new Callable<Object>() {
				@Override
				public Object call() {
					browser.disconnect();
					return null;
				}
			});
		Wait.until("the service stops", new Wait() {
			@Override
			boolean done() {
				return BrowserServices.Library.running == null;
			}
		});
	}

	private <T> T onMain(final Callable<T> code) throws Exception {
		final Object[] result = new Object[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					result[0] = code.call();
				} catch (Throwable e) {
					result[1] = e;
				}
			}
		});
		if (result[1] instanceof Error)
			throw (Error)result[1];
		if (result[1] != null)
			throw (Exception)result[1];
		@SuppressWarnings("unchecked")
		T value = (T)result[0];
		return value;
	}

	private String thrownBy(final Runnable code) throws Exception {
		return onMain(new Callable<String>() {
			@Override
			public String call() {
				return thrownHere(code);
			}
		});
	}

	private static String thrownHere(Runnable code) {
		try {
			code.run();
			return null;
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName();
		}
	}

	private MediaBrowser newBrowser(final ComponentName service, final Bundle hints) throws Exception {
		return onMain(new Callable<MediaBrowser>() {
			@Override
			public MediaBrowser call() {
				return new MediaBrowser(context, service, new MediaBrowser.ConnectionCallback() {
					@Override
					public void onConnected() {
						connection.append("connected;");
					}

					@Override
					public void onConnectionSuspended() {
						connection.append("suspended;");
					}

					@Override
					public void onConnectionFailed() {
						connection.append("failed;");
					}
				}, hints);
			}
		});
	}

	private MediaBrowser newBrowser(Class<?> service) throws Exception {
		return newBrowser(new ComponentName(context, service), null);
	}

	private static ComponentName absentService() {
		return new ComponentName("com.example.absent", "com.example.absent.Service");
	}

	private void connect() throws Exception {
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.connect();
				return null;
			}
		});
	}

	private void disconnect() throws Exception {
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.disconnect();
				return null;
			}
		});
	}

	private void waitFor(final StringBuffer log, final String expected) throws Exception {
		try {
			Wait.until(expected, new Wait() {
				@Override
				boolean done() {
					return log.length() >= expected.length();
				}
			});
		} finally {
			assertEquals(expected, log.toString());
		}
	}

	private void connectToLibrary() throws Exception {
		browser = newBrowser(BrowserServices.Library.class);
		connect();
		waitFor(connection, "connected;");
	}

	private void assertNotConnected() throws Exception {
		assertFalse(browser.isConnected());
		Runnable[] getters = {
			new Runnable() {
				@Override
				public void run() {
					browser.getServiceComponent();
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.getRoot();
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.getExtras();
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.getSessionToken();
				}
			},
		};
		for (Runnable getter : getters)
			assertEquals("IllegalStateException", thrownHere(getter));
	}

	private class Children extends MediaBrowser.SubscriptionCallback {
		private final String name;

		Children(String name) {
			this.name = name;
		}

		private String ids(List<MediaBrowser.MediaItem> children) {
			StringBuilder ids = new StringBuilder();
			for (MediaBrowser.MediaItem child : children)
				ids.append(ids.length() == 0 ? "" : ",").append(child.getMediaId());
			return ids.toString();
		}

		@Override
		public void onChildrenLoaded(String parentId, List<MediaBrowser.MediaItem> children) {
			loaded.append(name + " " + ids(children) + ";");
		}

		@Override
		public void onChildrenLoaded(String parentId, List<MediaBrowser.MediaItem> children, Bundle options) {
			loaded.append(name + " page" + options.getInt(MediaBrowser.EXTRA_PAGE) + " " + ids(children) + ";");
		}

		@Override
		public void onError(String parentId) {
			loaded.append(name + " error " + parentId + ";");
		}

		@Override
		public void onError(String parentId, Bundle options) {
			loaded.append(name + " error with options " + parentId + ";");
		}
	}

	private void subscribe(final String parent, final Bundle options, final MediaBrowser.SubscriptionCallback callback) throws Exception {
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				if (options == null)
					browser.subscribe(parent, callback);
				else
					browser.subscribe(parent, options, callback);
				return null;
			}
		});
	}

	private static Bundle page(int page, int size) {
		Bundle options = new Bundle();
		options.putInt(MediaBrowser.EXTRA_PAGE, page);
		options.putInt(MediaBrowser.EXTRA_PAGE_SIZE, size);
		return options;
	}

	private void getItem(final String id) throws Exception {
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.getItem(id, new MediaBrowser.ItemCallback() {
					@Override
					public void onItemLoaded(MediaBrowser.MediaItem item) {
						loaded.append(item == null ? "null;" : item.getMediaId() + "/" + item.getDescription().getTitle() + "/" + item.getFlags() + ";");
					}

					@Override
					public void onError(String id) {
						loaded.append("error " + id + ";");
					}
				});
				return null;
			}
		});
	}

	public void testConstructorRejectsNull() throws Exception {
		final MediaBrowser.ConnectionCallback callback = new MediaBrowser.ConnectionCallback();
		assertEquals("IllegalArgumentException", thrownBy(new Runnable() {
			@Override
			public void run() {
				new MediaBrowser(null, absentService(), callback, null);
			}
		}));
		assertEquals("IllegalArgumentException", thrownBy(new Runnable() {
			@Override
			public void run() {
				new MediaBrowser(context, null, callback, null);
			}
		}));
		assertEquals("IllegalArgumentException", thrownBy(new Runnable() {
			@Override
			public void run() {
				new MediaBrowser(context, absentService(), null, null);
			}
		}));
	}

	public void testGettersNeedAConnection() throws Exception {
		browser = newBrowser(absentService(), null);
		assertNotConnected();
		disconnect();
		assertNotConnected();
		connect();
		assertNotConnected();
		waitFor(connection, "failed;");
		assertNotConnected();
	}

	public void testConnectReportsAnAbsentServiceLater() throws Exception {
		browser = newBrowser(absentService(), null);
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.connect();
				assertEquals("", connection.toString());
				assertEquals("IllegalStateException", thrownHere(new Runnable() {
					@Override
					public void run() {
						browser.connect();
					}
				}));
				return null;
			}
		});
		waitFor(connection, "failed;");
		connect();
		waitFor(connection, "failed;failed;");
	}

	public void testConnectReportsAMissingServiceOfTheApp() throws Exception {
		browser = newBrowser(new ComponentName(context, "test.junit.Missing"), null);
		connect();
		waitFor(connection, "failed;");
		assertFalse(browser.isConnected());
	}

	public void testDisconnectStopsThePendingFailure() throws Exception {
		browser = newBrowser(absentService(), null);
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.connect();
				browser.disconnect();
				return null;
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals("", connection.toString());
		assertNotConnected();
	}

	public void testConnectFailsWithoutARoot() throws Exception {
		browser = newBrowser(BrowserServices.NoRoot.class);
		connect();
		waitFor(connection, "failed;");
		assertFalse(browser.isConnected());
	}

	public void testConnectDoesNotEndForServicesWithoutAnAnswer() throws Exception {
		Class<?>[] services = {BrowserServices.Plain.class, BrowserServices.NullBinder.class, BrowserServices.NoToken.class, BrowserServices.NoSuperCreate.class};
		MediaBrowser[] silent = new MediaBrowser[services.length];
		for (int i = 0; i < services.length; i++) {
			browser = silent[i] = newBrowser(services[i]);
			connect();
		}
		StringBuffer silentLog = new StringBuffer(connection);
		browser = newBrowser(BrowserServices.Library.class);
		connect();
		waitFor(connection, "connected;");
		assertEquals("", silentLog.toString());
		MediaBrowser last = browser;
		for (MediaBrowser one : silent) {
			browser = one;
			assertFalse(one.isConnected());
			assertEquals("IllegalStateException", thrownBy(new Runnable() {
				@Override
				public void run() {
					browser.connect();
				}
			}));
			disconnect();
		}
		browser = last;
	}

	public void testConnectedBrowserHasTheDataOfTheService() throws Exception {
		Bundle hints = new Bundle();
		hints.putString("hint", "first");
		browser = newBrowser(new ComponentName(context, BrowserServices.Library.class), hints);
		connect();
		waitFor(connection, "connected;");
		assertTrue(browser.isConnected());
		assertEquals("root", browser.getRoot());
		assertEquals("value", browser.getExtras().getString("extra"));
		assertEquals(BrowserServices.Library.running.session.getSessionToken(), browser.getSessionToken());
		assertEquals(BrowserServices.Library.class.getName(), browser.getServiceComponent().getClassName());
		assertEquals("root " + context.getPackageName() + " first;", BrowserServices.Library.log.toString());
		disconnect();
		assertNotConnected();
	}

	public void testServiceChangesTheHintsOfABrowserInTheSameProcess() throws Exception {
		Bundle hints = new Bundle();
		hints.putString("hint", "first");
		browser = newBrowser(new ComponentName(context, BrowserServices.Library.class), hints);
		connect();
		waitFor(connection, "connected;");
		disconnect();
		tearDownService();
		connect();
		waitFor(connection, "connected;connected;");
		assertEquals("root " + context.getPackageName() + " changed;", BrowserServices.Library.log.toString());
	}

	private void tearDownService() throws Exception {
		Wait.until("the service stops after the disconnect", new Wait() {
			@Override
			boolean done() {
				return BrowserServices.Library.running == null;
			}
		});
	}

	public void testServiceChecksTheCallsOfTheApp() throws Exception {
		Bundle hints = new Bundle();
		hints.putString("hint", "first");
		browser = newBrowser(new ComponentName(context, BrowserServices.ChecksApi.class), hints);
		connect();
		waitFor(connection, "connected;");
		subscribe("parent", null, new Children("a"));
		waitFor(loaded, "a c0;");
		assertEquals("hints outside IllegalStateException; token null; token kept true; token again IllegalStateException; null token IllegalArgumentException"
				+ "; hints inside first; browser true; result again IllegalStateException", BrowserServices.ChecksApi.log.toString());
	}

	public void testServiceBindsOnlyForTheBrowserAction() throws Exception {
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				assertNull(new BrowserServices.NoRoot().onBind(new android.content.Intent("other")));
				return null;
			}
		});
	}

	public void testSubscribeGivesTheChildrenLater() throws Exception {
		connectToLibrary();
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.subscribe("parent", new Children("a"));
				assertEquals("", loaded.toString());
				return null;
			}
		});
		waitFor(loaded, "a c0,c1,c2,c3,c4;");
	}

	public void testSubscribeBeforeConnectLoadsAfterTheConnection() throws Exception {
		browser = newBrowser(BrowserServices.Library.class);
		subscribe("parent", null, new Children("a"));
		connect();
		waitFor(loaded, "a c0,c1,c2,c3,c4;");
		assertEquals("connected;", connection.toString());
	}

	public void testSubscribeLoadsAgainAfterAReconnect() throws Exception {
		connectToLibrary();
		subscribe("parent", null, new Children("a"));
		waitFor(loaded, "a c0,c1,c2,c3,c4;");
		disconnect();
		tearDownService();
		connect();
		waitFor(loaded, "a c0,c1,c2,c3,c4;a c0,c1,c2,c3,c4;");
	}

	public void testSubscribeWithOptionsGivesOnePage() throws Exception {
		connectToLibrary();
		subscribe("parent", page(1, 2), new Children("a"));
		waitFor(loaded, "a page1 c2,c3;");
		subscribe("parent", page(9, 2), new Children("b"));
		waitFor(loaded, "a page1 c2,c3;b page9 ;");
	}

	public void testSubscribeGivesAResultThatTheServiceSendsLater() throws Exception {
		connectToLibrary();
		subscribe("later", null, new Children("a"));
		waitFor(loaded, "a c0,c1;");
	}

	public void testSubscribeGivesAnErrorForANullResult() throws Exception {
		connectToLibrary();
		subscribe("none", null, new Children("a"));
		waitFor(loaded, "a error none;");
	}

	public void testServiceSharesTheOptionsWithTheBrowser() throws Exception {
		connectToLibrary();
		Bundle options = page(0, 2);
		final String[] added = new String[1];
		subscribe("options", options, new MediaBrowser.SubscriptionCallback() {
			@Override
			public void onChildrenLoaded(String parentId, List<MediaBrowser.MediaItem> children, Bundle options) {
				added[0] = options.getString("service");
				children.add(BrowserServices.item("new"));
				loaded.append(children.size() + ";");
			}
		});
		waitFor(loaded, "3;");
		assertEquals("added", added[0]);
		assertNull(options.getString("service"));
	}

	public void testBrowserSharesTheListWithTheServiceInTheSameProcess() throws Exception {
		connectToLibrary();
		subscribe("parent", null, new MediaBrowser.SubscriptionCallback() {
			@Override
			public void onChildrenLoaded(String parentId, List<MediaBrowser.MediaItem> children) {
				children.clear();
				loaded.append("cleared;");
			}
		});
		waitFor(loaded, "cleared;");
		assertEquals(0, BrowserServices.Library.sent.size());
	}

	private void notifyChanged(final Bundle options) throws Exception {
		loaded.setLength(0);
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				if (options == null)
					BrowserServices.Library.running.notifyChildrenChanged("parent");
				else
					BrowserServices.Library.running.notifyChildrenChanged("parent", options);
				return null;
			}
		});
	}

	public void testNotifyLoadsTheSubscriptionsAgain() throws Exception {
		connectToLibrary();
		final MediaBrowser.SubscriptionCallback all = new Children("all");
		subscribe("parent", null, all);
		subscribe("parent", page(1, 2), new Children("one"));
		waitFor(loaded, "all c0,c1,c2,c3,c4;one page1 c2,c3;");
		notifyChanged(null);
		waitFor(loaded, "all c0,c1,c2,c3,c4;one page1 c2,c3;");
		notifyChanged(page(0, 2));
		waitFor(loaded, "all c0,c1,c2,c3,c4;");
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.unsubscribe("parent", all);
				return null;
			}
		});
		notifyChanged(null);
		waitFor(loaded, "one page1 c2,c3;");
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.unsubscribe("parent");
				return null;
			}
		});
		notifyChanged(null);
		getItem("c3");
		waitFor(loaded, "c3/title c3/2;");
	}

	public void testGetItem() throws Exception {
		connectToLibrary();
		getItem("c3");
		waitFor(loaded, "c3/title c3/2;");
		getItem("unknown");
		waitFor(loaded, "c3/title c3/2;error unknown;");
		getItem("null");
		waitFor(loaded, "c3/title c3/2;error unknown;null;");
	}

	public void testGetItemWithoutAConnectionGivesAnErrorLater() throws Exception {
		browser = newBrowser(absentService(), null);
		onMain(new Callable<Object>() {
			@Override
			public Object call() {
				browser.getItem("id", new MediaBrowser.ItemCallback() {
					@Override
					public void onError(String id) {
						loaded.append("error " + id + ";");
					}
				});
				assertEquals("", loaded.toString());
				return null;
			}
		});
		waitFor(loaded, "error id;");
	}

	public void testCallsRejectWrongArguments() throws Exception {
		browser = newBrowser(absentService(), null);
		final MediaBrowser.SubscriptionCallback callback = new Children("a");
		final MediaBrowser.ItemCallback item = new MediaBrowser.ItemCallback() {
		};
		Runnable[] calls = {
			new Runnable() {
				@Override
				public void run() {
					browser.getItem("", item);
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.getItem("id", null);
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.subscribe("", callback);
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.subscribe("parent", null);
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.subscribe("parent", null, callback);
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.unsubscribe("");
				}
			},
			new Runnable() {
				@Override
				public void run() {
					browser.unsubscribe("parent", null);
				}
			},
		};
		for (int i = 0; i < calls.length; i++)
			assertEquals("call " + i, "IllegalArgumentException", thrownBy(calls[i]));
	}

	public void testUnsubscribeAcceptsAnUnknownParent() throws Exception {
		browser = newBrowser(absentService(), null);
		assertNull(thrownBy(new Runnable() {
			@Override
			public void run() {
				browser.unsubscribe("parent");
				browser.unsubscribe("parent", new Children("a"));
			}
		}));
	}

	public void testMediaItemNeedsADescriptionWithAnId() {
		assertEquals("IllegalArgumentException", thrownHere(new Runnable() {
			@Override
			public void run() {
				new MediaBrowser.MediaItem(null, 0);
			}
		}));
		assertEquals("IllegalArgumentException", thrownHere(new Runnable() {
			@Override
			public void run() {
				new MediaBrowser.MediaItem(new MediaDescription.Builder().setTitle("title").build(), 0);
			}
		}));
	}

	public void testMediaItemKeepsItsDataInAParcel() {
		Bundle extras = new Bundle();
		extras.putString("extra", "value");
		MediaDescription description = new MediaDescription.Builder().setMediaId("id").setTitle("title").setSubtitle("subtitle").setDescription("description")
				.setExtras(extras).setIconUri(Uri.parse("content://a/icon")).setMediaUri(Uri.parse("http://b/media")).build();
		MediaBrowser.MediaItem item = new MediaBrowser.MediaItem(description, MediaBrowser.MediaItem.FLAG_BROWSABLE);
		assertTrue(item.isBrowsable());
		assertFalse(item.isPlayable());
		Parcel parcel = Parcel.obtain();
		item.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		MediaBrowser.MediaItem copy = MediaBrowser.MediaItem.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		MediaDescription copied = copy.getDescription();
		assertEquals(MediaBrowser.MediaItem.FLAG_BROWSABLE, copy.getFlags());
		assertEquals("id", copy.getMediaId());
		assertEquals("title", copied.getTitle().toString());
		assertEquals("subtitle", copied.getSubtitle().toString());
		assertEquals("description", copied.getDescription().toString());
		assertEquals("value", copied.getExtras().getString("extra"));
		assertEquals(Uri.parse("content://a/icon"), copied.getIconUri());
		assertEquals(Uri.parse("http://b/media"), copied.getMediaUri());
		assertNull(copied.getIconBitmap());
	}
}
