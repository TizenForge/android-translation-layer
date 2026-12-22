package test.junit;

import android.app.DownloadManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.usb.UsbManager;
import android.media.AudioManager;
import android.media.metrics.LogSessionId;
import android.media.metrics.MediaMetricsManager;
import android.os.Build;
import android.os.Process;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.contentcapture.ContentCaptureSession;
import android.widget.FrameLayout;
import java.io.File;
import java.lang.reflect.Field;

public class SystemServiceTest extends ActivityCase {
	public void testServiceIsFoundByItsClass() {
		assertEquals(Context.AUDIO_SERVICE, context.getSystemServiceName(AudioManager.class));
		assertEquals(Context.LAYOUT_INFLATER_SERVICE, context.getSystemServiceName(LayoutInflater.class));
		assertEquals(Context.DOWNLOAD_SERVICE, context.getSystemServiceName(DownloadManager.class));
		assertNotNull(context.getSystemService(AudioManager.class));
		assertNotNull(context.getSystemService(DownloadManager.class));
		assertSame(context.getSystemService(Context.LAYOUT_INFLATER_SERVICE), context.getSystemService(LayoutInflater.class));
	}

	public void testOtherClassIsNoService() {
		assertNull(context.getSystemServiceName(String.class));
		assertNull(context.getSystemService(String.class));
	}

	// On ATL the TV input service is a lock in the process of the app.
	private static Object inputLock() {
		try {
			return Class.forName("com.android.server.tv.AtlTvInputManagerService");
		} catch (ClassNotFoundException e) {
			return new Object();
		}
	}

	public void testServiceDoesNotWaitForTheCreationOfAnotherService() throws Exception {
		final Context fresh = context.createConfigurationContext(context.getResources().getConfiguration());
		Thread creator = new Thread() {
			@Override
			public void run() {
				fresh.getSystemService(Context.TV_INPUT_SERVICE);
			}
		};
		final Object[] found = new Object[1];
		Thread other = new Thread() {
			@Override
			public void run() {
				found[0] = fresh.getSystemService(Context.POWER_SERVICE);
			}
		};
		synchronized (inputLock()) {
			creator.start();
			creator.join(500);
			other.start();
			other.join(5000);
			assertNotNull(found[0]);
		}
		creator.join();
	}

	// A TV can have no widget service, and then Android gives null.
	public void testAppWithoutAWidgetHasNoWidgetProvider() {
		AppWidgetManager widgets = AppWidgetManager.getInstance(context);
		if (widgets == null)
			return;
		assertTrue(widgets.getInstalledProvidersForPackage(context.getPackageName(), Process.myUserHandle()).isEmpty());
		assertFalse(widgets.isRequestPinAppWidgetSupported() && !context.getPackageManager().hasSystemFeature("android.software.app_widgets"));
		assertEquals(0, widgets.getAppWidgetIds(new ComponentName(context, "none")).length);
	}

	public void testNativeLibrariesAreNotInTheDataFolder() {
		String folder = context.getApplicationInfo().nativeLibraryDir;
		assertTrue(folder, new File(folder).isAbsolute());
		assertFalse(folder, folder.startsWith(context.getDataDir().getPath()));
	}

	// F-Droid compares this list with the features that an app requires, and SmartTube requires a USB host.
	// The emulator has no USB host.
	public void testUsbHostIsAnAvailableFeature() {
		boolean found = false;
		for (FeatureInfo feature : context.getPackageManager().getSystemAvailableFeatures())
			found |= PackageManager.FEATURE_USB_HOST.equals(feature.name);
		assertTrue(found || Build.HARDWARE.equals("ranchu"));
		assertNotNull(context.getSystemService(UsbManager.class).getDeviceList());
	}

	public void testMetricsServiceHasItsClassIfItExists() {
		Object metrics = context.getSystemService(Context.MEDIA_METRICS_SERVICE);
		assertTrue(metrics == null || metrics instanceof MediaMetricsManager);
		assertEquals("", LogSessionId.LOG_SESSION_ID_NONE.getStringId());
	}

	public void testSizeRangeHoldsTheSizeOfTheDisplay() {
		Display display = context.getSystemService(WindowManager.class).getDefaultDisplay();
		Point smallest = new Point();
		Point largest = new Point();
		Point size = new Point();
		display.getCurrentSizeRange(smallest, largest);
		display.getSize(size);
		assertTrue(smallest.x > 0 && smallest.y > 0);
		assertTrue(smallest.x <= largest.x && smallest.y <= largest.y);
		assertTrue(smallest.x <= Math.min(size.x, size.y) && Math.max(size.x, size.y) <= Math.max(largest.x, largest.y));
		assertEquals(PixelFormat.RGBA_8888, display.getPixelFormat());
	}

	public void testViewsHaveNoContentCapture() {
		final LogActivity activity = launch(LogActivity.class, "root");
		assertNull(activity.getSystemService("content_capture"));
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.setContentView(new View(activity));
			}
		});
		assertNull(activity.getWindow().getDecorView().getContentCaptureSession());
		assertNull(activity.findViewById(android.R.id.content).getContentCaptureSession());
		View detached = new View(activity);
		detached.setContentCaptureSession(null);
		assertNull(detached.getContentCaptureSession());
	}

	// The constructors of the sessions are hidden, so the test makes a session without a constructor.
	private static ContentCaptureSession newSession() throws Exception {
		Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
		Field field = unsafeClass.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		Object unsafe = field.get(null);
		Class<?> session = Class.forName("android.view.contentcapture.ChildContentCaptureSession");
		return (ContentCaptureSession)unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, session);
	}

	public void testChildTakesTheSessionOfItsParent() throws Exception {
		ContentCaptureSession session = newSession();
		FrameLayout root = new FrameLayout(context);
		FrameLayout middle = new FrameLayout(context);
		View leaf = new View(context);
		root.addView(middle);
		middle.addView(leaf);
		root.setContentCaptureSession(session);
		assertSame(session, leaf.getContentCaptureSession());
		assertSame(session, middle.getContentCaptureSession());
	}

	public void testOwnSessionComesBeforeTheParentSession() throws Exception {
		ContentCaptureSession parentSession = newSession();
		ContentCaptureSession ownSession = newSession();
		FrameLayout root = new FrameLayout(context);
		View leaf = new View(context);
		root.addView(leaf);
		root.setContentCaptureSession(parentSession);
		leaf.setContentCaptureSession(ownSession);
		assertSame(ownSession, leaf.getContentCaptureSession());
		assertSame(parentSession, root.getContentCaptureSession());
	}

	public void testFoundSessionStaysAfterTheParentChanges() throws Exception {
		ContentCaptureSession session = newSession();
		FrameLayout root = new FrameLayout(context);
		View leaf = new View(context);
		root.addView(leaf);
		assertNull(leaf.getContentCaptureSession());
		root.setContentCaptureSession(session);
		assertNull(leaf.getContentCaptureSession());
		View other = new View(context);
		root.addView(other);
		assertSame(session, other.getContentCaptureSession());
	}
}
