package android.atl;

/**
 * The app and ATL draw in one window of the TV, and only one thread can hold its context. An app can wait in a callback of
 * its surface for a thread that creates an EGL surface, so the main thread gives the context away for the callbacks.
 */
public final class AtlWindow {
	private AtlWindow() {}

	public static void lend() {
		native_lend(true);
	}

	public static void takeBack() {
		native_lend(false);
	}

	private static native void native_lend(boolean lend);
}
