package android.app;

import static android.content.pm.ActivityInfo.RESIZE_MODE_RESIZEABLE;

import android.content.pm.ActivityInfo;
import android.text.TextUtils;
import android.os.RemoteException;
import android.os.Build;
import android.os.Debug;
import android.compat.annotation.UnsupportedAppUsage;
import android.annotation.TestApi;
import android.annotation.DrawableRes;
import android.annotation.Nullable;
import java.io.IOException;
import java.io.PrintWriter;
import android.util.TypedXmlPullParser;
import android.util.TypedXmlSerializer;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.UserHandle;
import android.content.res.Resources;
import android.content.pm.PackageManager;
import android.atl.AtlLoadedApp;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.Process;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ActivityManager {
	private final Context mContext;

	ActivityManager(Context context) {
		mContext = context;
	}

	public static final String META_HOME_ALTERNATE = "android.app.home.alternate";
	public static final int START_VOICE_HIDDEN_SESSION = -100;
	public static final int START_VOICE_NOT_ACTIVE_SESSION = -99;
	public static final int START_NOT_CURRENT_USER_ACTIVITY = -98;
	public static final int START_NOT_VOICE_COMPATIBLE = -97;
	public static final int START_CANCELED = -96;
	public static final int START_NOT_ACTIVITY = -95;
	public static final int START_PERMISSION_DENIED = -94;
	public static final int START_FORWARD_AND_REQUEST_CONFLICT = -93;
	public static final int START_CLASS_NOT_FOUND = -92;
	public static final int START_INTENT_NOT_RESOLVED = -91;
	public static final int START_ASSISTANT_HIDDEN_SESSION = -90;
	public static final int START_ASSISTANT_NOT_ACTIVE_SESSION = -89;
	public static final int START_SUCCESS = 0;
	public static final int START_RETURN_INTENT_TO_CALLER = 1;
	public static final int START_TASK_TO_FRONT = 2;
	public static final int START_DELIVERED_TO_TOP = 3;
	public static final int START_SWITCHES_CANCELED = 100;
	public static final int START_RETURN_LOCK_TASK_MODE_VIOLATION = 101;
	public static final int START_ABORTED = 102;
	public static final int START_FLAG_ONLY_IF_NEEDED = 1<<0;
	public static final int START_FLAG_DEBUG = 1<<1;
	public static final int START_FLAG_TRACK_ALLOCATION = 1<<2;
	public static final int START_FLAG_NATIVE_DEBUGGING = 1<<3;
	public static final int INTENT_SENDER_UNKNOWN = 0;
	public static final int INTENT_SENDER_BROADCAST = 1;
	public static final int INTENT_SENDER_ACTIVITY = 2;
	public static final int INTENT_SENDER_ACTIVITY_RESULT = 3;
	public static final int INTENT_SENDER_SERVICE = 4;
	public static final int INTENT_SENDER_FOREGROUND_SERVICE = 5;
	public static final int PROCESS_STATE_UNKNOWN = -1;
	public static final int PROCESS_STATE_PERSISTENT = 0;
	public static final int PROCESS_STATE_PERSISTENT_UI = 1;
	public static final int PROCESS_STATE_TOP = 2;
	public static final int PROCESS_STATE_BOUND_TOP = 3;
	public static final int PROCESS_STATE_FOREGROUND_SERVICE = 4;
	public static final int PROCESS_STATE_BOUND_FOREGROUND_SERVICE = 5;
	public static final int PROCESS_STATE_IMPORTANT_FOREGROUND = 6;
	public static final int PROCESS_STATE_IMPORTANT_BACKGROUND = 7;
	public static final int PROCESS_STATE_TRANSIENT_BACKGROUND = 8;
	public static final int PROCESS_STATE_BACKUP = 9;
	public static final int PROCESS_STATE_SERVICE = 10;
	public static final int PROCESS_STATE_RECEIVER = 11;
	public static final int PROCESS_STATE_TOP_SLEEPING = 12;
	public static final int PROCESS_STATE_HEAVY_WEIGHT = 13;
	public static final int PROCESS_STATE_HOME = 14;
	public static final int PROCESS_STATE_LAST_ACTIVITY = 15;
	public static final int PROCESS_STATE_CACHED_ACTIVITY = 16;
	public static final int PROCESS_STATE_CACHED_ACTIVITY_CLIENT = 17;
	public static final int PROCESS_STATE_CACHED_RECENT = 18;
	public static final int PROCESS_STATE_CACHED_EMPTY = 19;
	public static final int PROCESS_STATE_NONEXISTENT = 20;
	public static final int MIN_PROCESS_STATE = PROCESS_STATE_PERSISTENT;
	public static final int MAX_PROCESS_STATE = PROCESS_STATE_NONEXISTENT;
	public static final int LOCK_TASK_MODE_NONE = 0;
	public static final int LOCK_TASK_MODE_LOCKED = 1;
	public static final int LOCK_TASK_MODE_PINNED = 2;
	public static final int RECENT_WITH_EXCLUDED = 0x0001;
	public static final int RECENT_IGNORE_UNAVAILABLE = 0x0002;
	public static final int MOVE_TASK_WITH_HOME = 0x00000001;
	public static final int MOVE_TASK_NO_USER_ACTION = 0x00000002;
	public static final String ACTION_REPORT_HEAP_LIMIT = "android.app.action.REPORT_HEAP_LIMIT";

	public static class RunningAppProcessInfo implements Parcelable {
		public String processName;
		public int pid;
		public int uid;
		public String pkgList[];
		public static final int FLAG_CANT_SAVE_STATE = 1<<0;
		public static final int FLAG_PERSISTENT = 1<<1;
		public static final int FLAG_HAS_ACTIVITIES = 1<<2;
		public int flags;
		public int lastTrimLevel;
		public static final int IMPORTANCE_FOREGROUND = 100;
		public static final int IMPORTANCE_FOREGROUND_SERVICE = 125;
		@Deprecated
		public static final int IMPORTANCE_TOP_SLEEPING_PRE_28 = 150;
		public static final int IMPORTANCE_VISIBLE = 200;
		public static final int IMPORTANCE_PERCEPTIBLE_PRE_26 = 130;
		public static final int IMPORTANCE_PERCEPTIBLE = 230;
		public static final int IMPORTANCE_CANT_SAVE_STATE_PRE_26 = 170;
		public static final int IMPORTANCE_SERVICE = 300;
		public static final int IMPORTANCE_TOP_SLEEPING = 325;
		public static final int IMPORTANCE_CANT_SAVE_STATE = 350;
		public static final int IMPORTANCE_CACHED = 400;
		public static final int IMPORTANCE_BACKGROUND = IMPORTANCE_CACHED;
		@Deprecated
		public static final int IMPORTANCE_EMPTY = 500;
		public static final int IMPORTANCE_GONE = 1000;
		public static int procStateToImportance(int procState) {
			if (procState == PROCESS_STATE_NONEXISTENT) {
				return IMPORTANCE_GONE;
			} else if (procState >= PROCESS_STATE_HOME) {
				return IMPORTANCE_CACHED;
			} else if (procState == PROCESS_STATE_HEAVY_WEIGHT) {
				return IMPORTANCE_CANT_SAVE_STATE;
			} else if (procState >= PROCESS_STATE_TOP_SLEEPING) {
				return IMPORTANCE_TOP_SLEEPING;
			} else if (procState >= PROCESS_STATE_SERVICE) {
				return IMPORTANCE_SERVICE;
			} else if (procState >= PROCESS_STATE_TRANSIENT_BACKGROUND) {
				return IMPORTANCE_PERCEPTIBLE;
			} else if (procState >= PROCESS_STATE_IMPORTANT_FOREGROUND) {
				return IMPORTANCE_VISIBLE;
			} else if (procState >= PROCESS_STATE_FOREGROUND_SERVICE) {
				return IMPORTANCE_FOREGROUND_SERVICE;
			} else {
				return IMPORTANCE_FOREGROUND;
			}
		}
		public static int procStateToImportanceForClient(int procState,
				Context clientContext) {
			return procStateToImportanceForTargetSdk(procState,
					clientContext.getApplicationInfo().targetSdkVersion);
		}
		public static int procStateToImportanceForTargetSdk(int procState,
				int targetSdkVersion) {
			final int importance = procStateToImportance(procState);
			if (targetSdkVersion < Build.VERSION_CODES.O) {
				switch (importance) {
					case IMPORTANCE_PERCEPTIBLE:
						return IMPORTANCE_PERCEPTIBLE_PRE_26;
					case IMPORTANCE_TOP_SLEEPING:
						return IMPORTANCE_TOP_SLEEPING_PRE_28;
					case IMPORTANCE_CANT_SAVE_STATE:
						return IMPORTANCE_CANT_SAVE_STATE_PRE_26;
				}
			}
			return importance;
		}
		public static int importanceToProcState(int importance) {
			if (importance == IMPORTANCE_GONE) {
				return PROCESS_STATE_NONEXISTENT;
			} else if (importance >= IMPORTANCE_CACHED) {
				return PROCESS_STATE_HOME;
			} else if (importance >= IMPORTANCE_CANT_SAVE_STATE) {
				return PROCESS_STATE_HEAVY_WEIGHT;
			} else if (importance >= IMPORTANCE_TOP_SLEEPING) {
				return PROCESS_STATE_TOP_SLEEPING;
			} else if (importance >= IMPORTANCE_SERVICE) {
				return PROCESS_STATE_SERVICE;
			} else if (importance >= IMPORTANCE_PERCEPTIBLE) {
				return PROCESS_STATE_TRANSIENT_BACKGROUND;
			} else if (importance >= IMPORTANCE_VISIBLE) {
				return PROCESS_STATE_IMPORTANT_FOREGROUND;
			} else if (importance >= IMPORTANCE_TOP_SLEEPING_PRE_28) {
				return PROCESS_STATE_IMPORTANT_FOREGROUND;
			} else if (importance >= IMPORTANCE_FOREGROUND_SERVICE) {
				return PROCESS_STATE_FOREGROUND_SERVICE;
			} else {
				return PROCESS_STATE_TOP;
			}
		}
		public int importance;
		public int lru;
		public static final int REASON_UNKNOWN = 0;
		public static final int REASON_PROVIDER_IN_USE = 1;
		public static final int REASON_SERVICE_IN_USE = 2;
		public int importanceReasonCode;
		public int importanceReasonPid;
		public ComponentName importanceReasonComponent;
		public int importanceReasonImportance;
		public int processState;
		public boolean isFocused;
		public long lastActivityTime;
		public RunningAppProcessInfo() {
			importance = IMPORTANCE_FOREGROUND;
			importanceReasonCode = REASON_UNKNOWN;
			processState = PROCESS_STATE_IMPORTANT_FOREGROUND;
			isFocused = false;
			lastActivityTime = 0;
		}
		public RunningAppProcessInfo(String pProcessName, int pPid, String pArr[]) {
			processName = pProcessName;
			pid = pPid;
			pkgList = pArr;
			isFocused = false;
			lastActivityTime = 0;
		}
		public int describeContents() {
			return 0;
		}
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeString(processName);
			dest.writeInt(pid);
			dest.writeInt(uid);
			dest.writeStringArray(pkgList);
			dest.writeInt(this.flags);
			dest.writeInt(lastTrimLevel);
			dest.writeInt(importance);
			dest.writeInt(lru);
			dest.writeInt(importanceReasonCode);
			dest.writeInt(importanceReasonPid);
			ComponentName.writeToParcel(importanceReasonComponent, dest);
			dest.writeInt(importanceReasonImportance);
			dest.writeInt(processState);
			dest.writeInt(isFocused ? 1 : 0);
			dest.writeLong(lastActivityTime);
		}
		public void readFromParcel(Parcel source) {
			processName = source.readString();
			pid = source.readInt();
			uid = source.readInt();
			pkgList = source.readStringArray();
			flags = source.readInt();
			lastTrimLevel = source.readInt();
			importance = source.readInt();
			lru = source.readInt();
			importanceReasonCode = source.readInt();
			importanceReasonPid = source.readInt();
			importanceReasonComponent = ComponentName.readFromParcel(source);
			importanceReasonImportance = source.readInt();
			processState = source.readInt();
			isFocused = source.readInt() != 0;
			lastActivityTime = source.readLong();
		}
		public static final Creator<RunningAppProcessInfo> CREATOR =
			new Creator<RunningAppProcessInfo>() {
			public RunningAppProcessInfo createFromParcel(Parcel source) {
				return new RunningAppProcessInfo(source);
			}
			public RunningAppProcessInfo[] newArray(int size) {
				return new RunningAppProcessInfo[size];
			}
		};
		private RunningAppProcessInfo(Parcel source) {
			readFromParcel(source);
		}
	}

	private static void fillMyProcessState(RunningAppProcessInfo info) {
		info.pid = Process.myPid();
		info.uid = Process.myUid();
		info.lastTrimLevel = 0;
		info.importance = Activity.hasVisibleActivity() ? RunningAppProcessInfo.IMPORTANCE_FOREGROUND : RunningAppProcessInfo.IMPORTANCE_CACHED;
		info.lru = 0;
		info.importanceReasonCode = RunningAppProcessInfo.REASON_UNKNOWN;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
    public static class TaskDescription implements Parcelable {
        /** @hide */
        public static final String ATTR_TASKDESCRIPTION_PREFIX = "task_description_";
        private static final String ATTR_TASKDESCRIPTIONLABEL =
                ATTR_TASKDESCRIPTION_PREFIX + "label";
        private static final String ATTR_TASKDESCRIPTIONCOLOR_PRIMARY =
                ATTR_TASKDESCRIPTION_PREFIX + "color";
        private static final String ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND =
                ATTR_TASKDESCRIPTION_PREFIX + "color_background";
        private static final String ATTR_TASKDESCRIPTIONICON_FILENAME =
                ATTR_TASKDESCRIPTION_PREFIX + "icon_filename";
        private static final String ATTR_TASKDESCRIPTIONICON_RESOURCE =
                ATTR_TASKDESCRIPTION_PREFIX + "icon_resource";
        private static final String ATTR_TASKDESCRIPTIONICON_RESOURCE_PACKAGE =
                ATTR_TASKDESCRIPTION_PREFIX + "icon_package";
        private static final String ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND_FLOATING =
                ATTR_TASKDESCRIPTION_PREFIX + "color_background_floating";

        private String mLabel;
        @Nullable
        private Icon mIcon;
        private String mIconFilename;
        private int mColorPrimary;
        private int mColorBackground;
        private int mColorBackgroundFloating;
        private int mStatusBarColor;
        private int mNavigationBarColor;
        private boolean mEnsureStatusBarContrastWhenTransparent;
        private boolean mEnsureNavigationBarContrastWhenTransparent;
        private int mResizeMode;
        private int mMinWidth;
        private int mMinHeight;


        /**
         * Creates the TaskDescription to the specified values.
         *
         * @param label A label and description of the current state of this task.
         * @param iconRes A drawable resource of an icon that represents the current state of this
         *                activity.
         * @param colorPrimary A color to override the theme's primary color.  This color must be
         *                     opaque.
         */
        public TaskDescription(String label, @DrawableRes int iconRes, int colorPrimary) {
            this(label, Icon.createWithResource(ActivityThread.currentPackageName(), iconRes),
                    colorPrimary, 0, 0, 0, false, false, RESIZE_MODE_RESIZEABLE, -1, -1, 0);
            if ((colorPrimary != 0) && (Color.alpha(colorPrimary) != 255)) {
                throw new RuntimeException("A TaskDescription's primary color should be opaque");
            }
        }

        /**
         * Creates the TaskDescription to the specified values.
         *
         * @param label A label and description of the current state of this activity.
         * @param iconRes A drawable resource of an icon that represents the current state of this
         *                activity.
         */
        public TaskDescription(String label, @DrawableRes int iconRes) {
            this(label, Icon.createWithResource(ActivityThread.currentPackageName(), iconRes),
                    0, 0, 0, 0, false, false, RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        }

        /**
         * Creates the TaskDescription to the specified values.
         *
         * @param label A label and description of the current state of this activity.
         */
        public TaskDescription(String label) {
            this(label, null, 0, 0, 0, 0, false, false, RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        }

        /**
         * Creates an empty TaskDescription.
         */
        public TaskDescription() {
            this(null, null, 0, 0, 0, 0, false, false, RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        }

        /**
         * Creates the TaskDescription to the specified values.
         *
         * @param label A label and description of the current state of this task.
         * @param icon An icon that represents the current state of this task.
         * @param colorPrimary A color to override the theme's primary color.  This color must be
         *                     opaque.
         * @deprecated use TaskDescription constructor with icon resource instead
         */
        @Deprecated
        public TaskDescription(String label, Bitmap icon, int colorPrimary) {
            this(label, icon != null ? Icon.createWithBitmap(icon) : null, colorPrimary, 0, 0, 0,
                    false, false, RESIZE_MODE_RESIZEABLE, -1, -1, 0);
            if ((colorPrimary != 0) && (Color.alpha(colorPrimary) != 255)) {
                throw new RuntimeException("A TaskDescription's primary color should be opaque");
            }
        }

        /**
         * Creates the TaskDescription to the specified values.
         *
         * @param label A label and description of the current state of this activity.
         * @param icon An icon that represents the current state of this activity.
         * @deprecated use TaskDescription constructor with icon resource instead
         */
        @Deprecated
        public TaskDescription(String label, Bitmap icon) {
            this(label, icon != null ? Icon.createWithBitmap(icon) : null, 0, 0, 0, 0, false, false,
                    RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        }

        /** @hide */
        public TaskDescription(@Nullable String label, @Nullable Icon icon,
                int colorPrimary, int colorBackground,
                int statusBarColor, int navigationBarColor,
                boolean ensureStatusBarContrastWhenTransparent,
                boolean ensureNavigationBarContrastWhenTransparent, int resizeMode, int minWidth,
                int minHeight, int colorBackgroundFloating) {
            mLabel = label;
            mIcon = icon;
            mColorPrimary = colorPrimary;
            mColorBackground = colorBackground;
            mStatusBarColor = statusBarColor;
            mNavigationBarColor = navigationBarColor;
            mEnsureStatusBarContrastWhenTransparent = ensureStatusBarContrastWhenTransparent;
            mEnsureNavigationBarContrastWhenTransparent =
                    ensureNavigationBarContrastWhenTransparent;
            mResizeMode = resizeMode;
            mMinWidth = minWidth;
            mMinHeight = minHeight;
            mColorBackgroundFloating = colorBackgroundFloating;
        }

        /**
         * Creates a copy of another TaskDescription.
         */
        public TaskDescription(TaskDescription td) {
            copyFrom(td);
        }

        /**
         * Copies this the values from another TaskDescription.
         * @hide
         */
        public void copyFrom(TaskDescription other) {
            mLabel = other.mLabel;
            mIcon = other.mIcon;
            mIconFilename = other.mIconFilename;
            mColorPrimary = other.mColorPrimary;
            mColorBackground = other.mColorBackground;
            mStatusBarColor = other.mStatusBarColor;
            mNavigationBarColor = other.mNavigationBarColor;
            mEnsureStatusBarContrastWhenTransparent = other.mEnsureStatusBarContrastWhenTransparent;
            mEnsureNavigationBarContrastWhenTransparent =
                    other.mEnsureNavigationBarContrastWhenTransparent;
            mResizeMode = other.mResizeMode;
            mMinWidth = other.mMinWidth;
            mMinHeight = other.mMinHeight;
            mColorBackgroundFloating = other.mColorBackgroundFloating;
        }

        /**
         * Copies values from another TaskDescription, but preserves the hidden fields if they
         * weren't set on {@code other}. Public fields will be overwritten anyway.
         * @hide
         */
        public void copyFromPreserveHiddenFields(TaskDescription other) {
            mLabel = other.mLabel;
            mIcon = other.mIcon;
            mIconFilename = other.mIconFilename;
            mColorPrimary = other.mColorPrimary;

            if (other.mColorBackground != 0) {
                mColorBackground = other.mColorBackground;
            }
            if (other.mStatusBarColor != 0) {
                mStatusBarColor = other.mStatusBarColor;
            }
            if (other.mNavigationBarColor != 0) {
                mNavigationBarColor = other.mNavigationBarColor;
            }

            mEnsureStatusBarContrastWhenTransparent = other.mEnsureStatusBarContrastWhenTransparent;
            mEnsureNavigationBarContrastWhenTransparent =
                    other.mEnsureNavigationBarContrastWhenTransparent;

            if (other.mResizeMode != RESIZE_MODE_RESIZEABLE) {
                mResizeMode = other.mResizeMode;
            }
            if (other.mMinWidth != -1) {
                mMinWidth = other.mMinWidth;
            }
            if (other.mMinHeight != -1) {
                mMinHeight = other.mMinHeight;
            }
            if (other.mColorBackgroundFloating != 0) {
                mColorBackgroundFloating = other.mColorBackgroundFloating;
            }
        }

        private TaskDescription(Parcel source) {
            readFromParcel(source);
        }

        /**
         * Sets the label for this task description.
         * @hide
         */
        public void setLabel(String label) {
            mLabel = label;
        }

        /**
         * Sets the primary color for this task description.
         * @hide
         */
        public void setPrimaryColor(int primaryColor) {
            // Ensure that the given color is valid
            if ((primaryColor != 0) && (Color.alpha(primaryColor) != 255)) {
                throw new RuntimeException("A TaskDescription's primary color should be opaque");
            }
            mColorPrimary = primaryColor;
        }

        /**
         * Sets the background color for this task description.
         * @hide
         */
        public void setBackgroundColor(int backgroundColor) {
            // Ensure that the given color is valid
            if ((backgroundColor != 0) && (Color.alpha(backgroundColor) != 255)) {
                throw new RuntimeException("A TaskDescription's background color should be opaque");
            }
            mColorBackground = backgroundColor;
        }

        /**
         * Sets the background color floating for this task description.
         * @hide
         */
        public void setBackgroundColorFloating(int backgroundColor) {
            // Ensure that the given color is valid
            if ((backgroundColor != 0) && (Color.alpha(backgroundColor) != 255)) {
                throw new RuntimeException(
                        "A TaskDescription's background color floating should be opaque");
            }
            mColorBackgroundFloating = backgroundColor;
        }

        /**
         * @hide
         */
        public void setStatusBarColor(int statusBarColor) {
            mStatusBarColor = statusBarColor;
        }

        /**
         * @hide
         */
        public void setNavigationBarColor(int navigationBarColor) {
            mNavigationBarColor = navigationBarColor;
        }

        /**
         * Sets the icon resource for this task description.
         * @hide
         */
        public void setIcon(Icon icon) {
            mIcon = icon;
        }

        /**
         * Moves the icon bitmap reference from an actual Bitmap to a file containing the
         * bitmap.
         * @hide
         */
        public void setIconFilename(String iconFilename) {
            mIconFilename = iconFilename;
            if (iconFilename != null) {
                // Only reset the icon if an actual persisted icon filepath was set
                mIcon = null;
            }
        }

        /**
         * Sets the resize mode for this task description. Resize mode as in
         * {@link android.content.pm.ActivityInfo}.
         * @hide
         */
        public void setResizeMode(int resizeMode) {
            mResizeMode = resizeMode;
        }

        /**
         * The minimal width size to show the app content in freeform mode.
         * @param minWidth minimal width, -1 for system default.
         * @hide
         */
        public void setMinWidth(int minWidth) {
            mMinWidth = minWidth;
        }

        /**
         * The minimal height size to show the app content in freeform mode.
         * @param minHeight minimal height, -1 for system default.
         * @hide
         */
        public void setMinHeight(int minHeight) {
            mMinHeight = minHeight;
        }

        /**
         * @return The label and description of the current state of this task.
         */
        public String getLabel() {
            return mLabel;
        }

        /**
         * @return The actual icon that represents the current state of this task if it is in memory
         *         or loads it from disk if available.
         * @hide
         */
        public Icon loadIcon() {
            if (mIcon != null) {
                return mIcon;
            }
            Bitmap loadedIcon = loadTaskDescriptionIcon(mIconFilename, UserHandle.myUserId());
            if (loadedIcon != null) {
                return Icon.createWithBitmap(loadedIcon);
            }
            return null;
        }

        /**
         * @return The in-memory or loaded icon that represents the current state of this task.
         * @deprecated This call is no longer supported. The caller should keep track of any icons
         *             it sets for the task descriptions internally.
         */
        @Deprecated
        public Bitmap getIcon() {
            Bitmap icon = getInMemoryIcon();
            if (icon != null) {
                return icon;
            }
            return loadTaskDescriptionIcon(mIconFilename, UserHandle.myUserId());
        }

        /** @hide */
        @Nullable
        public Icon getRawIcon() {
            return mIcon;
        }

        /** @hide */
        @TestApi
        @Nullable
        public String getIconResourcePackage() {
            if (mIcon != null && mIcon.getType() == Icon.TYPE_RESOURCE) {
                return mIcon.getResPackage();
            }
            return "";
        }

        /** @hide */
        @TestApi
        public int getIconResource() {
            if (mIcon != null && mIcon.getType() == Icon.TYPE_RESOURCE) {
                return mIcon.getResId();
            }
            return 0;
        }

        /** @hide */
        @TestApi
        public String getIconFilename() {
            return mIconFilename;
        }

        /** @hide */
        @UnsupportedAppUsage
        public Bitmap getInMemoryIcon() {
            if (mIcon != null && mIcon.getType() == Icon.TYPE_BITMAP) {
                return mIcon.getBitmap();
            }
            return null;
        }

        /** @hide */
        @UnsupportedAppUsage
        public static Bitmap loadTaskDescriptionIcon(String iconFilename, int userId) {
            return null;
        }

        /**
         * @return The color override on the theme's primary color.
         */
        public int getPrimaryColor() {
            return mColorPrimary;
        }

        /**
         * @return The background color.
         * @hide
         */
        @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.P, trackingBug = 115609023)
        public int getBackgroundColor() {
            return mColorBackground;
        }

        /**
         * @return The background color floating.
         * @hide
         */
        public int getBackgroundColorFloating() {
            return mColorBackgroundFloating;
        }

        /**
         * @hide
         */
        public int getStatusBarColor() {
            return mStatusBarColor;
        }

        /**
         * @hide
         */
        public int getNavigationBarColor() {
            return mNavigationBarColor;
        }

        /**
         * @hide
         */
        public boolean getEnsureStatusBarContrastWhenTransparent() {
            return mEnsureStatusBarContrastWhenTransparent;
        }

        /**
         * @hide
         */
        public void setEnsureStatusBarContrastWhenTransparent(
                boolean ensureStatusBarContrastWhenTransparent) {
            mEnsureStatusBarContrastWhenTransparent = ensureStatusBarContrastWhenTransparent;
        }

        /**
         * @hide
         */
        public boolean getEnsureNavigationBarContrastWhenTransparent() {
            return mEnsureNavigationBarContrastWhenTransparent;
        }

        /**
         * @hide
         */
        public void setEnsureNavigationBarContrastWhenTransparent(
                boolean ensureNavigationBarContrastWhenTransparent) {
            mEnsureNavigationBarContrastWhenTransparent =
                    ensureNavigationBarContrastWhenTransparent;
        }

        /**
         * @hide
         */
        public int getResizeMode() {
            return mResizeMode;
        }

        /**
         * @hide
         */
        public int getMinWidth() {
            return mMinWidth;
        }

        /**
         * @hide
         */
        public int getMinHeight() {
            return mMinHeight;
        }

        /** @hide */
        public void saveToXml(TypedXmlSerializer out) throws IOException {
            if (mLabel != null) {
                out.attribute(null, ATTR_TASKDESCRIPTIONLABEL, mLabel);
            }
            if (mColorPrimary != 0) {
                out.attributeIntHex(null, ATTR_TASKDESCRIPTIONCOLOR_PRIMARY, mColorPrimary);
            }
            if (mColorBackground != 0) {
                out.attributeIntHex(null, ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND, mColorBackground);
            }
            if (mColorBackgroundFloating != 0) {
                out.attributeIntHex(null, ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND_FLOATING,
                        mColorBackgroundFloating);
            }
            if (mIconFilename != null) {
                out.attribute(null, ATTR_TASKDESCRIPTIONICON_FILENAME, mIconFilename);
            }
            if (mIcon != null && mIcon.getType() == Icon.TYPE_RESOURCE) {
                out.attributeInt(null, ATTR_TASKDESCRIPTIONICON_RESOURCE, mIcon.getResId());
                out.attribute(null, ATTR_TASKDESCRIPTIONICON_RESOURCE_PACKAGE,
                        mIcon.getResPackage());
            }
        }

        /** @hide */
        public void restoreFromXml(TypedXmlPullParser in) {
            final String label = in.getAttributeValue(null, ATTR_TASKDESCRIPTIONLABEL);
            if (label != null) {
                setLabel(label);
            }
            final int colorPrimary = in.getAttributeIntHex(null,
                    ATTR_TASKDESCRIPTIONCOLOR_PRIMARY, 0);
            if (colorPrimary != 0) {
                setPrimaryColor(colorPrimary);
            }
            final int colorBackground = in.getAttributeIntHex(null,
                    ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND, 0);
            if (colorBackground != 0) {
                setBackgroundColor(colorBackground);
            }
            final int colorBackgroundFloating = in.getAttributeIntHex(null,
                    ATTR_TASKDESCRIPTIONCOLOR_BACKGROUND_FLOATING, 0);
            if (colorBackgroundFloating != 0) {
                setBackgroundColorFloating(colorBackgroundFloating);
            }
            final String iconFilename = in.getAttributeValue(null,
                    ATTR_TASKDESCRIPTIONICON_FILENAME);
            if (iconFilename != null) {
                setIconFilename(iconFilename);
            }
            final int iconResourceId = in.getAttributeInt(null,
                    ATTR_TASKDESCRIPTIONICON_RESOURCE, Resources.ID_NULL);
            final String iconResourcePackage = in.getAttributeValue(null,
                    ATTR_TASKDESCRIPTIONICON_RESOURCE_PACKAGE);
            if (iconResourceId != Resources.ID_NULL && iconResourcePackage != null) {
                setIcon(Icon.createWithResource(iconResourcePackage,
                        iconResourceId));
            }
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            if (mLabel == null) {
                dest.writeInt(0);
            } else {
                dest.writeInt(1);
                dest.writeString(mLabel);
            }
            final Bitmap bitmapIcon = getInMemoryIcon();
            if (mIcon == null || (bitmapIcon != null && bitmapIcon.isRecycled())) {
                // If there is no icon, or if the icon is a bitmap that has been recycled, then
                // don't write anything to disk
                dest.writeInt(0);
            } else {
                dest.writeInt(1);
                mIcon.writeToParcel(dest, 0);
            }
            dest.writeInt(mColorPrimary);
            dest.writeInt(mColorBackground);
            dest.writeInt(mStatusBarColor);
            dest.writeInt(mNavigationBarColor);
            dest.writeBoolean(mEnsureStatusBarContrastWhenTransparent);
            dest.writeBoolean(mEnsureNavigationBarContrastWhenTransparent);
            dest.writeInt(mResizeMode);
            dest.writeInt(mMinWidth);
            dest.writeInt(mMinHeight);
            if (mIconFilename == null) {
                dest.writeInt(0);
            } else {
                dest.writeInt(1);
                dest.writeString(mIconFilename);
            }
            dest.writeInt(mColorBackgroundFloating);
        }

        public void readFromParcel(Parcel source) {
            mLabel = source.readInt() > 0 ? source.readString() : null;
            if (source.readInt() > 0) {
                mIcon = Icon.CREATOR.createFromParcel(source);
            }
            mColorPrimary = source.readInt();
            mColorBackground = source.readInt();
            mStatusBarColor = source.readInt();
            mNavigationBarColor = source.readInt();
            mEnsureStatusBarContrastWhenTransparent = source.readBoolean();
            mEnsureNavigationBarContrastWhenTransparent = source.readBoolean();
            mResizeMode = source.readInt();
            mMinWidth = source.readInt();
            mMinHeight = source.readInt();
            mIconFilename = source.readInt() > 0 ? source.readString() : null;
            mColorBackgroundFloating = source.readInt();
        }

        public static final @android.annotation.NonNull Creator<TaskDescription> CREATOR
                = new Creator<TaskDescription>() {
            public TaskDescription createFromParcel(Parcel source) {
                return new TaskDescription(source);
            }
            public TaskDescription[] newArray(int size) {
                return new TaskDescription[size];
            }
        };

        @Override
        public String toString() {
            return "TaskDescription Label: " + mLabel + " Icon: " + mIcon
                    + " IconFilename: " + mIconFilename
                    + " colorPrimary: " + mColorPrimary + " colorBackground: " + mColorBackground
                    + " statusBarColor: " + mStatusBarColor
                    + (mEnsureStatusBarContrastWhenTransparent ? " (contrast when transparent)"
                            : "") + " navigationBarColor: " + mNavigationBarColor
                    + (mEnsureNavigationBarContrastWhenTransparent
                            ? " (contrast when transparent)" : "")
                    + " resizeMode: " + ActivityInfo.resizeModeToString(mResizeMode)
                    + " minWidth: " + mMinWidth + " minHeight: " + mMinHeight
                    + " colorBackgrounFloating: " + mColorBackgroundFloating;
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (!(obj instanceof TaskDescription)) {
                return false;
            }

            TaskDescription other = (TaskDescription) obj;
            return TextUtils.equals(mLabel, other.mLabel)
                    && TextUtils.equals(mIconFilename, other.mIconFilename)
                    && mIcon == other.mIcon
                    && mColorPrimary == other.mColorPrimary
                    && mColorBackground == other.mColorBackground
                    && mStatusBarColor == other.mStatusBarColor
                    && mNavigationBarColor == other.mNavigationBarColor
                    && mEnsureStatusBarContrastWhenTransparent
                            == other.mEnsureStatusBarContrastWhenTransparent
                    && mEnsureNavigationBarContrastWhenTransparent
                            == other.mEnsureNavigationBarContrastWhenTransparent
                    && mResizeMode == other.mResizeMode
                    && mMinWidth == other.mMinWidth
                    && mMinHeight == other.mMinHeight
                    && mColorBackgroundFloating == other.mColorBackgroundFloating;
        }

        /** @hide */
        public static boolean equals(TaskDescription td1, TaskDescription td2) {
            if (td1 == null && td2 == null) {
                return true;
            } else if (td1 != null && td2 != null) {
                return td1.equals(td2);
            }
            return false;
        }
    }

	public List<RunningAppProcessInfo> getRunningAppProcesses() {
		String packageName = AtlLoadedApp.getPrimaryApplication().pkg.packageName;
		RunningAppProcessInfo info = new RunningAppProcessInfo(packageName, Process.myPid(), new String[] {packageName});
		fillMyProcessState(info);
		return Arrays.asList(info);
	}

	public boolean isLowRamDevice() {
		return isLowRamDeviceStatic();
	}

	public static boolean isLowRamDeviceStatic() {
		return "true".equals(android.os.SystemProperties.get("ro.config.low_ram"));
	}

	public static class MemoryInfo implements Parcelable {
		public long availMem;
		public long totalMem;
		public long threshold;
		public boolean lowMemory;
		public long hiddenAppThreshold;
		public long secondaryServerThreshold;
		public long visibleAppThreshold;
		public long foregroundAppThreshold;
		public MemoryInfo() {
		}
		public int describeContents() {
			return 0;
		}
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeLong(availMem);
			dest.writeLong(totalMem);
			dest.writeLong(threshold);
			dest.writeInt(lowMemory ? 1 : 0);
			dest.writeLong(hiddenAppThreshold);
			dest.writeLong(secondaryServerThreshold);
			dest.writeLong(visibleAppThreshold);
			dest.writeLong(foregroundAppThreshold);
		}
		public void readFromParcel(Parcel source) {
			availMem = source.readLong();
			totalMem = source.readLong();
			threshold = source.readLong();
			lowMemory = source.readInt() != 0;
			hiddenAppThreshold = source.readLong();
			secondaryServerThreshold = source.readLong();
			visibleAppThreshold = source.readLong();
			foregroundAppThreshold = source.readLong();
		}
		public static final Creator<MemoryInfo> CREATOR
				= new Creator<MemoryInfo>() {
			public MemoryInfo createFromParcel(Parcel source) {
				return new MemoryInfo(source);
			}
			public MemoryInfo[] newArray(int size) {
				return new MemoryInfo[size];
			}
		};
		private MemoryInfo(Parcel source) {
			readFromParcel(source);
		}
	}

	public Debug.MemoryInfo[] getProcessMemoryInfo(int[] pids) {
		Debug.MemoryInfo[] infos = new Debug.MemoryInfo[pids.length];
		for (int i = 0; i < pids.length; i++) {
			infos[i] = new Debug.MemoryInfo();
			if (pids[i] == Process.myPid())
				Debug.getMemoryInfo(infos[i]);
		}
		return infos;
	}

	public void getMemoryInfo(MemoryInfo outInfo) {
		long total = -1, avail = -1, free = -1, cached = -1;
		try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
			String line;
			while ((line = r.readLine()) != null) {
				int colon = line.indexOf(':');
				if (colon < 0)
					continue;
				String key = line.substring(0, colon);
				long kb;
				try {
					kb = Long.parseLong(line.substring(colon + 1).trim().split("\\s+")[0]);
				} catch (NumberFormatException e) {
					continue;
				}
				if (key.equals("MemTotal"))
					total = kb * 1024;
				else if (key.equals("MemAvailable"))
					avail = kb * 1024;
				else if (key.equals("MemFree"))
					free = kb * 1024;
				else if (key.equals("Cached"))
					cached = kb * 1024;
			}
		} catch (java.io.IOException e) {
			return;
		}
		if (total <= 0)
			return;
		if (avail < 0)
			avail = Math.max(0, free) + Math.max(0, cached);
		outInfo.totalMem = total;
		outInfo.availMem = avail;
		// no lowmemorykiller minfree values here, so use 1/12 of RAM as webOS-ATL does
		outInfo.threshold = Math.max(48L << 20, Math.min(160L << 20, total / 12));
		outInfo.lowMemory = avail <= outInfo.threshold;
	}

	public ConfigurationInfo getDeviceConfigurationInfo() {
		ConfigurationInfo config = new ConfigurationInfo();
		config.reqTouchScreen = android.content.res.Configuration.TOUCHSCREEN_NOTOUCH;
		config.reqKeyboardType = android.content.res.Configuration.KEYBOARD_NOKEYS;
		config.reqNavigation = android.content.res.Configuration.NAVIGATION_DPAD;
		config.reqInputFeatures = ConfigurationInfo.INPUT_FEATURE_FIVE_WAY_NAV;
		// AOSP gives 0x20000 when the property is missing
		config.reqGlEsVersion = android.os.SystemProperties.getInt("ro.opengles.version", 0x20000);
		return config;
	}

	public int getMemoryClass() {
		return staticGetMemoryClass();
	}

	public int getLargeMemoryClass() {
		return staticGetMemoryClass();
	}

	static int staticGetMemoryClass() {
		return (int)(Runtime.getRuntime().maxMemory() / (1024 * 1024));
	}

	public static void getMyMemoryState(RunningAppProcessInfo outInfo) {
		fillMyProcessState(outInfo);
	}

	public boolean clearApplicationUserData() {
		File[] children = AtlLoadedApp.getPrimaryApplication().getApplication().getDataDir().listFiles();
		if (children != null) {
			for (File child : children) {
				if (USER_DATA_DIRS.contains(child.getName()) || child.getName().startsWith("app_"))
					deleteRecursive(child);
			}
		}
		Process.killProcess(Process.myPid());
		return true;
	}

	private static final List<String> USER_DATA_DIRS = Arrays.asList("files", "cache", "code_cache", "databases", "shared_prefs", "no_backup");

	private static void deleteRecursive(File file) {
		if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
			File[] children = file.listFiles();
			if (children != null) {
				for (File child : children)
					deleteRecursive(child);
			}
		}
		file.delete();
	}

	public static class ProcessErrorStateInfo implements Parcelable {
		public static final int NO_ERROR = 0;
		public static final int CRASHED = 1;
		public static final int NOT_RESPONDING = 2;
		public int condition;
		public String processName;
		public int pid;
		public int uid;
		public String tag;
		public String shortMsg;
		public String longMsg;
		public String stackTrace;
		public byte[] crashData = null;
		public ProcessErrorStateInfo() {
		}
		@Override
		public int describeContents() {
			return 0;
		}
		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(condition);
			dest.writeString(processName);
			dest.writeInt(pid);
			dest.writeInt(uid);
			dest.writeString(tag);
			dest.writeString(shortMsg);
			dest.writeString(longMsg);
			dest.writeString(stackTrace);
		}
		public void readFromParcel(Parcel source) {
			condition = source.readInt();
			processName = source.readString();
			pid = source.readInt();
			uid = source.readInt();
			tag = source.readString();
			shortMsg = source.readString();
			longMsg = source.readString();
			stackTrace = source.readString();
		}
		public static final Creator<ProcessErrorStateInfo> CREATOR =
				new Creator<ProcessErrorStateInfo>() {
			public ProcessErrorStateInfo createFromParcel(Parcel source) {
				return new ProcessErrorStateInfo(source);
			}
			public ProcessErrorStateInfo[] newArray(int size) {
				return new ProcessErrorStateInfo[size];
			}
		};
		private ProcessErrorStateInfo(Parcel source) {
			readFromParcel(source);
		}
	}

	/** A task of this process. The launcher of the TV has no recent list, so the recent flag changes only the task information. */
	public static class AppTask {
		private final int id;

		AppTask(int id) {
			this.id = id;
		}

		private Task task() {
			Task task = ActivityTaskSupervisor.anyTaskForId(id);
			if (task == null)
				throw new IllegalArgumentException("Unable to find task ID " + id);
			return task;
		}

		public void finishAndRemoveTask() {
			final Task task = task();
			onMainThread(() -> ActivityTaskSupervisor.removeTask(task, "finish-and-remove-task"));
		}

		public RecentTaskInfo getTaskInfo() {
			return task().getRecentTaskInfo();
		}

		public void moveToFront() {
			task();
			moveToFrontInner(id);
		}

		public void startActivity(Context context, android.content.Intent intent, Bundle options) {
			task();
			ActivityOptions inTask = options != null ? ActivityOptions.fromBundle(options) : ActivityOptions.makeBasic();
			inTask.setLaunchTaskId(id);
			((ContextImpl)AtlLoadedApp.getPrimaryApplication().getApplication().getBaseContext()).atlStartActivity(intent, inTask.toBundle());
		}

		public void setExcludeFromRecents(boolean exclude) {
			android.content.Intent intent = task().getBaseIntent();
			if (exclude)
				intent.addFlags(android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
			else
				intent.removeFlags(android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
		}
	}

	private static void onMainThread(Runnable action) {
		if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
			action.run();
		else
			ActivityTaskSupervisor.handler().post(action);
	}

	private static void moveToFrontInner(int taskId) {
		onMainThread(() -> {
			Task task = ActivityTaskSupervisor.anyTaskForId(taskId);
			if (task == null)
				return;
			ActivityTaskSupervisor.homeTask().moveTaskToFront(task, false, "moveTaskToFront");
			ActivityTaskSupervisor.windowsChanged();
		});
	}

	public List<ActivityManager.AppTask> getAppTasks() {
		List<AppTask> tasks = new ArrayList<>();
		for (Task task : ActivityTaskSupervisor.tasksTopFirst())
			if (!task.isActivityTypeHome())
				tasks.add(new AppTask(task.mTaskId));
		return tasks;
	}

	public static class RecentTaskInfo extends TaskInfo implements Parcelable {
		public static class PersistedTaskSnapshotData {
			public @Nullable Point taskSize;
			public @Nullable Rect contentInsets;
			public @Nullable Point bufferSize;
			public void set(PersistedTaskSnapshotData other) {
				taskSize = other.taskSize;
				contentInsets = other.contentInsets;
				bufferSize = other.bufferSize;
			}
		}
		@Deprecated
		public int id;
		@Deprecated
		public int persistentId;
		@Deprecated
		public CharSequence description;
		@Deprecated
		public int affiliatedTaskId;
		public ArrayList<RecentTaskInfo> childrenTaskInfos = new ArrayList<>();
		public PersistedTaskSnapshotData lastSnapshotData = new PersistedTaskSnapshotData();
		public RecentTaskInfo() {
		}
		private RecentTaskInfo(Parcel source) {
			readFromParcel(source);
		}
		@Override
		public int describeContents() {
			return 0;
		}
		public void readFromParcel(Parcel source) {
			id = source.readInt();
			persistentId = source.readInt();
			childrenTaskInfos = source.readArrayList(RecentTaskInfo.class.getClassLoader());
			lastSnapshotData.taskSize = source.readTypedObject(Point.CREATOR);
			lastSnapshotData.contentInsets = source.readTypedObject(Rect.CREATOR);
			lastSnapshotData.bufferSize = source.readTypedObject(Point.CREATOR);
			super.readFromParcel(source);
		}
		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(id);
			dest.writeInt(persistentId);
			dest.writeList(childrenTaskInfos);
			dest.writeTypedObject(lastSnapshotData.taskSize, flags);
			dest.writeTypedObject(lastSnapshotData.contentInsets, flags);
			dest.writeTypedObject(lastSnapshotData.bufferSize, flags);
			super.writeToParcel(dest, flags);
		}
		public static final Creator<RecentTaskInfo> CREATOR
				= new Creator<RecentTaskInfo>() {
			public RecentTaskInfo createFromParcel(Parcel source) {
				return new RecentTaskInfo(source);
			}
			public RecentTaskInfo[] newArray(int size) {
				return new RecentTaskInfo[size];
			}
		};
		public void dump(PrintWriter pw, String indent) {
			pw.println(); pw.print("   ");
			pw.print(" id="); pw.print(persistentId);
			pw.print(" userId="); pw.print(userId);
			pw.print(" hasTask="); pw.print((id != -1));
			pw.print(" lastActiveTime="); pw.println(lastActiveTime);
			pw.print("   "); pw.print(" baseIntent="); pw.println(baseIntent);
			if (baseActivity != null) {
				pw.print("   "); pw.print(" baseActivity=");
				pw.println(baseActivity.toShortString());
			}
			if (topActivity != null) {
				pw.print("   "); pw.print(" topActivity="); pw.println(topActivity.toShortString());
			}
			if (origActivity != null) {
				pw.print("   "); pw.print(" origActivity=");
				pw.println(origActivity.toShortString());
			}
			if (realActivity != null) {
				pw.print("   "); pw.print(" realActivity=");
				pw.println(realActivity.toShortString());
			}
			pw.print("   ");
			pw.print(" isExcluded=");
			pw.print(((baseIntent.getFlags() & android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0));
			pw.print(" activityType="); pw.print(WindowConfiguration.activityTypeToString(getActivityType()));
			pw.print(" windowingMode="); pw.print(WindowConfiguration.windowingModeToString(getWindowingMode()));
			pw.print(" supportsSplitScreenMultiWindow="); pw.print(supportsSplitScreenMultiWindow);
			pw.print(" supportsMultiWindow=");
			pw.println(supportsMultiWindow);
			if (taskDescription != null) {
				pw.print("   ");
				final ActivityManager.TaskDescription td = taskDescription;
				pw.print(" taskDescription {");
				pw.print(" colorBackground=#");
				pw.print(Integer.toHexString(td.getBackgroundColor()));
				pw.print(" colorPrimary=#");
				pw.print(Integer.toHexString(td.getPrimaryColor()));
				pw.print(" iconRes=");
				pw.print(td.getIconResourcePackage() + "/" + td.getIconResource());
				pw.print(" iconBitmap=");
				pw.print(td.getIconFilename() != null || td.getInMemoryIcon() != null);
				pw.print(" resizeMode=");
				pw.print(ActivityInfo.resizeModeToString(td.getResizeMode()));
				pw.print(" minWidth="); pw.print(td.getMinWidth());
				pw.print(" minHeight="); pw.print(td.getMinHeight());
				pw.print(" colorBackgroundFloating=#");
				pw.print(Integer.toHexString(td.getBackgroundColorFloating()));
				pw.println(" }");
			}
			pw.print("   ");
			pw.print(" lastSnapshotData {");
			pw.print(" taskSize=" + lastSnapshotData.taskSize);
			pw.print(" contentInsets=" + lastSnapshotData.contentInsets);
			pw.print(" bufferSize=" + lastSnapshotData.bufferSize);
			pw.println(" }");
		}
	}

	public static class RunningTaskInfo extends TaskInfo implements Parcelable {
		@Deprecated
		public int id;
		@Deprecated
		public Bitmap thumbnail;
		@Deprecated
		public CharSequence description;
		@Deprecated
		public int numRunning;
		public RunningTaskInfo() {
		}
		private RunningTaskInfo(Parcel source) {
			readFromParcel(source);
		}
		@Override
		public int describeContents() {
			return 0;
		}
		public void readFromParcel(Parcel source) {
			id = source.readInt();
			super.readFromParcel(source);
		}
		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(id);
			super.writeToParcel(dest, flags);
		}
		public static final Creator<RunningTaskInfo> CREATOR = new Creator<RunningTaskInfo>() {
			public RunningTaskInfo createFromParcel(Parcel source) {
				return new RunningTaskInfo(source);
			}
			public RunningTaskInfo[] newArray(int size) {
				return new RunningTaskInfo[size];
			}
		};
	}

	public List<RecentTaskInfo> getRecentTasks(int maxNum, int flags) {
		if (maxNum < 0)
			throw new IllegalArgumentException("The requested number of tasks should be >= 0");
		List<RecentTaskInfo> tasks = new ArrayList<>();
		for (Task task : ActivityTaskSupervisor.tasksTopFirst()) {
			if (tasks.size() >= maxNum)
				break;
			if (task.isActivityTypeHome() || !task.hasChild())
				continue;
			boolean excluded = (task.getBaseIntent().getFlags() & android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0;
			// Android always reports the first task.
			if (tasks.isEmpty() || !excluded || (flags & RECENT_WITH_EXCLUDED) != 0)
				tasks.add(task.getRecentTaskInfo());
		}
		return tasks;
	}

	/** The tasks of this process and, at its place in the order, the task of the launcher. */
	public List<RunningTaskInfo> getRunningTasks(int maxNum) {
		List<RunningTaskInfo> tasks = new ArrayList<>();
		if (ActivityTaskSupervisor.isHostHidden() && maxNum > 0)
			tasks.add(ActivityTaskSupervisor.homeTask().getRunningTaskInfo());
		for (Task task : ActivityTaskSupervisor.tasksTopFirst()) {
			if (tasks.size() >= maxNum)
				break;
			if (task.isActivityTypeHome() ? !ActivityTaskSupervisor.isHostHidden() : task.hasChild())
				tasks.add(task.getRunningTaskInfo());
		}
		return tasks;
	}

	public List<ActivityManager.ProcessErrorStateInfo> getProcessesInErrorState() {
		return new ArrayList<>();
	}

	public static class RunningServiceInfo implements Parcelable {
		public ComponentName service;
		public int pid;
		public int uid;
		public String process;
		public boolean foreground;
		public long activeSince;
		public boolean started;
		public int clientCount;
		public int crashCount;
		public long lastActivityTime;
		public long restarting;
		public static final int FLAG_STARTED = 1<<0;
		public static final int FLAG_FOREGROUND = 1<<1;
		public static final int FLAG_SYSTEM_PROCESS = 1<<2;
		public static final int FLAG_PERSISTENT_PROCESS = 1<<3;
		public int flags;
		public String clientPackage;
		public int clientLabel;
		public RunningServiceInfo() {
		}
		public int describeContents() {
			return 0;
		}
		public void writeToParcel(Parcel dest, int flags) {
			ComponentName.writeToParcel(service, dest);
			dest.writeInt(pid);
			dest.writeInt(uid);
			dest.writeString(process);
			dest.writeInt(foreground ? 1 : 0);
			dest.writeLong(activeSince);
			dest.writeInt(started ? 1 : 0);
			dest.writeInt(clientCount);
			dest.writeInt(crashCount);
			dest.writeLong(lastActivityTime);
			dest.writeLong(restarting);
			dest.writeInt(this.flags);
			dest.writeString(clientPackage);
			dest.writeInt(clientLabel);
		}
		public void readFromParcel(Parcel source) {
			service = ComponentName.readFromParcel(source);
			pid = source.readInt();
			uid = source.readInt();
			process = source.readString();
			foreground = source.readInt() != 0;
			activeSince = source.readLong();
			started = source.readInt() != 0;
			clientCount = source.readInt();
			crashCount = source.readInt();
			lastActivityTime = source.readLong();
			restarting = source.readLong();
			flags = source.readInt();
			clientPackage = source.readString();
			clientLabel = source.readInt();
		}
		public static final Creator<RunningServiceInfo> CREATOR = new Creator<RunningServiceInfo>() {
			public RunningServiceInfo createFromParcel(Parcel source) {
				return new RunningServiceInfo(source);
			}
			public RunningServiceInfo[] newArray(int size) {
				return new RunningServiceInfo[size];
			}
		};
		private RunningServiceInfo(Parcel source) {
			readFromParcel(source);
		}
	}

	public List<RunningServiceInfo> getRunningServices(int maxNum)
	    throws SecurityException {
		return AtlLoadedApp.getPrimaryApplication().getRunningServiceInfos(maxNum);
	}

	public List<ApplicationExitInfo> getHistoricalProcessExitReasons(String pkgname, int pid, int maxNum) {
		return Collections.emptyList();
	}

	public static boolean isUserAMonkey() { return false; }

	public void moveTaskToFront(int taskId, int flags) {
		moveTaskToFront(taskId, flags, null);
	}

	public void moveTaskToFront(int taskId, int flags, Bundle options) {
		moveToFrontInner(taskId);
	}

	/** The launcher of the TV shows no tasks, so there is no place for one more. */
	public int addAppTask(Activity activity, android.content.Intent intent, TaskDescription description, Bitmap thumbnail) {
		java.util.Objects.requireNonNull(activity);
		java.util.Objects.requireNonNull(intent);
		java.util.Objects.requireNonNull(thumbnail);
		return -1;
	}

	public android.util.Size getAppTaskThumbnailSize() {
		Resources res = Resources.getSystem();
		return new android.util.Size(res.getDimensionPixelSize(com.android.internal.R.dimen.thumbnail_width),
				res.getDimensionPixelSize(com.android.internal.R.dimen.thumbnail_height));
	}

	public int getLockTaskModeState() {
		return LOCK_TASK_MODE_NONE;
	}

	@Deprecated
	public boolean isInLockTaskMode() {
		return getLockTaskModeState() != LOCK_TASK_MODE_NONE;
	}

	public PendingIntent getRunningServiceControlPanel(android.content.ComponentName service) throws SecurityException {
		return null;
	}

	public boolean isBackgroundRestricted() {
		return mContext.getSystemService(AppOpsManager.class).unsafeCheckOpRawNoThrow(AppOpsManager.OP_RUN_ANY_IN_BACKGROUND, Process.myUid(), mContext.getOpPackageName()) != AppOpsManager.MODE_ALLOWED;
	}

	public static boolean isLowMemoryKillReportSupported() {
		return android.os.SystemProperties.getBoolean("persist.sys.lmk.reportkills", false);
	}

	// The TV ends the processes of other packages itself, and Android does not end the process in front.
	public void killBackgroundProcesses(String packageName) {}

	@Deprecated
	public void restartPackage(String packageName) {
		killBackgroundProcesses(packageName);
	}

	public void setWatchHeapLimit(long pssSize) {}

	public void clearWatchHeapLimit() {}

	public static void setVrThread(int tid) {}

	public void appNotResponding(String reason) {
		android.util.Slog.e("ActivityManager", "ANR in " + AtlLoadedApp.getPrimaryApplication().pkg.packageName + "\nReason: " + reason);
	}

	/** This process has no service that can print the state of a package. */
	public void dumpPackageState(java.io.FileDescriptor fd, String packageName) {}

	// generated stubs
	public int getLauncherLargeIconSize() {
		Resources res = Resources.getSystem();
		int size = res.getDimensionPixelSize(android.R.dimen.app_icon_size);
		if (res.getConfiguration().smallestScreenWidthDp < 600)
			return size;
		switch (res.getDisplayMetrics().densityDpi) {
			case android.util.DisplayMetrics.DENSITY_LOW:
				return size * 160 / 120;
			case android.util.DisplayMetrics.DENSITY_MEDIUM:
				return size * 240 / 160;
			case android.util.DisplayMetrics.DENSITY_TV:
			case android.util.DisplayMetrics.DENSITY_HIGH:
				return size * 320 / 240;
			case android.util.DisplayMetrics.DENSITY_XHIGH:
				return size * 480 / 320;
			case android.util.DisplayMetrics.DENSITY_XXHIGH:
				return size * 640 / 480;
			default:
				return (int)(size * 1.5f + .5f);
		}
	}

	public int getLauncherLargeIconDensity() {
		Resources res = Resources.getSystem();
		int density = res.getDisplayMetrics().densityDpi;
		if (res.getConfiguration().smallestScreenWidthDp < 600)
			return density;
		switch (density) {
			case android.util.DisplayMetrics.DENSITY_LOW:
				return android.util.DisplayMetrics.DENSITY_MEDIUM;
			case android.util.DisplayMetrics.DENSITY_MEDIUM:
				return android.util.DisplayMetrics.DENSITY_HIGH;
			case android.util.DisplayMetrics.DENSITY_TV:
			case android.util.DisplayMetrics.DENSITY_HIGH:
				return android.util.DisplayMetrics.DENSITY_XHIGH;
			case android.util.DisplayMetrics.DENSITY_XHIGH:
				return android.util.DisplayMetrics.DENSITY_XXHIGH;
			case android.util.DisplayMetrics.DENSITY_XXHIGH:
				return android.util.DisplayMetrics.DENSITY_XHIGH * 2;
			default:
				return (int)(density * 1.5f + .5f);
		}
	}
	public boolean isActivityStartAllowedOnDisplay(android.content.Context context, int displayId, android.content.Intent intent) { return displayId == android.view.Display.DEFAULT_DISPLAY; }
	public static boolean isRunningInTestHarness() { return false; }
	public static boolean isRunningInUserTestHarness() { return false; }
	public void setProcessStateSummary(byte[] a0) {}

	public static final int ASSIST_CONTEXT_BASIC = 0;
	static public boolean isHighEndGfx() {
		return !isLowRamDeviceStatic()
				&& !Resources.getSystem()
						.getBoolean(com.android.internal.R.bool.config_avoidGfxAccel);
	}

	private static final IActivityManager service = new com.android.server.am.AtlActivityManagerService();

	public static IActivityManager getService() {
		return service;
	}

	public static int getCurrentUser() {
		return UserHandle.USER_SYSTEM;
	}

	public static boolean isSystemReady() {
		return true;
	}

	public static int checkComponentPermission(String permission, int uid, int owningUid, boolean exported) {
		if (owningUid >= 0 && UserHandle.isSameApp(uid, owningUid))
			return PackageManager.PERMISSION_GRANTED;
		if (!exported)
			return PackageManager.PERMISSION_DENIED;
		if (permission == null)
			return PackageManager.PERMISSION_GRANTED;
		return AppGlobals.getInitialApplication().checkPermission(permission, -1, uid);
	}

	public static final class PendingIntentInfo implements Parcelable {
private final String mCreatorPackage;
		private final int mCreatorUid;
		private final boolean mImmutable;
		private final int mIntentSenderType;
		public PendingIntentInfo(String creatorPackage, int creatorUid, boolean immutable,
				int intentSenderType) {
			mCreatorPackage = creatorPackage;
			mCreatorUid = creatorUid;
			mImmutable = immutable;
			mIntentSenderType = intentSenderType;
		}
		public String getCreatorPackage() {
			return mCreatorPackage;
		}
		public int getCreatorUid() {
			return mCreatorUid;
		}
		public boolean isImmutable() {
			return mImmutable;
		}
		public int getIntentSenderType() {
			return mIntentSenderType;
		}
		@Override
		public int describeContents() {
			return 0;
		}
		@Override
		public void writeToParcel(Parcel parcel, int flags) {
			parcel.writeString(mCreatorPackage);
			parcel.writeInt(mCreatorUid);
			parcel.writeBoolean(mImmutable);
			parcel.writeInt(mIntentSenderType);
		}
		public static final Creator<PendingIntentInfo> CREATOR =
				new Creator<PendingIntentInfo>() {
					@Override
					public PendingIntentInfo createFromParcel(Parcel in) {
						return new PendingIntentInfo(
								 in.readString(),
								 in.readInt(),
								 in.readBoolean(),
								 in.readInt());
					}
					@Override
					public PendingIntentInfo[] newArray(int size) {
						return new PendingIntentInfo[size];
					}
				};
	}
}
