package android.app;

public class KeyguardManager {
	public boolean inKeyguardRestrictedInputMode() {
		return false;
	}

	public boolean isKeyguardLocked() {
		return false;
	}

	// The TV has no lock screen with a PIN, pattern or password.
	public boolean isKeyguardSecure() {
		return false;
	}

	public KeyguardLock newKeyguardLock(String tag) {
		return new KeyguardLock();
	}

	public boolean isDeviceSecure() {
		return false;
	}

	// Android also returns null for a device without a secure lock.
	public android.content.Intent createConfirmDeviceCredentialIntent(CharSequence title, CharSequence description) {
		return null;
	}

	public boolean isDeviceLocked() {
		return false;
	}

	public abstract static class KeyguardDismissCallback {
		public void onDismissError() {}
		public void onDismissSucceeded() {}
		public void onDismissCancelled() {}
	}

	public void requestDismissKeyguard(final Activity activity, final KeyguardDismissCallback callback) {
		if (callback == null)
			return;
		new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (!activity.isDestroyed())
					callback.onDismissError();
			}
		});
	}

	public class KeyguardLock {
		public void disableKeyguard() {}
		public void reenableKeyguard() {}
	}
}
