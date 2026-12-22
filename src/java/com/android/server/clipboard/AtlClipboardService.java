package com.android.server.clipboard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.IClipboard;
import android.content.IOnPrimaryClipChangedListener;
import android.os.Parcel;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.text.TextUtils;

// Each app has its own clipboard.
public final class AtlClipboardService extends IClipboard.Stub {
	private final RemoteCallbackList<IOnPrimaryClipChangedListener> listeners = new RemoteCallbackList<>();
	private ClipData primaryClip;
	private String source;

	// A call through Binder copies the clip, and the spans of its text with it.
	private static ClipData copy(ClipData clip) {
		if (clip == null)
			return null;
		Parcel parcel = Parcel.obtain();
		try {
			clip.writeToParcel(parcel, 0);
			parcel.setDataPosition(0);
			return ClipData.CREATOR.createFromParcel(parcel);
		} finally {
			parcel.recycle();
		}
	}

	private synchronized void set(ClipData clip, String sourcePackage) {
		if (clip == null && primaryClip == null)
			return;
		primaryClip = clip;
		source = sourcePackage;
		if (clip != null) {
			clip.getDescription().setTimestamp(System.currentTimeMillis());
			clip.getDescription().setClassificationStatus(ClipDescription.CLASSIFICATION_NOT_PERFORMED);
		}
		int count = listeners.beginBroadcast();
		for (int i = 0; i < count; i++) {
			try {
				listeners.getBroadcastItem(i).dispatchPrimaryClipChanged();
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		}
		listeners.finishBroadcast();
	}

	@Override
	public void setPrimaryClip(ClipData clip, String callingPackage, int userId) {
		setPrimaryClipAsPackage(clip, callingPackage, userId, callingPackage);
	}

	@Override
	public void setPrimaryClipAsPackage(ClipData clip, String callingPackage, int userId, String sourcePackage) {
		if (clip.getItemCount() <= 0)
			throw new IllegalArgumentException("No items");
		set(copy(clip), sourcePackage);
	}

	@Override
	public void clearPrimaryClip(String callingPackage, int userId) {
		set(null, null);
	}

	@Override
	public synchronized ClipData getPrimaryClip(String pkg, int userId) {
		return copy(primaryClip);
	}

	@Override
	public synchronized ClipDescription getPrimaryClipDescription(String callingPackage, int userId) {
		ClipData clip = copy(primaryClip);
		return clip != null ? clip.getDescription() : null;
	}

	@Override
	public synchronized boolean hasPrimaryClip(String callingPackage, int userId) {
		return primaryClip != null;
	}

	@Override
	public void addPrimaryClipChangedListener(IOnPrimaryClipChangedListener listener, String callingPackage, int userId) {
		listeners.register(listener);
	}

	@Override
	public void removePrimaryClipChangedListener(IOnPrimaryClipChangedListener listener, String callingPackage, int userId) {
		listeners.unregister(listener);
	}

	@Override
	public synchronized boolean hasClipboardText(String callingPackage, int userId) {
		return primaryClip != null && !TextUtils.isEmpty(primaryClip.getItemAt(0).getText());
	}

	@Override
	public synchronized String getPrimaryClipSource(String callingPackage, int userId) {
		return source;
	}
}
