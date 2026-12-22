package android.app;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.hardware.display.DisplayManagerGlobal;
import android.os.ParcelFileDescriptor;
import android.os.UserHandle;
import android.util.SparseArray;
import android.view.Display;
import android.view.InputEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeoutException;

// One process has the test and the app, so this class needs no connection to the accessibility service.
public final class UiAutomation {
	public static final int FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES = 0x00000001;
	public static final int FLAG_DONT_USE_ACCESSIBILITY = 0x00000002;

	public static final int ROTATION_FREEZE_CURRENT = -1;
	public static final int ROTATION_UNFREEZE = -2;
	public static final int ROTATION_FREEZE_0 = 0;
	public static final int ROTATION_FREEZE_90 = 1;
	public static final int ROTATION_FREEZE_180 = 2;
	public static final int ROTATION_FREEZE_270 = 3;

	public interface OnAccessibilityEventListener {
		void onAccessibilityEvent(AccessibilityEvent event);
	}

	public interface AccessibilityEventFilter {
		boolean accept(AccessibilityEvent event);
	}

	private final Instrumentation mInstrumentation;
	private AccessibilityServiceInfo mServiceInfo = new AccessibilityServiceInfo();
	private boolean mDestroyed;

	UiAutomation(Instrumentation instrumentation) {
		mInstrumentation = instrumentation;
	}

	void disconnect() {
		mDestroyed = true;
	}

	boolean isDestroyed() {
		return mDestroyed;
	}

	public boolean injectInputEvent(InputEvent event, boolean sync) {
		mInstrumentation.injectTrustedInputEvent(event);
		return true;
	}

	public boolean injectInputEvent(InputEvent event, boolean sync, boolean waitForAnimations) {
		return injectInputEvent(event, sync);
	}

	public void syncInputTransactions() {
		mInstrumentation.waitForIdleSync();
	}

	public void syncInputTransactions(boolean waitForAnimations) {
		mInstrumentation.waitForIdleSync();
	}

	// A television has one rotation.
	public boolean setRotation(int rotation) {
		if (rotation < ROTATION_UNFREEZE || rotation > ROTATION_FREEZE_270)
			throw new IllegalArgumentException("Invalid rotation.");
		return rotation == ROTATION_FREEZE_0 || rotation < 0;
	}

	public final AccessibilityServiceInfo getServiceInfo() {
		return mServiceInfo;
	}

	public final void setServiceInfo(AccessibilityServiceInfo info) {
		mServiceInfo = info;
	}

	// There is no accessibility service, so no event arrives.
	public void setOnAccessibilityEventListener(OnAccessibilityEventListener listener) {
	}

	public AccessibilityEvent executeAndWaitForEvent(Runnable command, AccessibilityEventFilter filter, long timeoutMillis) throws TimeoutException {
		command.run();
		throw new TimeoutException("Expected event not received within: " + timeoutMillis + " ms");
	}

	public AccessibilityNodeInfo getRootInActiveWindow() {
		return null;
	}

	public List<AccessibilityWindowInfo> getWindows() {
		return Collections.emptyList();
	}

	public SparseArray<List<AccessibilityWindowInfo>> getWindowsOnAllDisplays() {
		return new SparseArray<>();
	}

	public boolean performGlobalAction(int action) {
		return false;
	}

	public void setRunAsMonkey(boolean enable) {
	}

	public void waitForIdle(long idleTimeoutMillis, long globalTimeoutMillis) throws TimeoutException {
		mInstrumentation.waitForIdleSync();
	}

	// The app process has all permissions.
	public void adoptShellPermissionIdentity() {
	}

	public void adoptShellPermissionIdentity(String... permissions) {
	}

	public void dropShellPermissionIdentity() {
	}

	public void grantRuntimePermission(String packageName, String permission) {
	}

	public void grantRuntimePermissionAsUser(String packageName, String permission, UserHandle userHandle) {
	}

	public void revokeRuntimePermission(String packageName, String permission) {
	}

	public void revokeRuntimePermissionAsUser(String packageName, String permission, UserHandle userHandle) {
	}

	public ParcelFileDescriptor executeShellCommand(String command) {
		try {
			ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
			try (ParcelFileDescriptor.AutoCloseOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
				out.write(ShellCommand.run(mInstrumentation, command).getBytes());
			}
			return pipe[0];
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	public ParcelFileDescriptor[] executeShellCommandRw(String command) {
		try {
			ParcelFileDescriptor[] input = ParcelFileDescriptor.createPipe();
			input[0].close();
			return new ParcelFileDescriptor[] {executeShellCommand(command), input[1]};
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	public Bitmap takeScreenshot() {
		Display display = DisplayManagerGlobal.getInstance().getRealDisplay(Display.DEFAULT_DISPLAY);
		Point size = new Point();
		display.getRealSize(size);
		Bitmap screenshot = Bitmap.createBitmap(size.x, size.y, Bitmap.Config.ARGB_8888);
		boolean[] done = new boolean[1];
		mInstrumentation.runOnMainSync(() -> done[0] = nativeScreenshot(screenshot.getNativeInstance()));
		return done[0] ? screenshot : null;
	}

	private static native boolean nativeScreenshot(long bitmap);
}
