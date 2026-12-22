/* Copyright (C) 2007 The Android Open Source Project */
package com.android.server.wm;

import android.app.ActivityThread;
import android.app.Application;
import android.app.ResourcesManager;
import android.atl.AtlLoadedApp;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.Configuration;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import com.android.server.display.AtlDisplayManagerService;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.MergedConfiguration;
import android.util.Slog;
import android.view.Choreographer;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.Gravity;
import android.view.IWindow;
import android.view.IWindowFocusObserver;
import android.view.IWindowId;
import android.view.IWindowManager;
import android.view.IWindowSession;
import android.view.IWindowSessionCallback;
import android.view.InputChannel;
import android.view.InsetsSource;
import android.view.InsetsSourceControl;
import android.view.InsetsState;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.animation.Transformation;
import android.window.ClientWindowFrames;
import com.android.server.input.AtlInputDispatcher;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static android.view.WindowManager.LayoutParams.*;

// The window manager of this process: the window list, the layers, the tokens, the frames and the focus of WindowManagerService.
public final class AtlWindowManagerService extends IWindowManager.Default {
	private static final String TAG = "WindowManager";
	private static final int WINDOW_LAYER_MULTIPLIER = 10;
	private static final int TOAST_WINDOW_TIMEOUT = 3500;
	private static final int HAPTIC_MILLISECONDS = 20;
	private static final long MAX_ANIMATION_DURATION = 10 * 1000;

	private static final AtlWindowManagerService instance = new AtlWindowManagerService();

	private final Binder binder = new Binder();
	private final Object lock = new Object();
	private final Session session = new Session();
	private final ArrayList<WindowState> windows = new ArrayList<>();
	private final HashMap<IBinder, Integer> windowTokens = new HashMap<>();
	private final ArrayList<IBinder> appTokens = new ArrayList<>();
	private final ArrayList<IBinder> leavingTokens = new ArrayList<>();
	// The leaving apps that were above the new top app. They stay above it during their exit animation.
	private final ArrayList<IBinder> closingTokens = new ArrayList<>();
	private final HashMap<IBinder, Animation> appAnimations = new HashMap<>();
	private final HashMap<IBinder, Transformation> appTransformations = new HashMap<>();
	private final float[] matrixValues = new float[9];
	private IBinder openingToken;
	private boolean transitionPosted;
	private boolean transitionOverridden;
	private Context transitionContext;
	private int enterAnimation;
	private int exitAnimation;
	private final SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();
	private final Handler handler = new Handler(Looper.getMainLooper(), null, true);
	private final float[] animationScales = {1f, 1f, 1f};
	private SurfaceControl displayRoot;
	private SurfaceControl dimLayer;
	private IBinder focusedApp;
	private WindowState focusedWindow;
	private boolean inTouchMode;
	private boolean keepScreenOn;
	private boolean inputMethodVisible;
	private int hostPanelTop;
	private int nextWindow;

	private AtlWindowManagerService() {
		binder.attachInterface(this, IWindowManager.Stub.DESCRIPTOR);
	}

	public static AtlWindowManagerService getInstance() {
		return instance;
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	public Object getLock() {
		return lock;
	}

	private static native void nativeSetDisplayRoot(SurfaceControl root);
	private static native void nativeKeepScreenOn(boolean on);

	public final class WindowState {
		final IWindow client;
		final IBinder clientBinder;
		final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams();
		final Rect frame = new Rect();
		final Rect parentFrame = new Rect();
		final Rect displayFrame = new Rect();
		final Rect givenContentInsets = new Rect();
		final Region givenTouchableRegion = new Region();
		final ArrayList<IWindowFocusObserver> focusObservers = new ArrayList<>();
		final WindowId windowId = new WindowId(this);
		public final int id = ++nextWindow;
		public InputChannel inputChannel;
		WindowState parent;
		IBinder appToken;
		int type;
		int visibility;
		int requestedWidth;
		int requestedHeight;
		int touchableInsets;
		boolean relayoutCalled;
		boolean drawn;
		boolean orphan;
		boolean removed;
		boolean transformed;
		SurfaceControl surface;

		WindowState(IWindow client) {
			this.client = client;
			this.clientBinder = client.asBinder();
		}

		boolean shown() {
			return surface != null && drawn && visibility == View.VISIBLE && !orphan && (type != TYPE_INPUT_METHOD || inputMethodVisible) && appShown(appToken) && (parent == null || parent.shown());
		}

		boolean canReceiveKeys() {
			return (surface != null || (!relayoutCalled && visibility == View.VISIBLE)) && visibility == View.VISIBLE && !orphan
				&& (appToken == null || appTokens.contains(appToken)) && (attrs.flags & FLAG_NOT_FOCUSABLE) == 0;
		}

		public Rect getFrame() {
			return frame;
		}

		public int getFlags() {
			return attrs.flags;
		}

		public boolean isActivityWindow() {
			return type == TYPE_BASE_APPLICATION;
		}

		public boolean isRemoved() {
			return removed || orphan;
		}

		// WindowState.getSurfaceTouchableRegion: a modal window takes the touches outside its frame too.
		boolean takesTouchAt(int x, int y) {
			if (!shown() || (attrs.flags & FLAG_NOT_TOUCHABLE) != 0)
				return false;
			if (touchableInsets == ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
				return givenTouchableRegion.contains(x - frame.left, y - frame.top);
			if ((attrs.flags & (FLAG_NOT_TOUCH_MODAL | FLAG_NOT_FOCUSABLE)) == 0)
				return true;
			return frame.contains(x, y);
		}

		@Override
		public String toString() {
			return "Window{" + id + " " + attrs.getTitle() + "}";
		}
	}

	private static DisplayInfo displayInfo() {
		return DisplayManagerGlobal.getInstance().getDisplayInfo(Display.DEFAULT_DISPLAY);
	}

	private static int targetSdk() {
		return AtlLoadedApp.getPrimaryApplication().pkg.applicationInfo.targetSdkVersion;
	}

	private static boolean isSubType(int type) {
		return type >= FIRST_SUB_WINDOW && type <= LAST_SUB_WINDOW;
	}

	private static boolean isAppType(int type) {
		return type >= FIRST_APPLICATION_WINDOW && type <= LAST_APPLICATION_WINDOW;
	}

	private boolean appShown(IBinder token) {
		return token == null || appTokens.contains(token) || leavingTokens.contains(token);
	}

	private WindowState find(IBinder client) {
		for (WindowState win : windows)
			if (win.clientBinder == client)
				return win;
		return null;
	}

	// WindowManagerPolicy.getSubWindowLayerFromTypeLw.
	private static int subLayer(int type) {
		switch (type) {
			case TYPE_APPLICATION_MEDIA:
				return -2;
			case TYPE_APPLICATION_MEDIA_OVERLAY:
				return -1;
			case TYPE_APPLICATION_PANEL:
			case TYPE_APPLICATION_ATTACHED_DIALOG:
				return 1;
			case TYPE_APPLICATION_SUB_PANEL:
				return 2;
			case TYPE_APPLICATION_ABOVE_SUB_PANEL:
				return 3;
			default:
				return 0;
		}
	}

	// WindowManagerPolicy.getWindowLayerFromTypeLw for a window that an app without system permissions adds.
	private static int windowLayer(int type) {
		if (isAppType(type))
			return 2;
		switch (type) {
			case TYPE_WALLPAPER:
				return 1;
			case TYPE_PHONE:
				return 3;
			case TYPE_SEARCH_BAR:
				return 4;
			case TYPE_SYSTEM_DIALOG:
				return 7;
			case TYPE_TOAST:
				return 8;
			case TYPE_PRIORITY_PHONE:
				return 9;
			case TYPE_SYSTEM_ALERT:
			case TYPE_SYSTEM_ERROR:
				return 10;
			case TYPE_SYSTEM_OVERLAY:
				return 11;
			case TYPE_APPLICATION_OVERLAY:
				return 12;
			case TYPE_INPUT_METHOD:
				return 15;
			case TYPE_INPUT_METHOD_DIALOG:
				return 16;
			default:
				return 3;
		}
	}

	private void addWithChildren(ArrayList<WindowState> result, WindowState parent) {
		for (int layer = -2; layer <= 3; layer++) {
			if (layer == 0)
				result.add(parent);
			// On a negative sublayer a newer window goes below the older ones.
			for (int i = 0; i < windows.size(); i++) {
				WindowState win = windows.get(layer < 0 ? windows.size() - 1 - i : i);
				if (win.parent == parent && !win.orphan && subLayer(win.type) == layer)
					addWithChildren(result, win);
			}
		}
	}

	private void addApp(ArrayList<WindowState> result, IBinder token) {
		for (int pass = 0; pass < 2; pass++)
			for (WindowState win : windows)
				if (win.parent == null && !win.orphan && win.appToken == token && (win.type == TYPE_BASE_APPLICATION) == (pass == 0))
					addWithChildren(result, win);
	}

	// The windows from the bottom: the apps of the activity stack, then the system windows by layer.
	private ArrayList<WindowState> zOrder() {
		ArrayList<WindowState> result = new ArrayList<>();
		for (IBinder token : leavingTokens)
			if (!closingTokens.contains(token))
				addApp(result, token);
		for (int i = appTokens.size() - 1; i >= 0; i--)
			addApp(result, appTokens.get(i));
		for (IBinder token : closingTokens)
			addApp(result, token);
		for (int layer = 1; layer <= 16; layer++)
			for (WindowState win : windows)
				if (win.parent == null && !win.orphan && win.appToken == null && windowLayer(win.type) == layer)
					addWithChildren(result, win);
		return result;
	}

	private static boolean isSystemAlertType(int type) {
		return type == TYPE_PHONE || type == TYPE_SYSTEM_ALERT || type == TYPE_SYSTEM_OVERLAY || type == TYPE_PRIORITY_PHONE || type == TYPE_SYSTEM_ERROR || type == TYPE_APPLICATION_OVERLAY;
	}

	// PhoneWindowManager.checkAddPermission for an app without system permissions.
	private static int checkAddPermission(int type) {
		if (!isAppType(type) && !isSubType(type) && !(type >= FIRST_SYSTEM_WINDOW && type <= LAST_SYSTEM_WINDOW))
			return WindowManagerGlobal.ADD_INVALID_TYPE;
		if (type < FIRST_SYSTEM_WINDOW)
			return WindowManagerGlobal.ADD_OKAY;
		if (!isSystemAlertType(type)) {
			switch (type) {
				case TYPE_TOAST:
				case TYPE_INPUT_METHOD:
				case TYPE_WALLPAPER:
				case TYPE_PRESENTATION:
				case TYPE_PRIVATE_PRESENTATION:
				case TYPE_VOICE_INTERACTION:
				case TYPE_ACCESSIBILITY_OVERLAY:
				case TYPE_QS_DIALOG:
				case TYPE_NAVIGATION_BAR_PANEL:
					return WindowManagerGlobal.ADD_OKAY;
				default:
					return WindowManagerGlobal.ADD_PERMISSION_DENIED;
			}
		}
		if (type != TYPE_APPLICATION_OVERLAY && targetSdk() >= Build.VERSION_CODES.O)
			return WindowManagerGlobal.ADD_PERMISSION_DENIED;
		Application application = AtlLoadedApp.getPrimaryApplication().getApplication();
		return Settings.canDrawOverlays(application) ? WindowManagerGlobal.ADD_OKAY : WindowManagerGlobal.ADD_PERMISSION_DENIED;
	}

	public IBinder getFocusedClient() {
		synchronized (lock) {
			WindowState focused = AtlInputDispatcher.getInstance().getFocusedWindow();
			return focused == null ? null : focused.clientBinder;
		}
	}

	public Rect getClientFrame(IBinder client) {
		synchronized (lock) {
			WindowState win = find(client);
			return win == null ? new Rect() : new Rect(win.frame);
		}
	}

	private int tokenType(IBinder token) {
		if (token == null)
			return 0;
		Integer type = windowTokens.get(token);
		if (type != null)
			return type;
		return ActivityThread.hasActivityRecord(token) ? TYPE_BASE_APPLICATION : 0;
	}

	// WindowManagerService.addWindow.
	private int checkAdd(WindowState win, int displayId) {
		int type = win.attrs.type;
		int result = checkAddPermission(type);
		if (result != WindowManagerGlobal.ADD_OKAY)
			return result;
		Display display = DisplayManagerGlobal.getInstance().getRealDisplay(displayId);
		if (display == null)
			return WindowManagerGlobal.ADD_INVALID_DISPLAY;
		if (find(win.clientBinder) != null)
			return WindowManagerGlobal.ADD_DUPLICATE_ADD;
		WindowState parent = null;
		if (isSubType(type)) {
			parent = find(win.attrs.token);
			if (parent == null || isSubType(parent.type))
				return WindowManagerGlobal.ADD_BAD_SUBWINDOW_TOKEN;
		}
		if (type == TYPE_PRIVATE_PRESENTATION && (display.getFlags() & Display.FLAG_PRIVATE) == 0)
			return WindowManagerGlobal.ADD_PERMISSION_DENIED;
		if (type == TYPE_PRESENTATION && !display.isPublicPresentation())
			return WindowManagerGlobal.ADD_INVALID_DISPLAY;
		IBinder token = parent != null ? parent.attrs.token : win.attrs.token;
		int rootType = parent != null ? parent.type : type;
		int tokenType = tokenType(token);
		if (tokenType == 0) {
			switch (rootType) {
				case TYPE_INPUT_METHOD:
				case TYPE_VOICE_INTERACTION:
				case TYPE_WALLPAPER:
				case TYPE_QS_DIALOG:
				case TYPE_ACCESSIBILITY_OVERLAY:
					return WindowManagerGlobal.ADD_BAD_APP_TOKEN;
				default:
					if (isAppType(rootType) || (type == TYPE_TOAST && targetSdk() >= Build.VERSION_CODES.O))
						return WindowManagerGlobal.ADD_BAD_APP_TOKEN;
			}
		} else if (isAppType(rootType)) {
			if (tokenType != TYPE_BASE_APPLICATION)
				return WindowManagerGlobal.ADD_NOT_APP_TOKEN;
			// An app has no starting data for its activity.
			if (type == TYPE_APPLICATION_STARTING)
				return WindowManagerGlobal.ADD_DUPLICATE_ADD;
			win.appToken = token;
		} else if ((rootType == TYPE_INPUT_METHOD || rootType == TYPE_VOICE_INTERACTION || rootType == TYPE_WALLPAPER || rootType == TYPE_ACCESSIBILITY_OVERLAY || rootType == TYPE_QS_DIALOG) && tokenType != rootType) {
			return WindowManagerGlobal.ADD_BAD_APP_TOKEN;
		} else if (type == TYPE_TOAST && targetSdk() >= Build.VERSION_CODES.O && tokenType != TYPE_TOAST) {
			return WindowManagerGlobal.ADD_BAD_APP_TOKEN;
		}
		// DisplayPolicy.validateAddingWindowLw: only the recents app or the status bar service adds a navigation bar panel.
		if (type == TYPE_NAVIGATION_BAR_PANEL)
			throw new SecurityException("DisplayPolicy: uid " + Process.myUid() + " does not have android.permission.STATUS_BAR_SERVICE.");
		win.parent = parent;
		return WindowManagerGlobal.ADD_OKAY;
	}

	// DisplayPolicy.adjustWindowParamsLw.
	private static void adjustWindowParams(WindowManager.LayoutParams attrs) {
		if (attrs.type == TYPE_SYSTEM_OVERLAY) {
			attrs.flags |= FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE;
			attrs.flags &= ~FLAG_WATCH_OUTSIDE_TOUCH;
		} else if (attrs.type == TYPE_TOAST) {
			if (attrs.hideTimeoutMilliseconds < 0 || attrs.hideTimeoutMilliseconds > TOAST_WINDOW_TIMEOUT)
				attrs.hideTimeoutMilliseconds = TOAST_WINDOW_TIMEOUT;
			attrs.flags |= FLAG_NOT_TOUCHABLE;
		}
	}

	private WindowState inputMethodWindow() {
		for (WindowState win : windows)
			if (win.type == TYPE_INPUT_METHOD && win.shown())
				return win;
		return null;
	}

	// The host keyboard has no window: the host gives the top of its panel.
	private Rect imeFrame(DisplayInfo info) {
		WindowState ime = inputMethodWindow();
		if (ime != null) {
			Rect frame = new Rect(ime.frame);
			frame.top = Math.min(frame.bottom, frame.top + ime.givenContentInsets.top);
			return frame;
		}
		if (hostPanelTop > 0 && hostPanelTop < info.logicalHeight)
			return new Rect(0, hostPanelTop, info.logicalWidth, info.logicalHeight);
		return null;
	}

	public void setHostPanelTop(int top) {
		synchronized (lock) {
			if (hostPanelTop == top)
				return;
			hostPanelTop = top;
			insetsChanged();
		}
	}

	private InsetsState insetsFor(WindowState win) {
		InsetsState state = new InsetsState();
		DisplayInfo info = displayInfo();
		state.setDisplayFrame(new Rect(0, 0, info.logicalWidth, info.logicalHeight));
		Rect frame = imeFrame(info);
		if (frame != null && (win == null || windowLayer(win.type) < windowLayer(TYPE_INPUT_METHOD))) {
			InsetsSource source = state.getSource(InsetsState.ITYPE_IME);
			source.setFrame(frame);
			source.setVisible(true);
		}
		return state;
	}

	// DisplayPolicy.layoutWindowLw and WindowState.computeFrame for a full screen task on a display without system bars.
	private void computeFrame(WindowState win) {
		WindowManager.LayoutParams attrs = win.attrs;
		DisplayInfo info = displayInfo();
		InsetsState insets = insetsFor(win);
		Rect display = win.displayFrame;
		ViewRootImpl.computeWindowBounds(attrs, insets, new Rect(0, 0, info.logicalWidth, info.logicalHeight), display);
		if (win.parent == null) {
			win.parentFrame.set(display);
			if ((attrs.privateFlags & PRIVATE_FLAG_INSET_PARENT_FRAME_BY_IME) != 0) {
				InsetsSource source = insets.peekSource(InsetsState.ITYPE_IME);
				if (source != null)
					win.parentFrame.inset(source.calculateInsets(win.parentFrame, false));
			}
		} else {
			win.parentFrame.set((attrs.flags & FLAG_LAYOUT_IN_SCREEN) == 0 ? win.parent.frame : display);
		}
		if ((attrs.flags & FLAG_LAYOUT_NO_LIMITS) != 0 && attrs.type != TYPE_SYSTEM_ERROR)
			display.set(-10000, -10000, 10000, 10000);
		int pw = win.parentFrame.width();
		int ph = win.parentFrame.height();
		boolean scaled = (attrs.flags & FLAG_SCALED) != 0;
		int w = scaled ? (attrs.width < 0 ? pw : attrs.width) : attrs.width == MATCH_PARENT ? pw : win.requestedWidth;
		int h = scaled ? (attrs.height < 0 ? ph : attrs.height) : attrs.height == MATCH_PARENT ? ph : win.requestedHeight;
		Gravity.apply(attrs.gravity, w, h, win.parentFrame, (int)(attrs.x + attrs.horizontalMargin * pw), (int)(attrs.y + attrs.verticalMargin * ph), win.frame);
		Gravity.applyDisplay(attrs.gravity, display, win.frame);
	}

	private static void fillFrames(WindowState win, ClientWindowFrames out) {
		out.frame.set(win.frame);
		out.displayFrame.set(win.displayFrame);
		out.backdropFrame.set(0, 0, win.frame.width(), win.frame.height());
	}

	private static void fillConfiguration(MergedConfiguration out) {
		Configuration global = ResourcesManager.getInstance().getConfiguration();
		out.setConfiguration(global != null ? global : Configuration.EMPTY, Configuration.EMPTY);
	}

	private void relayoutChildren(WindowState parent) {
		for (WindowState win : windows) {
			if (win.parent != parent || !win.relayoutCalled)
				continue;
			Rect old = new Rect(win.frame);
			computeFrame(win);
			if (!old.equals(win.frame)) {
				sendResized(win);
				relayoutChildren(win);
			}
		}
	}

	private static void sendResized(WindowState win) {
		ClientWindowFrames frames = new ClientWindowFrames();
		fillFrames(win, frames);
		MergedConfiguration configuration = new MergedConfiguration();
		fillConfiguration(configuration);
		try {
			win.client.resized(frames, false, configuration, false, false, Display.DEFAULT_DISPLAY);
		} catch (RemoteException e) {
			throw e.rethrowFromSystemServer();
		}
	}

	private void insetsChanged() {
		for (WindowState win : windows) {
			if (!win.relayoutCalled)
				continue;
			Rect old = new Rect(win.frame);
			computeFrame(win);
			if (!old.equals(win.frame))
				sendResized(win);
			try {
				win.client.insetsChanged(insetsFor(win), false, false);
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		}
	}

	private SurfaceControl displayRoot() {
		if (displayRoot == null) {
			displayRoot = new SurfaceControl.Builder().setName("Display").setContainerLayer().setHidden(false).setCallsite(TAG).build();
			nativeSetDisplayRoot(displayRoot);
		}
		return displayRoot;
	}

	private void createSurface(WindowState win) {
		int format = (win.attrs.flags & FLAG_HARDWARE_ACCELERATED) != 0 ? PixelFormat.TRANSLUCENT : win.attrs.format;
		win.surface = new SurfaceControl.Builder().setParent(displayRoot()).setName(String.valueOf(win.attrs.getTitle())).setFormat(format).setBLASTLayer().setHidden(true).setCallsite(TAG).build();
		win.drawn = false;
		win.transformed = false;
	}

	private void destroySurface(WindowState win) {
		if (win.surface == null)
			return;
		transaction.remove(win.surface);
		win.surface = null;
		win.drawn = false;
	}

	// The state of all windows goes to the compositor, and the focus and the display follow it.
	private void update() {
		ArrayList<WindowState> order = zOrder();
		WindowState dimmer = null;
		float refreshRate = 0;
		int modeId = 0;
		boolean screenOn = false;
		for (int i = 0; i < order.size(); i++) {
			WindowState win = order.get(i);
			if (win.surface == null)
				continue;
			boolean shown = win.shown();
			Rect insets = win.attrs.surfaceInsets;
			transaction.setLayer(win.surface, (i + 1) * WINDOW_LAYER_MULTIPLIER);
			Transformation animation = win.appToken != null ? appTransformations.get(win.appToken) : null;
			if (animation != null) {
				applyTransformation(win, animation);
			} else {
				if (win.transformed) {
					transaction.setMatrix(win.surface, 1, 0, 0, 1);
					win.transformed = false;
				}
				transaction.setPosition(win.surface, win.frame.left - insets.left, win.frame.top - insets.top);
				transaction.setAlpha(win.surface, win.attrs.alpha);
			}
			transaction.setVisibility(win.surface, shown);
			if (!shown)
				continue;
			if ((win.attrs.flags & FLAG_DIM_BEHIND) != 0)
				dimmer = win;
			if ((win.attrs.flags & FLAG_KEEP_SCREEN_ON) != 0)
				screenOn = true;
			if (win.attrs.preferredRefreshRate != 0)
				refreshRate = win.attrs.preferredRefreshRate;
			if (win.attrs.preferredDisplayModeId != 0)
				modeId = win.attrs.preferredDisplayModeId;
		}
		if (dimmer != null && dimLayer == null) {
			dimLayer = new SurfaceControl.Builder().setParent(displayRoot()).setColorLayer().setName("Dim Layer").setCallsite(TAG).build();
			transaction.setColor(dimLayer, new float[] {0, 0, 0});
		}
		if (dimLayer != null) {
			transaction.setVisibility(dimLayer, dimmer != null);
			if (dimmer != null) {
				transaction.setLayer(dimLayer, (order.indexOf(dimmer) + 1) * WINDOW_LAYER_MULTIPLIER - 1);
				transaction.setAlpha(dimLayer, dimmer.attrs.dimAmount);
			}
		}
		transaction.apply();
		if (screenOn != keepScreenOn) {
			keepScreenOn = screenOn;
			nativeKeepScreenOn(screenOn);
		}
		AtlDisplayManagerService.setDisplayProperties(Display.DEFAULT_DISPLAY, true, refreshRate, modeId);
		updateFocus(order);
	}

	// DisplayContent.findFocusedWindow: the top window that can receive keys, but no window of an app below the focused app.
	private WindowState findFocus(ArrayList<WindowState> order) {
		for (int i = order.size() - 1; i >= 0; i--) {
			WindowState win = order.get(i);
			if (!win.canReceiveKeys())
				continue;
			if (focusedApp != null && win.appToken != null && win.appToken != focusedApp && appTokens.indexOf(win.appToken) > appTokens.indexOf(focusedApp))
				return null;
			return win;
		}
		return null;
	}

	private void updateFocus(ArrayList<WindowState> order) {
		WindowState target = findFocus(order);
		WindowState old = focusedWindow;
		focusedWindow = target;
		// InputMonitor.updateInputFocusRequest and FocusResolver: a window without a surface does not ask for the focus, and a window gets it when it is on the screen.
		WindowState current = AtlInputDispatcher.getInstance().getFocusedWindow();
		WindowState next = target != null && target.surface != null && target.inputChannel != null ? target : current;
		AtlInputDispatcher.getInstance().setFocusedWindow(next != null && next.shown() && next.canReceiveKeys() ? next : null, inTouchMode, focusedApp);
		if (old != target) {
			notifyFocusObservers(old, false);
			notifyFocusObservers(target, true);
		}
	}

	private static void notifyFocusObservers(WindowState win, boolean gained) {
		if (win == null)
			return;
		for (IWindowFocusObserver observer : win.focusObservers) {
			try {
				if (gained)
					observer.focusGained(win.windowId.asBinder());
				else
					observer.focusLost(win.windowId.asBinder());
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		}
	}

	private void setAppVisible(IBinder token, boolean visible) {
		for (WindowState win : windows)
			if (win.appToken == token) {
				try {
					win.client.dispatchAppVisibility(visible);
				} catch (RemoteException e) {
					throw e.rethrowFromSystemServer();
				}
			}
	}

	private WindowState mainWindow(IBinder token) {
		for (WindowState win : windows)
			if (win.appToken == token && win.type == TYPE_BASE_APPLICATION)
				return win;
		return null;
	}

	// WindowAnimationSpec.apply: the animation transforms all windows of the app around the origin of its main window.
	private void applyTransformation(WindowState win, Transformation animation) {
		Rect insets = win.attrs.surfaceInsets;
		WindowState main = mainWindow(win.appToken);
		float originX = main != null ? main.frame.left : 0;
		float originY = main != null ? main.frame.top : 0;
		float[] position = {win.frame.left - insets.left - originX, win.frame.top - insets.top - originY};
		Matrix matrix = animation.getMatrix();
		matrix.mapPoints(position);
		matrix.getValues(matrixValues);
		transaction.setMatrix(win.surface, matrixValues[Matrix.MSCALE_X], matrixValues[Matrix.MSKEW_Y], matrixValues[Matrix.MSKEW_X], matrixValues[Matrix.MSCALE_Y]);
		transaction.setPosition(win.surface, originX + position[0], originY + position[1]);
		transaction.setAlpha(win.surface, win.attrs.alpha * animation.getAlpha());
		win.transformed = true;
	}

	// AppTransition.overridePendingAppTransition: the next activity transition of the app plays these animations.
	public void overridePendingTransition(Context context, int enterAnim, int exitAnim) {
		synchronized (lock) {
			transitionOverridden = true;
			transitionContext = context;
			enterAnimation = enterAnim;
			exitAnimation = exitAnim;
		}
		// Android ignores the call when no transition is set. An activity start or finish in this message sets one.
		handler.post(new Runnable() {
			@Override
			public void run() {
				synchronized (lock) {
					if (openingToken == null && leavingTokens.isEmpty() && !ActivityThread.isAppTransitionSet())
						clearOverride();
				}
			}
		});
	}

	private void clearOverride() {
		transitionOverridden = false;
		transitionContext = null;
	}

	public boolean isAppTransitionRunning() {
		synchronized (lock) {
			return transitionPosted || !appAnimations.isEmpty();
		}
	}

	private Animation loadAnimation(int resource) {
		if (!transitionOverridden || resource == 0)
			return null;
		try {
			return AnimationUtils.loadAnimation(transitionContext, resource);
		} catch (Resources.NotFoundException e) {
			Slog.w(TAG, "no transition animation " + Integer.toHexString(resource), e);
			return null;
		}
	}

	private void startAnimation(IBinder token, Animation animation, long now) {
		WindowState main = mainWindow(token);
		DisplayInfo display = displayInfo();
		int width = main != null ? main.frame.width() : display.logicalWidth;
		int height = main != null ? main.frame.height() : display.logicalHeight;
		animation.initialize(width, height, display.logicalWidth, display.logicalHeight);
		animation.restrictDuration(MAX_ANIMATION_DURATION);
		animation.scaleCurrentDuration(animationScales[1]);
		animation.setStartTime(now);
		Transformation transformation = new Transformation();
		animation.getTransformation(now, transformation);
		appAnimations.put(token, animation);
		appTransformations.put(token, transformation);
	}

	private void hideApp(IBinder token) {
		leavingTokens.remove(token);
		closingTokens.remove(token);
		setAppVisible(token, false);
	}

	private final Choreographer.FrameCallback animationFrame = new Choreographer.FrameCallback() {
		@Override
		public void doFrame(long frameTimeNanos) {
			synchronized (lock) {
				if (appAnimations.isEmpty())
					return;
				long now = AnimationUtils.currentAnimationTimeMillis();
				boolean more = false;
				for (IBinder token : appAnimations.keySet())
					more |= appAnimations.get(token).getTransformation(now, appTransformations.get(token));
				if (!more) {
					endAnimations();
					return;
				}
				update();
				Choreographer.getInstance().postFrameCallback(this);
			}
		}
	};

	// The exit animation ends, then the app hides and the activity stops.
	private void endAnimations() {
		if (appAnimations.isEmpty())
			return;
		for (IBinder token : new ArrayList<>(appAnimations.keySet()))
			if (leavingTokens.contains(token))
				hideApp(token);
		appAnimations.clear();
		appTransformations.clear();
		update();
		ActivityThread.reportAppTransitionFinished();
	}

	private final Runnable postedTransition = new Runnable() {
		@Override
		public void run() {
			synchronized (lock) {
				transitionPosted = false;
				startTransition();
				update();
				if (appAnimations.isEmpty())
					ActivityThread.reportAppTransitionFinished();
			}
		}
	};

	// The transition starts in a later message, so an overridePendingTransition after finish() still applies.
	private void postTransition() {
		if (transitionPosted)
			return;
		transitionPosted = true;
		handler.post(postedTransition);
	}

	// The apps that left the stack stay on the screen until the top app has drawn its window. Then the transition animations play.
	private void startTransition() {
		if (transitionPosted || !appAnimations.isEmpty())
			return;
		if (leavingTokens.isEmpty() && openingToken == null)
			return;
		IBinder top = appTokens.isEmpty() ? null : appTokens.get(0);
		if (top != null) {
			WindowState main = mainWindow(top);
			if (main == null || !main.shown())
				return;
		}
		long now = AnimationUtils.currentAnimationTimeMillis();
		Animation enter = top != null && openingToken == top ? loadAnimation(enterAnimation) : null;
		openingToken = null;
		for (IBinder token : new ArrayList<>(leavingTokens)) {
			Animation exit = top != null ? loadAnimation(exitAnimation) : null;
			if (exit == null) {
				hideApp(token);
				continue;
			}
			startAnimation(token, exit, now);
			if (exit.getZAdjustment() == Animation.ZORDER_TOP && !closingTokens.contains(token))
				closingTokens.add(token);
		}
		if (enter != null) {
			startAnimation(top, enter, now);
			if (enter.getZAdjustment() == Animation.ZORDER_TOP)
				closingTokens.clear();
		}
		clearOverride();
		if (!appAnimations.isEmpty())
			handler.post(new Runnable() {
				@Override
				public void run() {
					Choreographer.getInstance().postFrameCallback(animationFrame);
				}
			});
	}

	public void setActivityStack(List<IBinder> topFirst, IBinder focused) {
		synchronized (lock) {
			endAnimations();
			IBinder oldTop = appTokens.isEmpty() ? null : appTokens.get(0);
			IBinder newTop = topFirst.isEmpty() ? null : topFirst.get(0);
			for (IBinder token : appTokens)
				if (!topFirst.contains(token) && mainWindow(token) != null) {
					leavingTokens.add(token);
					if (appTokens.indexOf(token) < appTokens.indexOf(newTop))
						closingTokens.add(token);
				}
			for (IBinder token : topFirst) {
				leavingTokens.remove(token);
				closingTokens.remove(token);
				if (!appTokens.contains(token))
					setAppVisible(token, true);
			}
			if (newTop != null && newTop != oldTop)
				openingToken = newTop;
			appTokens.clear();
			appTokens.addAll(topFirst);
			focusedApp = focused;
			postTransition();
			update();
		}
	}

	// InputDispatcher.findTouchedWindowAtLocationLocked.
	public WindowState touchedWindow(int x, int y, List<WindowState> outside) {
		synchronized (lock) {
			ArrayList<WindowState> order = zOrder();
			for (int i = order.size() - 1; i >= 0; i--) {
				WindowState win = order.get(i);
				if (win.inputChannel == null)
					continue;
				if (win.takesTouchAt(x, y))
					return win;
				if (outside != null && win.shown() && (win.attrs.flags & FLAG_WATCH_OUTSIDE_TOUCH) != 0)
					outside.add(win);
			}
			return null;
		}
	}

	public boolean hasFocusedWindow() {
		synchronized (lock) {
			return focusedWindow != null;
		}
	}

	// WindowManagerInternal.showImePostLayout and hideIme.
	public void setInputMethodVisible(boolean visible) {
		synchronized (lock) {
			if (inputMethodVisible == visible)
				return;
			inputMethodVisible = visible;
			update();
			insetsChanged();
		}
	}

	public int getInputMethodWindowVisibleHeight() {
		synchronized (lock) {
			Rect frame = imeFrame(displayInfo());
			return frame == null ? 0 : frame.height();
		}
	}

	private void remove(WindowState win) {
		windows.remove(win);
		win.removed = true;
		for (WindowState child : windows)
			if (child.parent == win)
				child.orphan = true;
		boolean inputMethod = win.type == TYPE_INPUT_METHOD && win.shown();
		destroySurface(win);
		if (win.inputChannel != null)
			AtlInputDispatcher.getInstance().removeWindow(win);
		if (win.type == TYPE_BASE_APPLICATION)
			leavingTokens.remove(win.appToken);
		update();
		if (win.inputChannel != null) {
			win.inputChannel.dispose();
			win.inputChannel = null;
		}
		if (inputMethod)
			insetsChanged();
	}

	private final class Session extends IWindowSession.Default {
		private final Binder binder = new Binder();

		Session() {
			binder.attachInterface(this, IWindowSession.Stub.DESCRIPTOR);
		}

		@Override
		public IBinder asBinder() {
			return binder;
		}

		@Override
		public boolean performHapticFeedback(int effectId, boolean always) {
			ContentResolver resolver = ActivityThread.currentApplication().getContentResolver();
			Vibrator vibrator = ActivityThread.currentApplication().getSystemService(Vibrator.class);
			if (!vibrator.hasVibrator() || (!always && Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0))
				return false;
			vibrator.vibrate(HAPTIC_MILLISECONDS);
			return true;
		}

		@Override
		public int addToDisplay(IWindow window, WindowManager.LayoutParams attrs, int viewVisibility, int displayId, InsetsState requestedVisibility, InputChannel outInputChannel, InsetsState outInsetsState, InsetsSourceControl[] outActiveControls) {
			synchronized (lock) {
				WindowState win = new WindowState(window);
				win.attrs.copyFrom(attrs);
				win.visibility = viewVisibility;
				int result = checkAdd(win, displayId);
				if (result != WindowManagerGlobal.ADD_OKAY)
					return result;
				adjustWindowParams(win.attrs);
				win.type = attrs.type;
				windows.add(win);
				if (outInputChannel != null && (attrs.inputFeatures & INPUT_FEATURE_NO_INPUT_CHANNEL) == 0) {
					InputChannel[] channels = InputChannel.openInputChannelPair(win.toString());
					win.inputChannel = channels[0];
					channels[1].copyTo(outInputChannel);
					channels[1].dispose();
				}
				outInsetsState.set(insetsFor(win), true);
				result |= WindowManagerGlobal.ADD_FLAG_USE_BLAST;
				if (inTouchMode)
					result |= WindowManagerGlobal.ADD_FLAG_IN_TOUCH_MODE;
				if (win.appToken == null || appTokens.contains(win.appToken))
					result |= WindowManagerGlobal.ADD_FLAG_APP_VISIBLE;
				update();
				if (win.type == TYPE_TOAST && win.attrs.hideTimeoutMilliseconds >= 0) {
					final WindowState toast = win;
					handler.postDelayed(new Runnable() {
						@Override
						public void run() {
							synchronized (lock) {
								if (windows.contains(toast))
									AtlWindowManagerService.this.remove(toast);
							}
						}
					}, win.attrs.hideTimeoutMilliseconds);
				}
				return result;
			}
		}

		@Override
		public int addToDisplayAsUser(IWindow window, WindowManager.LayoutParams attrs, int viewVisibility, int displayId, int userId, InsetsState requestedVisibility, InputChannel outInputChannel, InsetsState outInsetsState, InsetsSourceControl[] outActiveControls) {
			return addToDisplay(window, attrs, viewVisibility, displayId, requestedVisibility, outInputChannel, outInsetsState, outActiveControls);
		}

		@Override
		public int addToDisplayWithoutInputChannel(IWindow window, WindowManager.LayoutParams attrs, int viewVisibility, int displayId, InsetsState outInsetsState) {
			return addToDisplay(window, attrs, viewVisibility, displayId, null, null, outInsetsState, null);
		}

		@Override
		public void remove(IWindow window) {
			synchronized (lock) {
				WindowState win = find(window.asBinder());
				if (win != null)
					AtlWindowManagerService.this.remove(win);
			}
		}

		@Override
		public int relayout(IWindow window, WindowManager.LayoutParams attrs, int requestedWidth, int requestedHeight, int viewVisibility, int flags, long frameNumber, ClientWindowFrames outFrames, MergedConfiguration outMergedConfiguration, SurfaceControl outSurfaceControl, InsetsState outInsetsState, InsetsSourceControl[] outActiveControls, Point outSurfaceSize) {
			synchronized (lock) {
				WindowState win = find(window.asBinder());
				if (win == null)
					return 0;
				int result = inTouchMode ? WindowManagerGlobal.RELAYOUT_RES_IN_TOUCH_MODE : 0;
				boolean inputMethodShown = inputMethodWindow() != null;
				if (viewVisibility != View.GONE) {
					win.requestedWidth = requestedWidth;
					win.requestedHeight = requestedHeight;
				}
				if (attrs != null) {
					adjustWindowParams(attrs);
					if (attrs.type != win.type)
						throw new IllegalArgumentException("Window type can not be changed after the window is added.");
					win.attrs.copyFrom(attrs);
				}
				win.relayoutCalled = true;
				win.visibility = viewVisibility;
				if (viewVisibility == View.VISIBLE && (win.appToken == null || appTokens.contains(win.appToken) || win.surface != null)) {
					if (win.surface == null) {
						createSurface(win);
						result |= WindowManagerGlobal.RELAYOUT_RES_SURFACE_CHANGED;
					}
					if (!win.drawn)
						result |= WindowManagerGlobal.RELAYOUT_RES_FIRST_TIME;
					outSurfaceControl.copyFrom(win.surface, "WindowManagerService.relayoutWindow");
				} else {
					destroySurface(win);
					outSurfaceControl.release();
				}
				Rect old = new Rect(win.frame);
				computeFrame(win);
				fillFrames(win, outFrames);
				fillConfiguration(outMergedConfiguration);
				Rect insets = win.attrs.surfaceInsets;
				outSurfaceSize.set(Math.max(1, win.frame.width() + insets.left + insets.right), Math.max(1, win.frame.height() + insets.top + insets.bottom));
				if (!old.equals(win.frame))
					relayoutChildren(win);
				update();
				outInsetsState.set(insetsFor(win), true);
				if (win.type == TYPE_INPUT_METHOD && inputMethodShown != (inputMethodWindow() != null))
					insetsChanged();
				return result;
			}
		}

		@Override
		public void finishDrawing(IWindow window, SurfaceControl.Transaction postDrawTransaction) {
			synchronized (lock) {
				WindowState win = find(window.asBinder());
				if (postDrawTransaction != null)
					transaction.merge(postDrawTransaction);
				if (win == null || win.drawn || win.surface == null) {
					transaction.apply();
					return;
				}
				win.drawn = true;
				startTransition();
				update();
				if (win.type == TYPE_BASE_APPLICATION)
					ActivityThread.reportWindowDrawn(win.appToken);
				if (win.type == TYPE_INPUT_METHOD)
					insetsChanged();
			}
		}

		@Override
		public void setInsets(IWindow window, int touchableInsets, Rect contentInsets, Rect visibleInsets, Region touchableRegion) {
			synchronized (lock) {
				WindowState win = find(window.asBinder());
				if (win == null)
					return;
				boolean changed = !win.givenContentInsets.equals(contentInsets);
				win.givenContentInsets.set(contentInsets);
				win.givenTouchableRegion.set(touchableRegion);
				win.touchableInsets = touchableInsets;
				if (changed && win.type == TYPE_INPUT_METHOD && win.shown())
					insetsChanged();
			}
		}

		@Override
		public void setInTouchMode(boolean mode) {
			synchronized (lock) {
				inTouchMode = mode;
			}
		}

		@Override
		public boolean getInTouchMode() {
			synchronized (lock) {
				return inTouchMode;
			}
		}

		@Override
		public IWindowId getWindowId(IBinder window) {
			final WindowState win;
			synchronized (lock) {
				win = find(window);
			}
			if (win == null)
				return null;
			return win.windowId;
		}
	}

	private final class WindowId extends IWindowId.Stub {
		private final WindowState win;

		WindowId(WindowState win) {
			this.win = win;
		}

		@Override
		public void registerFocusObserver(IWindowFocusObserver observer) {
			synchronized (lock) {
				win.focusObservers.add(observer);
			}
		}

		@Override
		public void unregisterFocusObserver(IWindowFocusObserver observer) {
			synchronized (lock) {
				win.focusObservers.remove(observer);
			}
		}

		@Override
		public boolean isFocused() {
			synchronized (lock) {
				return focusedWindow == win;
			}
		}
	}

	@Override
	public IWindowSession openSession(IWindowSessionCallback callback) {
		return session;
	}

	@Override
	public void setInTouchMode(boolean mode) {
		synchronized (lock) {
			inTouchMode = mode;
		}
	}

	@Override
	public boolean useBLAST() {
		return true;
	}

	@Override
	public void getInitialDisplaySize(int displayId, Point size) {
		DisplayInfo info = displayInfo();
		size.set(info.logicalWidth, info.logicalHeight);
	}

	@Override
	public void getBaseDisplaySize(int displayId, Point size) {
		getInitialDisplaySize(displayId, size);
	}

	@Override
	public int getInitialDisplayDensity(int displayId) {
		return displayInfo().logicalDensityDpi;
	}

	@Override
	public int getBaseDisplayDensity(int displayId) {
		return displayInfo().logicalDensityDpi;
	}

	@Override
	public boolean isWindowToken(IBinder token) {
		synchronized (lock) {
			return tokenType(token) != 0;
		}
	}

	@Override
	public void addWindowToken(IBinder token, int type, int displayId, Bundle options) {
		synchronized (lock) {
			windowTokens.put(token, type);
		}
	}

	@Override
	public void removeWindowToken(IBinder token, int displayId) {
		removeWindowToken(token, true, displayId);
	}

	public void removeWindowToken(IBinder token, boolean removeWindows, int displayId) {
		synchronized (lock) {
			windowTokens.remove(token);
			if (!removeWindows)
				return;
			for (WindowState win : windows.toArray(new WindowState[0]))
				if (win.attrs.token == token)
					remove(win);
		}
	}

	@Override
	public boolean attachWindowContextToDisplayArea(IBinder clientToken, int type, int displayId, Bundle options) {
		return true;
	}

	@Override
	public float getAnimationScale(int which) {
		return animationScales[which];
	}

	@Override
	public float[] getAnimationScales() {
		return animationScales.clone();
	}

	@Override
	public void setAnimationScale(int which, float scale) {
		throw new SecurityException("Requires SET_ANIMATION_SCALE permission");
	}

	@Override
	public void setAnimationScales(float[] scales) {
		throw new SecurityException("Requires SET_ANIMATION_SCALE permission");
	}

	@Override
	public float getCurrentAnimatorScale() {
		return animationScales[2];
	}

	@Override
	public boolean getWindowInsets(WindowManager.LayoutParams attrs, int displayId, InsetsState outInsetsState) {
		synchronized (lock) {
			outInsetsState.set(insetsFor(null), true);
		}
		return false;
	}

	@Override
	public String[] getSupportedDisplayHashAlgorithms() {
		return new String[0];
	}
}
