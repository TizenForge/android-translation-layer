/* Copyright (C) 2006 The Android Open Source Project */
package com.android.server.inputmethod;

import android.atl.AtlLoadedApp;
import android.atl.AtlPaths;
import android.app.ActivityThread;
import android.content.Intent;
import android.content.pm.PackageParser;
import android.content.res.Configuration;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.InputChannel;
import android.view.WindowManager.LayoutParams;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputMethod;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import com.android.internal.inputmethod.IBooleanResultCallback;
import com.android.internal.inputmethod.IIInputContentUriTokenResultCallback;
import com.android.internal.inputmethod.IInputMethodPrivilegedOperations;
import com.android.internal.inputmethod.IVoidResultCallback;
import com.android.internal.inputmethod.StartInputFlags;
import com.android.internal.view.IInputContext;
import com.android.internal.view.IInputMethod;
import com.android.internal.view.IInputMethodClient;
import com.android.internal.view.IInputMethodManager;
import com.android.internal.view.IInputMethodSession;
import com.android.internal.view.IInputSessionCallback;
import com.android.internal.view.InputBindResult;
import com.android.server.wm.AtlWindowManagerService;
import java.io.File;
import java.util.Collections;
import java.util.List;

// InputMethodManagerService for the one input method of the runtime, which runs in this process.
public final class AtlInputMethodManagerService extends IInputMethodManager.Default {
	private static final String TAG = "InputMethodManager";
	private static final String METHOD_ID = "com.android.inputmethod.leanback/.service.LeanbackImeService";

	private final Binder binder = new Binder();
	private final Handler handler = new Handler(Looper.getMainLooper(), null, true);
	private final Object lock = new Object();
	private final Binder methodToken = new Binder();
	private InputMethodInfo methodInfo;
	private InputMethodService service;
	private IInputMethod method;
	private boolean loading;
	private boolean loadFailed;

	private IInputMethodClient client;
	private IInputContext clientContext;
	private IInputContext inputContext;
	private int missingMethods;
	private EditorInfo attribute;
	private IInputMethodSession session;
	private InputChannel sessionChannel;
	private boolean sessionRequested;
	private boolean clientActive;
	private int sequence;
	private IBinder focusedWindow;

	private boolean showRequested;
	private boolean showExplicitlyRequested;
	private boolean showForced;
	private boolean inputShown;
	private int imeWindowVisibility;

	public AtlInputMethodManagerService() {
		binder.attachInterface(this, IInputMethodManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private static File methodFile() {
		String resources = System.getProperty("atl.framework.resources");
		File framework = resources != null ? new File(resources).getAbsoluteFile() : AtlPaths.framework_jar;
		return new File(framework.getParentFile(), "leanback-ime.apk");
	}

	private static String serviceClass(AtlLoadedApp app) {
		for (PackageParser.Service service : app.pkg.services) {
			if (service.intents == null)
				continue;
			for (PackageParser.IntentInfo intentInfo : service.intents)
				if (intentInfo.matchAction(InputMethod.SERVICE_INTERFACE))
					return service.className;
		}
		throw new IllegalStateException("no input method service in " + app.pkg.packageName);
	}

	private void load() {
		synchronized (lock) {
			if (method != null || loading || loadFailed)
				return;
			loading = true;
		}
		handler.post(new Runnable() {
			@Override
			public void run() {
				bindMethod();
			}
		});
	}

	private void bindMethod() {
		File apk = methodFile();
		try {
			InputMethodService created;
			String packageName;
			String className;
			if (AtlHostKeyboard.available()) {
				created = new AtlHostKeyboard();
				created.attachContext(new ContextThemeWrapper(ActivityThread.currentApplication(), com.android.internal.R.style.Theme_DeviceDefault_InputMethod));
				packageName = created.getPackageName();
				className = AtlHostKeyboard.class.getName();
			} else {
				AtlLoadedApp app = AtlLoadedApp.loadFromPath(apk.getPath(), null, apk.getPath());
				className = serviceClass(app);
				created = (InputMethodService)app.loadClass(className).newInstance();
				created.attachContext(app.createContext(com.android.internal.R.style.Theme_DeviceDefault_InputMethod));
				packageName = app.pkg.packageName;
			}
			AtlWindowManagerService.getInstance().addWindowToken(methodToken, LayoutParams.TYPE_INPUT_METHOD, Display.DEFAULT_DISPLAY, null);
			created.onCreate();
			IInputMethod bound = IInputMethod.Stub.asInterface(created.onBind(new Intent(InputMethod.SERVICE_INTERFACE)));
			bound.initializeInternal(methodToken, Display.DEFAULT_DISPLAY, new PrivilegedOperations(), 0);
			InputBinding binding = new InputBinding(null, clientContext.asBinder(), Process.myUid(), Process.myPid());
			bound.bindInput(binding);
			synchronized (lock) {
				methodInfo = new InputMethodInfo(packageName, className, packageName, null);
				service = created;
				method = bound;
				loading = false;
				if (client != null)
					requestSession();
			}
		} catch (Exception e) {
			Log.e(TAG, "cannot load the input method " + apk, e);
			synchronized (lock) {
				loading = false;
				loadFailed = true;
			}
		}
	}

	private void requestSession() throws RemoteException {
		if (sessionRequested)
			return;
		sessionRequested = true;
		final InputChannel[] channels = InputChannel.openInputChannelPair(client.toString());
		method.createSession(channels[1], new IInputSessionCallback.Stub() {
			@Override
			public void sessionCreated(IInputMethodSession created) throws RemoteException {
				synchronized (lock) {
					session = created;
					sessionChannel = channels[0];
					if (attribute != null)
						client.onBindMethod(attachInput(true));
				}
			}
		});
	}

	private InputBindResult attachInput(boolean initial) throws RemoteException {
		method.setSessionEnabled(session, true);
		method.startInput(new Binder(), inputContext, missingMethods, attribute, !initial);
		if (showRequested)
			showCurrentInput(focusedWindow, showFlags(), null);
		return new InputBindResult(InputBindResult.ResultCode.SUCCESS_WITH_IME_SESSION, session, sessionChannel.dup(), methodInfo.getId(), sequence, false);
	}

	private int showFlags() {
		return showForced ? InputMethodManager.SHOW_FORCED : showExplicitlyRequested ? 0 : InputMethodManager.SHOW_IMPLICIT;
	}

	// InputMethodManagerService.startInputUncheckedLocked. The input method loads at the first text editor.
	private InputBindResult startInput(IInputContext context, int missing, EditorInfo editor, int flags) throws RemoteException {
		if (loadFailed)
			return InputBindResult.NO_IME;
		if (method == null && !loading && (flags & StartInputFlags.IS_TEXT_EDITOR) == 0)
			return InputBindResult.NO_EDITOR;
		if (!clientActive) {
			clientActive = true;
			client.setActive(true, false, false);
		}
		if (++sequence <= 0)
			sequence = 1;
		inputContext = context;
		missingMethods = missing;
		attribute = editor;
		if (session != null)
			return attachInput((flags & StartInputFlags.INITIAL_CONNECTION) != 0);
		if (method != null) {
			requestSession();
			return new InputBindResult(InputBindResult.ResultCode.SUCCESS_WAITING_IME_SESSION, null, null, methodInfo.getId(), sequence, false);
		}
		load();
		return new InputBindResult(InputBindResult.ResultCode.SUCCESS_WAITING_IME_BINDING, null, null, METHOD_ID, sequence, false);
	}

	private boolean showCurrentInput(IBinder windowToken, int flags, ResultReceiver receiver) throws RemoteException {
		showRequested = true;
		if ((flags & InputMethodManager.SHOW_FORCED) != 0) {
			showExplicitlyRequested = true;
			showForced = true;
		} else if ((flags & InputMethodManager.SHOW_IMPLICIT) == 0) {
			showExplicitlyRequested = true;
		}
		if (method == null)
			return !loadFailed;
		// InputMethodManagerService.getImeShowFlags.
		int imeFlags = showForced ? InputMethod.SHOW_FORCED | InputMethod.SHOW_EXPLICIT : showExplicitlyRequested ? InputMethod.SHOW_EXPLICIT : 0;
		method.showSoftInput(new Binder(), imeFlags, receiver);
		inputShown = true;
		return true;
	}

	private boolean hideCurrentInput(int flags, ResultReceiver receiver) throws RemoteException {
		if ((flags & InputMethodManager.HIDE_IMPLICIT_ONLY) != 0 && (showExplicitlyRequested || showForced))
			return false;
		if (showForced && (flags & InputMethodManager.HIDE_NOT_ALWAYS) != 0)
			return false;
		boolean hide = method != null && (inputShown || (imeWindowVisibility & InputMethodService.IME_ACTIVE) != 0);
		if (hide)
			method.hideSoftInput(new Binder(), 0, receiver);
		inputShown = false;
		showRequested = false;
		showExplicitlyRequested = false;
		showForced = false;
		return hide;
	}

	@Override
	public void addClient(IInputMethodClient added, IInputContext context, int untrustedDisplayId) {
		synchronized (lock) {
			client = added;
			clientContext = context;
		}
	}

	private List<InputMethodInfo> methods() {
		synchronized (lock) {
			return methodInfo != null ? Collections.singletonList(methodInfo) : Collections.<InputMethodInfo>emptyList();
		}
	}

	@Override
	public List<InputMethodInfo> getInputMethodList(int userId) {
		return methods();
	}

	@Override
	public List<InputMethodInfo> getEnabledInputMethodList(int userId) {
		return methods();
	}

	@Override
	public List<InputMethodSubtype> getEnabledInputMethodSubtypeList(String imiId, boolean allowsImplicitlySelectedSubtypes) {
		return Collections.emptyList();
	}

	@Override
	public boolean showSoftInput(IInputMethodClient caller, IBinder windowToken, int flags, ResultReceiver receiver, int reason) throws RemoteException {
		synchronized (lock) {
			if (attribute == null && focusedWindow == null)
				return false;
			return showCurrentInput(windowToken, flags, receiver);
		}
	}

	@Override
	public boolean hideSoftInput(IInputMethodClient caller, IBinder windowToken, int flags, ResultReceiver receiver, int reason) throws RemoteException {
		synchronized (lock) {
			return hideCurrentInput(flags, receiver);
		}
	}

	// InputMethodManagerService.startInputOrWindowGainedFocusInternalLocked.
	@Override
	public InputBindResult startInputOrWindowGainedFocus(int reason, IInputMethodClient caller, IBinder windowToken, int flags, int softInputMode, int windowFlags, EditorInfo editor, IInputContext context, int missing, int targetSdkVersion) throws RemoteException {
		synchronized (lock) {
			if (!AtlWindowManagerService.getInstance().hasFocusedWindow())
				return InputBindResult.NOT_IME_TARGET_WINDOW;
			boolean sameWindow = focusedWindow == windowToken;
			boolean textEditor = (flags & StartInputFlags.IS_TEXT_EDITOR) != 0;
			if (sameWindow && textEditor) {
				if (editor != null)
					return startInput(context, missing, editor, flags);
				return new InputBindResult(InputBindResult.ResultCode.SUCCESS_REPORT_WINDOW_FOCUS_ONLY, null, null, null, -1, false);
			}
			focusedWindow = windowToken;
			boolean autoShow = (softInputMode & LayoutParams.SOFT_INPUT_MASK_ADJUST) == LayoutParams.SOFT_INPUT_ADJUST_RESIZE
				|| android.content.res.Resources.getSystem().getConfiguration().isLayoutSizeAtLeast(Configuration.SCREENLAYOUT_SIZE_LARGE);
			boolean forward = (softInputMode & LayoutParams.SOFT_INPUT_IS_FORWARD_NAVIGATION) != 0;
			// InputMethodUtils.isSoftInputModeStateVisibleAllowed.
			boolean visibleAllowed = targetSdkVersion < android.os.Build.VERSION_CODES.P || ((flags & StartInputFlags.VIEW_HAS_FOCUS) != 0 && textEditor);
			boolean show = false;
			switch (softInputMode & LayoutParams.SOFT_INPUT_MASK_STATE) {
				case LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED:
					if (!sameWindow && (!textEditor || !autoShow)) {
						if (LayoutParams.mayUseInputMethod(windowFlags))
							hideCurrentInput(InputMethodManager.HIDE_NOT_ALWAYS, null);
					} else if (textEditor && autoShow && forward) {
						show = true;
					}
					break;
				case LayoutParams.SOFT_INPUT_STATE_HIDDEN:
					if (forward)
						hideCurrentInput(0, null);
					break;
				case LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN:
					if (!sameWindow)
						hideCurrentInput(0, null);
					break;
				case LayoutParams.SOFT_INPUT_STATE_VISIBLE:
					show = forward && visibleAllowed;
					break;
				case LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE:
					show = !sameWindow && visibleAllowed;
					break;
			}
			InputBindResult result = InputBindResult.NULL_EDITOR_INFO;
			if (editor != null) {
				if (!show && sameWindow && (flags & StartInputFlags.WINDOW_GAINED_FOCUS) != 0)
					hideCurrentInput(0, null);
				result = startInput(context, missing, editor, flags);
			}
			if (show)
				showCurrentInput(windowToken, InputMethodManager.SHOW_IMPLICIT, null);
			return result;
		}
	}

	@Override
	public int getInputMethodWindowVisibleHeight() {
		return AtlWindowManagerService.getInstance().getInputMethodWindowVisibleHeight();
	}

	private final class PrivilegedOperations extends IInputMethodPrivilegedOperations.Stub {
		@Override
		public void setImeWindowStatusAsync(int visibility, int backDisposition) {
			synchronized (lock) {
				imeWindowVisibility = visibility;
			}
		}

		@Override
		public void reportStartInputAsync(IBinder startInputToken) {}

		@Override
		public void createInputContentUriToken(Uri contentUri, String packageName, IIInputContentUriTokenResultCallback callback) throws RemoteException {
			callback.onResult(null);
		}

		@Override
		public void reportFullscreenModeAsync(boolean fullscreen) {
			synchronized (lock) {
				try {
					if (client != null)
						client.reportFullscreenMode(fullscreen);
				} catch (RemoteException e) {
					throw e.rethrowFromSystemServer();
				}
			}
		}

		@Override
		public void setInputMethod(String id, IVoidResultCallback callback) throws RemoteException {
			callback.onResult();
		}

		@Override
		public void setInputMethodAndSubtype(String id, InputMethodSubtype subtype, IVoidResultCallback callback) throws RemoteException {
			callback.onResult();
		}

		@Override
		public void hideMySoftInput(int flags, IVoidResultCallback callback) throws RemoteException {
			synchronized (lock) {
				hideCurrentInput(flags, null);
			}
			callback.onResult();
		}

		@Override
		public void showMySoftInput(int flags, IVoidResultCallback callback) throws RemoteException {
			synchronized (lock) {
				showCurrentInput(focusedWindow, flags, null);
			}
			callback.onResult();
		}

		@Override
		public void updateStatusIconAsync(String packageName, int iconId) {}

		@Override
		public void switchToPreviousInputMethod(IBooleanResultCallback callback) throws RemoteException {
			callback.onResult(false);
		}

		@Override
		public void switchToNextInputMethod(boolean onlyCurrentIme, IBooleanResultCallback callback) throws RemoteException {
			callback.onResult(false);
		}

		@Override
		public void shouldOfferSwitchingToNextInputMethod(IBooleanResultCallback callback) throws RemoteException {
			callback.onResult(false);
		}

		@Override
		public void notifyUserActionAsync() {}

		@Override
		public void applyImeVisibilityAsync(IBinder showOrHideInputToken, boolean setVisible) {
			AtlWindowManagerService.getInstance().setInputMethodVisible(setVisible);
		}
	}
}
