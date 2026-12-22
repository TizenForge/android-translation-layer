package android.app;

import android.compat.Compatibility;
import android.os.Build;

/* The answers of the PlatformCompat service for the @ChangeId constants of the framework classes. */
final class AtlCompatChanges implements Compatibility.BehaviorChangeDelegate {
	private final int targetSdk;

	private AtlCompatChanges(int targetSdk) {
		this.targetSdk = targetSdk;
	}

	static void install(int targetSdk) {
		Compatibility.setBehaviorChangeDelegate(new AtlCompatChanges(targetSdk));
	}

	@Override
	public void onChangeReported(long changeId) {}

	@Override
	public boolean isChangeEnabled(long changeId) {
		return targetSdk >= firstTargetSdk(changeId);
	}

	private static int firstTargetSdk(long changeId) {
		if (changeId == 136293963L /* AccessibilityServiceInfo.REQUEST_ACCESSIBILITY_BUTTON_CHANGE */
		    || changeId == 147798919L /* Toast.CHANGE_TEXT_TOASTS_IN_THE_SYSTEM */)
			return Build.VERSION_CODES.R;
		if (changeId == 156215187L /* InputMethodService.FINISH_INPUT_NO_FALLBACK_CONNECTION */
		    || changeId == 169273070L /* InlineSuggestionsRequest.IME_AUTOFILL_DEFAULT_SUPPORTED_LOCALES_IS_EMPTY */)
			return Build.VERSION_CODES.S;
		if (changeId == 163400105L /* TextViewOnReceiveContentListener.AUTOFILL_NON_TEXT_REQUIRES_ON_RECEIVE_CONTENT_LISTENER */)
			return Build.VERSION_CODES.S + 1;
		if (changeId == 171228096L /* EdgeEffect.USE_STRETCH_EDGE_EFFECT_BY_DEFAULT */)
			return Build.VERSION_CODES.BASE;
		return Build.VERSION_CODES.CUR_DEVELOPMENT;
	}
}
