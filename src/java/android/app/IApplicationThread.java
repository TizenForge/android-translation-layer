package android.app;

import android.os.IBinder;
import android.os.IInterface;

/* All components run in the process of the app, so no object implements this interface. */
public interface IApplicationThread extends IInterface {
	public static abstract class Stub {
		public static IApplicationThread asInterface(IBinder binder) {
			return null;
		}
	}
}
