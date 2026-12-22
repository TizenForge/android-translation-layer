package android.atl;

import android.graphics.Typeface;

// Android gets the font map from the system server. The build of the map takes 200 ms on the TV, so it runs while the main thread opens the app.
public class AtlFontLoader {
	private static final Thread thread = new Thread("SystemFonts") {
		@Override
		public void run() {
			Typeface.loadPreinstalledSystemFontMap();
		}
	};

	static void start() {
		thread.start();
	}

	public static void await() {
		boolean interrupted = false;
		while (thread.isAlive()) {
			try {
				thread.join();
			} catch (InterruptedException e) {
				interrupted = true;
			}
		}
		if (interrupted)
			Thread.currentThread().interrupt();
	}
}
