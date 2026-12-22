package android.app;

import android.annotation.ColorInt;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.LocusId;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.CharacterStyle;
import android.text.style.RelativeSizeSpan;
import android.text.style.TextAppearanceSpan;
import android.util.Log;
import android.util.Pair;
import android.util.SparseArray;
import android.view.Gravity;
import android.widget.RemoteViews;
import com.android.internal.R;
import com.android.internal.util.ArrayUtils;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class Notification implements Parcelable {
	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(android.os.Parcel parcel, int flags) {
		parcel.writeLong(when);
		parcel.writeLong(creationTime);
		parcel.writeInt(icon);
		parcel.writeInt(iconLevel);
		parcel.writeInt(number);
		PendingIntent.writePendingIntentOrNullToParcel(contentIntent, parcel);
		PendingIntent.writePendingIntentOrNullToParcel(deleteIntent, parcel);
		PendingIntent.writePendingIntentOrNullToParcel(fullScreenIntent, parcel);
		parcel.writeCharSequence(tickerText);
		parcel.writeTypedObject(sound, flags);
		parcel.writeInt(audioStreamType);
		parcel.writeInt(audioAttributes != null ? 1 : 0);
		if (audioAttributes != null) {
			parcel.writeInt(audioAttributes.getUsage());
			parcel.writeInt(audioAttributes.getContentType());
			parcel.writeInt(audioAttributes.getFlags());
		}
		parcel.writeLongArray(vibrate);
		parcel.writeInt(ledARGB);
		parcel.writeInt(ledOnMS);
		parcel.writeInt(ledOffMS);
		parcel.writeInt(defaults);
		parcel.writeInt(this.flags);
		parcel.writeInt(priority);
		parcel.writeInt(color);
		parcel.writeInt(visibility);
		parcel.writeString(category);
		parcel.writeString(mGroupKey);
		parcel.writeString(mSortKey);
		parcel.writeBundle(extras);
		parcel.writeTypedObject(mSmallIcon, flags);
		parcel.writeTypedObject(mLargeIcon, flags);
		parcel.writeString(mChannelId);
		parcel.writeLong(mTimeout);
		parcel.writeString(mShortcutId);
		parcel.writeCharSequence(mSettingsText);
		parcel.writeInt(mGroupAlertBehavior);
		parcel.writeInt(mBadgeIcon);
		parcel.writeInt(mAllowSystemGeneratedContextualActions ? 1 : 0);
		parcel.writeTypedArray(actions, flags);
		parcel.writeTypedObject(publicVersion, flags);
		parcel.writeTypedObject(mLocusId, flags);
		parcel.writeTypedObject(mBubbleMetadata, flags);
		parcel.writeInt(mFgsDeferBehavior);
		parcel.writeTypedObject(contentView, flags);
		parcel.writeTypedObject(bigContentView, flags);
		parcel.writeTypedObject(headsUpContentView, flags);
	}

	public Notification(android.os.Parcel parcel) {
		when = parcel.readLong();
		creationTime = parcel.readLong();
		icon = parcel.readInt();
		iconLevel = parcel.readInt();
		number = parcel.readInt();
		contentIntent = PendingIntent.readPendingIntentOrNullFromParcel(parcel);
		deleteIntent = PendingIntent.readPendingIntentOrNullFromParcel(parcel);
		fullScreenIntent = PendingIntent.readPendingIntentOrNullFromParcel(parcel);
		tickerText = parcel.readCharSequence();
		sound = parcel.readTypedObject(Uri.CREATOR);
		audioStreamType = parcel.readInt();
		if (parcel.readInt() != 0)
			audioAttributes = new AudioAttributes.Builder().setUsage(parcel.readInt()).setContentType(parcel.readInt()).setFlags(parcel.readInt()).build();
		vibrate = parcel.createLongArray();
		ledARGB = parcel.readInt();
		ledOnMS = parcel.readInt();
		ledOffMS = parcel.readInt();
		defaults = parcel.readInt();
		flags = parcel.readInt();
		priority = parcel.readInt();
		color = parcel.readInt();
		visibility = parcel.readInt();
		category = parcel.readString();
		mGroupKey = parcel.readString();
		mSortKey = parcel.readString();
		extras = parcel.readBundle(getClass().getClassLoader());
		if (extras == null)
			extras = new Bundle();
		mSmallIcon = parcel.readTypedObject(Icon.CREATOR);
		mLargeIcon = parcel.readTypedObject(Icon.CREATOR);
		mChannelId = parcel.readString();
		mTimeout = parcel.readLong();
		mShortcutId = parcel.readString();
		mSettingsText = parcel.readCharSequence();
		mGroupAlertBehavior = parcel.readInt();
		mBadgeIcon = parcel.readInt();
		mAllowSystemGeneratedContextualActions = parcel.readInt() != 0;
		actions = parcel.createTypedArray(Action.CREATOR);
		publicVersion = parcel.readTypedObject(Notification.CREATOR);
		mLocusId = parcel.readTypedObject(LocusId.CREATOR);
		mBubbleMetadata = parcel.readTypedObject(BubbleMetadata.CREATOR);
		mFgsDeferBehavior = parcel.readInt();
		contentView = parcel.readTypedObject(RemoteViews.CREATOR);
		bigContentView = parcel.readTypedObject(RemoteViews.CREATOR);
		headsUpContentView = parcel.readTypedObject(RemoteViews.CREATOR);
	}

	public static final Parcelable.Creator<Notification> CREATOR = new Parcelable.Creator<Notification>() {
		@Override
		public Notification createFromParcel(android.os.Parcel parcel) {
			return new Notification(parcel);
		}

		@Override
		public Notification[] newArray(int size) {
			return new Notification[size];
		}
	};

	private static final String TAG = "Notification";

	public static final int FOREGROUND_SERVICE_DEFAULT = 0;
	public static final int FOREGROUND_SERVICE_IMMEDIATE = 1;
	public static final int FOREGROUND_SERVICE_DEFERRED = 2;
	public static final String INTENT_CATEGORY_NOTIFICATION_PREFERENCES = "android.intent.category.NOTIFICATION_PREFERENCES";
	public static final String EXTRA_CHANNEL_ID = "android.intent.extra.CHANNEL_ID";
	public static final String EXTRA_CHANNEL_GROUP_ID = "android.intent.extra.CHANNEL_GROUP_ID";
	public static final String EXTRA_NOTIFICATION_TAG = "android.intent.extra.NOTIFICATION_TAG";
	public static final String EXTRA_NOTIFICATION_ID = "android.intent.extra.NOTIFICATION_ID";
	public static final int DEFAULT_ALL = ~0;
	public static final int DEFAULT_SOUND = 1;
	public static final int DEFAULT_VIBRATE = 2;
	public static final int DEFAULT_LIGHTS = 4;
	public static final int MAX_ACTION_BUTTONS = 3;
	public static final String EXTRA_REMOTE_INPUT_DRAFT = "android.remoteInputDraft";
	public static final int STREAM_DEFAULT = -1;
	public static final int FLAG_SHOW_LIGHTS = 0x00000001;
	public static final int FLAG_ONGOING_EVENT = 0x00000002;
	public static final int FLAG_INSISTENT = 0x00000004;
	public static final int FLAG_ONLY_ALERT_ONCE = 0x00000008;
	public static final int FLAG_AUTO_CANCEL = 0x00000010;
	public static final int FLAG_NO_CLEAR = 0x00000020;
	public static final int FLAG_FOREGROUND_SERVICE = 0x00000040;
	public static final int FLAG_HIGH_PRIORITY = 0x00000080;
	public static final int FLAG_LOCAL_ONLY = 0x00000100;
	public static final int FLAG_GROUP_SUMMARY = 0x00000200;
	public static final int FLAG_AUTOGROUP_SUMMARY = 0x00000400;
	public static final int FLAG_CAN_COLORIZE = 0x00000800;
	public static final int FLAG_BUBBLE = 0x00001000;
	public static final int PRIORITY_DEFAULT = 0;
	public static final int PRIORITY_LOW = -1;
	public static final int PRIORITY_MIN = -2;
	public static final int PRIORITY_HIGH = 1;
	public static final int PRIORITY_MAX = 2;
	public static final int COLOR_DEFAULT = 0;
	public static final int COLOR_INVALID = 1;
	public static final int VISIBILITY_PUBLIC = 1;
	public static final int VISIBILITY_PRIVATE = 0;
	public static final int VISIBILITY_SECRET = -1;

	public @interface NotificationVisibilityOverride {}
	public static final String CATEGORY_CALL = "call";
	public static final String CATEGORY_NAVIGATION = "navigation";
	public static final String CATEGORY_MESSAGE = "msg";
	public static final String CATEGORY_EMAIL = "email";
	public static final String CATEGORY_EVENT = "event";
	public static final String CATEGORY_PROMO = "promo";
	public static final String CATEGORY_ALARM = "alarm";
	public static final String CATEGORY_PROGRESS = "progress";
	public static final String CATEGORY_SOCIAL = "social";
	public static final String CATEGORY_ERROR = "err";
	public static final String CATEGORY_TRANSPORT = "transport";
	public static final String CATEGORY_SYSTEM = "sys";
	public static final String CATEGORY_SERVICE = "service";
	public static final String CATEGORY_RECOMMENDATION = "recommendation";
	public static final String CATEGORY_STATUS = "status";
	public static final String CATEGORY_REMINDER = "reminder";
	public static final String CATEGORY_CAR_EMERGENCY = "car_emergency";
	public static final String CATEGORY_CAR_WARNING = "car_warning";
	public static final String CATEGORY_CAR_INFORMATION = "car_information";
	public static final String CATEGORY_WORKOUT = "workout";
	public static final String CATEGORY_LOCATION_SHARING = "location_sharing";
	public static final String CATEGORY_STOPWATCH = "stopwatch";
	public static final String CATEGORY_MISSED_CALL = "missed_call";
	public static final String EXTRA_TITLE = "android.title";
	public static final String EXTRA_TITLE_BIG = EXTRA_TITLE + ".big";
	public static final String EXTRA_TEXT = "android.text";
	public static final String EXTRA_SUB_TEXT = "android.subText";
	public static final String EXTRA_REMOTE_INPUT_HISTORY = "android.remoteInputHistory";
	public static final String EXTRA_REMOTE_INPUT_HISTORY_ITEMS = "android.remoteInputHistoryItems";
	public static final String EXTRA_SHOW_REMOTE_INPUT_SPINNER = "android.remoteInputSpinner";
	public static final String EXTRA_HIDE_SMART_REPLIES = "android.hideSmartReplies";
	public static final String EXTRA_INFO_TEXT = "android.infoText";
	public static final String EXTRA_SUMMARY_TEXT = "android.summaryText";
	public static final String EXTRA_BIG_TEXT = "android.bigText";
	public static final String EXTRA_SMALL_ICON = "android.icon";
	public static final String EXTRA_LARGE_ICON = "android.largeIcon";
	public static final String EXTRA_LARGE_ICON_BIG = EXTRA_LARGE_ICON + ".big";
	public static final String EXTRA_PROGRESS = "android.progress";
	public static final String EXTRA_PROGRESS_MAX = "android.progressMax";
	public static final String EXTRA_PROGRESS_INDETERMINATE = "android.progressIndeterminate";
	public static final String EXTRA_SHOW_CHRONOMETER = "android.showChronometer";
	public static final String EXTRA_CHRONOMETER_COUNT_DOWN = "android.chronometerCountDown";
	public static final String EXTRA_SHOW_WHEN = "android.showWhen";
	public static final String EXTRA_PICTURE = "android.picture";
	public static final String EXTRA_PICTURE_ICON = "android.pictureIcon";
	public static final String EXTRA_PICTURE_CONTENT_DESCRIPTION = "android.pictureContentDescription";
	public static final String EXTRA_SHOW_BIG_PICTURE_WHEN_COLLAPSED = "android.showBigPictureWhenCollapsed";
	public static final String EXTRA_TEXT_LINES = "android.textLines";
	public static final String EXTRA_TEMPLATE = "android.template";
	public static final String EXTRA_PEOPLE = "android.people";
	public static final String EXTRA_PEOPLE_LIST = "android.people.list";
	public static final String EXTRA_ALLOW_DURING_SETUP = "android.allowDuringSetup";
	public static final String EXTRA_BACKGROUND_IMAGE_URI = "android.backgroundImageUri";
	public static final String EXTRA_MEDIA_SESSION = "android.mediaSession";
	public static final String EXTRA_COMPACT_ACTIONS = "android.compactActions";
	public static final String EXTRA_SELF_DISPLAY_NAME = "android.selfDisplayName";
	public static final String EXTRA_MESSAGING_PERSON = "android.messagingUser";
	public static final String EXTRA_CONVERSATION_TITLE = "android.conversationTitle";
	public static final String EXTRA_CONVERSATION_ICON = "android.conversationIcon";
	public static final String EXTRA_CONVERSATION_UNREAD_MESSAGE_COUNT = "android.conversationUnreadMessageCount";
	public static final String EXTRA_MESSAGES = "android.messages";
	public static final String EXTRA_HISTORIC_MESSAGES = "android.messages.historic";
	public static final String EXTRA_IS_GROUP_CONVERSATION = "android.isGroupConversation";
	public static final String EXTRA_CALL_TYPE = "android.callType";
	public static final String EXTRA_CALL_IS_VIDEO = "android.callIsVideo";
	public static final String EXTRA_CALL_PERSON = "android.callPerson";
	public static final String EXTRA_VERIFICATION_ICON = "android.verificationIcon";
	public static final String EXTRA_VERIFICATION_TEXT = "android.verificationText";
	public static final String EXTRA_ANSWER_INTENT = "android.answerIntent";
	public static final String EXTRA_DECLINE_INTENT = "android.declineIntent";
	public static final String EXTRA_HANG_UP_INTENT = "android.hangUpIntent";
	public static final String EXTRA_ANSWER_COLOR = "android.answerColor";
	public static final String EXTRA_DECLINE_COLOR = "android.declineColor";
	public static final String EXTRA_COLORIZED = "android.colorized";
	public static final String EXTRA_BUILDER_APPLICATION_INFO = "android.appInfo";
	public static final String EXTRA_CONTAINS_CUSTOM_VIEW = "android.contains.customView";
	public static final String EXTRA_REDUCED_IMAGES = "android.reduced.images";
	public static final String EXTRA_AUDIO_CONTENTS_URI = "android.audioContents";
	public static final String EXTRA_SUBSTITUTE_APP_NAME = "android.substName";
	public static final String EXTRA_FOREGROUND_APPS = "android.foregroundApps";
	public static final int GROUP_ALERT_ALL = 0;
	public static final int GROUP_ALERT_SUMMARY = 1;
	public static final int GROUP_ALERT_CHILDREN = 2;
	public static final int BADGE_ICON_NONE = 0;
	public static final int BADGE_ICON_SMALL = 1;
	public static final int BADGE_ICON_LARGE = 2;
	public static final AudioAttributes AUDIO_ATTRIBUTES_DEFAULT = new AudioAttributes.Builder()
	                                                                   .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
	                                                                   .setUsage(AudioAttributes.USAGE_NOTIFICATION)
	                                                                   .build();

	private int mFgsDeferBehavior;

	private static final int MAX_CHARSEQUENCE_LENGTH = 1024;
	private static final int MAX_REPLY_HISTORY = 5;

	public long when;
	private long creationTime;
	@Deprecated
	public int icon;
	public int iconLevel;
	public int number = 0;
	public PendingIntent contentIntent;
	public PendingIntent deleteIntent;
	public PendingIntent fullScreenIntent;
	public CharSequence tickerText;
	@Deprecated
	public RemoteViews tickerView;
	@Deprecated
	public RemoteViews contentView;
	@Deprecated
	public RemoteViews bigContentView;
	@Deprecated
	public RemoteViews headsUpContentView;
	@Deprecated
	public Bitmap largeIcon;
	@Deprecated
	public Uri sound;
	@Deprecated
	public int audioStreamType = STREAM_DEFAULT;
	@Deprecated
	public AudioAttributes audioAttributes = AUDIO_ATTRIBUTES_DEFAULT;
	@Deprecated
	public long[] vibrate;
	@Deprecated
	public int ledARGB;
	@Deprecated
	public int ledOnMS;
	@Deprecated
	public int ledOffMS;
	@Deprecated
	public int defaults;

	private static final List<Class<? extends Style>> PLATFORM_STYLE_CLASSES = Arrays.asList(
	    BigTextStyle.class, BigPictureStyle.class, InboxStyle.class, MediaStyle.class,
	    DecoratedCustomViewStyle.class, DecoratedMediaCustomViewStyle.class);

	public int flags;
	@Deprecated
	public int priority;
	public int color = COLOR_DEFAULT;
	public int visibility;
	public String category;

	private String mGroupKey;

	public String getGroup() {
		return mGroupKey;
	}

	private String mSortKey;

	public String getSortKey() {
		return mSortKey;
	}

	public Bundle extras = new Bundle();

	private Icon mSmallIcon;
	private Icon mLargeIcon;
	private String mChannelId;
	private long mTimeout;
	private String mShortcutId;
	private LocusId mLocusId;
	private CharSequence mSettingsText;
	private BubbleMetadata mBubbleMetadata;
	private int mGroupAlertBehavior = GROUP_ALERT_ALL;
	private int mBadgeIcon = BADGE_ICON_NONE;
	private boolean mAllowSystemGeneratedContextualActions = true;

	public static class Action implements Parcelable {
		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel out, int flags) {
			final Icon ic = getIcon();
			if (ic != null) {
				out.writeInt(1);
				ic.writeToParcel(out, 0);
			} else {
				out.writeInt(0);
			}
			TextUtils.writeToParcel(title, out, flags);
			if (actionIntent != null) {
				out.writeInt(1);
				actionIntent.writeToParcel(out, flags);
			} else {
				out.writeInt(0);
			}
			out.writeBundle(mExtras);
			out.writeTypedArray(mRemoteInputs, flags);
			out.writeInt(mAllowGeneratedReplies ? 1 : 0);
			out.writeInt(mSemanticAction);
			out.writeInt(mIsContextual ? 1 : 0);
			out.writeInt(mAuthenticationRequired ? 1 : 0);
		}

		private Action(Parcel in) {
			if (in.readInt() != 0) {
				mIcon = Icon.CREATOR.createFromParcel(in);
				if (mIcon.getType() == Icon.TYPE_RESOURCE) {
					icon = mIcon.getResId();
				}
			}
			title = TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in);
			if (in.readInt() == 1) {
				actionIntent = PendingIntent.CREATOR.createFromParcel(in);
			}
			mExtras = Bundle.setDefusable(in.readBundle(), true);
			mRemoteInputs = in.createTypedArray(RemoteInput.CREATOR);
			mAllowGeneratedReplies = in.readInt() == 1;
			mSemanticAction = in.readInt();
			mIsContextual = in.readInt() == 1;
			mAuthenticationRequired = in.readInt() == 1;
		}

		public static final Parcelable.Creator<Action> CREATOR = new Parcelable.Creator<Action>() {
			@Override
			public Action createFromParcel(Parcel in) {
				return new Action(in);
			}

			@Override
			public Action[] newArray(int size) {
				return new Action[size];
			}
		};

		private static final String EXTRA_DATA_ONLY_INPUTS = "android.extra.DATA_ONLY_INPUTS";

		public static final int SEMANTIC_ACTION_NONE = 0;
		public static final int SEMANTIC_ACTION_REPLY = 1;
		public static final int SEMANTIC_ACTION_MARK_AS_READ = 2;
		public static final int SEMANTIC_ACTION_MARK_AS_UNREAD = 3;
		public static final int SEMANTIC_ACTION_DELETE = 4;
		public static final int SEMANTIC_ACTION_ARCHIVE = 5;
		public static final int SEMANTIC_ACTION_MUTE = 6;
		public static final int SEMANTIC_ACTION_UNMUTE = 7;
		public static final int SEMANTIC_ACTION_THUMBS_UP = 8;
		public static final int SEMANTIC_ACTION_THUMBS_DOWN = 9;
		public static final int SEMANTIC_ACTION_CALL = 10;
		public static final int SEMANTIC_ACTION_MARK_CONVERSATION_AS_PRIORITY = 11;
		public static final int SEMANTIC_ACTION_CONVERSATION_IS_PHISHING = 12;

		private final Bundle mExtras;
		private Icon mIcon;
		private final RemoteInput[] mRemoteInputs;
		private boolean mAllowGeneratedReplies = true;
		private final int mSemanticAction;
		private final boolean mIsContextual;
		private boolean mAuthenticationRequired;

		@Deprecated
		public int icon;
		public CharSequence title;
		public PendingIntent actionIntent;

		@Deprecated
		public Action(int icon, CharSequence title, PendingIntent intent) {
			this(Icon.createWithResource("", icon), title, intent, new Bundle(), null, true,
			     SEMANTIC_ACTION_NONE, false, false);
		}

		private Action(Icon icon, CharSequence title, PendingIntent intent, Bundle extras,
		               RemoteInput[] remoteInputs, boolean allowGeneratedReplies,
		               int semanticAction, boolean isContextual,
		               boolean requireAuth) {
			this.mIcon = icon;
			if (icon != null && icon.getType() == Icon.TYPE_RESOURCE) {
				this.icon = icon.getResId();
			}
			this.title = title;
			this.actionIntent = intent;
			this.mExtras = extras != null ? extras : new Bundle();
			this.mRemoteInputs = remoteInputs;
			this.mAllowGeneratedReplies = allowGeneratedReplies;
			this.mSemanticAction = semanticAction;
			this.mIsContextual = isContextual;
			this.mAuthenticationRequired = requireAuth;
		}

		public Icon getIcon() {
			if (mIcon == null && icon != 0) {
				mIcon = Icon.createWithResource("", icon);
			}
			return mIcon;
		}

		public Bundle getExtras() {
			return mExtras;
		}

		public boolean getAllowGeneratedReplies() {
			return mAllowGeneratedReplies;
		}

		public RemoteInput[] getRemoteInputs() {
			return mRemoteInputs;
		}

		public int getSemanticAction() {
			return mSemanticAction;
		}

		public boolean isContextual() {
			return mIsContextual;
		}

		public RemoteInput[] getDataOnlyRemoteInputs() {
			return getParcelableArrayFromBundle(mExtras, EXTRA_DATA_ONLY_INPUTS, RemoteInput.class);
		}

		public boolean isAuthenticationRequired() {
			return mAuthenticationRequired;
		}

		public static final class Builder {
			private final Icon mIcon;
			private final CharSequence mTitle;
			private final PendingIntent mIntent;
			private boolean mAllowGeneratedReplies = true;
			private final Bundle mExtras;
			private ArrayList<RemoteInput> mRemoteInputs;
			private int mSemanticAction;
			private boolean mIsContextual;
			private boolean mAuthenticationRequired;

			@Deprecated
			public Builder(int icon, CharSequence title, PendingIntent intent) {
				this(Icon.createWithResource("", icon), title, intent);
			}

			public Builder(Icon icon, CharSequence title, PendingIntent intent) {
				this(icon, title, intent, new Bundle(), null, true, SEMANTIC_ACTION_NONE, false);
			}

			public Builder(Action action) {
				this(action.getIcon(), action.title, action.actionIntent,
				     new Bundle(action.mExtras), action.getRemoteInputs(),
				     action.getAllowGeneratedReplies(), action.getSemanticAction(),
				     action.isAuthenticationRequired());
			}

			private Builder(Icon icon, CharSequence title, PendingIntent intent, Bundle extras,
			                RemoteInput[] remoteInputs, boolean allowGeneratedReplies,
			                int semanticAction, boolean authRequired) {
				mIcon = icon;
				mTitle = title;
				mIntent = intent;
				mExtras = extras;
				if (remoteInputs != null) {
					mRemoteInputs = new ArrayList<>(remoteInputs.length);
					Collections.addAll(mRemoteInputs, remoteInputs);
				}
				mAllowGeneratedReplies = allowGeneratedReplies;
				mSemanticAction = semanticAction;
				mAuthenticationRequired = authRequired;
			}

			public Builder addExtras(Bundle extras) {
				if (extras != null) {
					mExtras.putAll(extras);
				}
				return this;
			}

			public Bundle getExtras() {
				return mExtras;
			}

			public Builder addRemoteInput(RemoteInput remoteInput) {
				if (mRemoteInputs == null) {
					mRemoteInputs = new ArrayList<RemoteInput>();
				}
				mRemoteInputs.add(remoteInput);
				return this;
			}

			public Builder setAllowGeneratedReplies(boolean allowGeneratedReplies) {
				mAllowGeneratedReplies = allowGeneratedReplies;
				return this;
			}

			public Builder setSemanticAction(int semanticAction) {
				mSemanticAction = semanticAction;
				return this;
			}

			public Builder setContextual(boolean isContextual) {
				mIsContextual = isContextual;
				return this;
			}

			public Builder extend(Extender extender) {
				extender.extend(this);
				return this;
			}

			public Builder setAuthenticationRequired(boolean authenticationRequired) {
				mAuthenticationRequired = authenticationRequired;
				return this;
			}

			private void checkContextualActionNullFields() {
				if (!mIsContextual)
					return;
				if (mIcon == null) {
					throw new NullPointerException("Contextual Actions must contain a valid icon");
				}
				if (mIntent == null) {
					throw new NullPointerException("Contextual Actions must contain a valid PendingIntent");
				}
			}

			public Action build() {
				checkContextualActionNullFields();
				ArrayList<RemoteInput> dataOnlyInputs = new ArrayList<>();
				RemoteInput[] previousDataInputs = getParcelableArrayFromBundle(mExtras, EXTRA_DATA_ONLY_INPUTS, RemoteInput.class);
				if (previousDataInputs != null) {
					for (RemoteInput input : previousDataInputs) {
						dataOnlyInputs.add(input);
					}
				}
				List<RemoteInput> textInputs = new ArrayList<>();
				if (mRemoteInputs != null) {
					for (RemoteInput input : mRemoteInputs) {
						if (input.isDataOnly()) {
							dataOnlyInputs.add(input);
						} else {
							textInputs.add(input);
						}
					}
				}
				if (!dataOnlyInputs.isEmpty()) {
					RemoteInput[] dataInputsArr = dataOnlyInputs.toArray(new RemoteInput[dataOnlyInputs.size()]);
					mExtras.putParcelableArray(EXTRA_DATA_ONLY_INPUTS, dataInputsArr);
				}
				RemoteInput[] textInputsArr = textInputs.isEmpty()
				                                  ? null
				                                  : textInputs.toArray(new RemoteInput[textInputs.size()]);
				return new Action(mIcon, mTitle, mIntent, mExtras, textInputsArr,
				                  mAllowGeneratedReplies, mSemanticAction, mIsContextual,
				                  mAuthenticationRequired);
			}
		}

		@Override
		public Action clone() {
			return new Action(
			    getIcon(),
			    title,
			    actionIntent,
			    mExtras == null ? new Bundle() : new Bundle(mExtras),
			    getRemoteInputs(),
			    getAllowGeneratedReplies(),
			    getSemanticAction(),
			    isContextual(),
			    isAuthenticationRequired());
		}

		public interface Extender {
			public Builder extend(Builder builder);
		}

		public static final class WearableExtender implements Extender {
			private static final String EXTRA_WEARABLE_EXTENSIONS = "android.wearable.EXTENSIONS";

			// Keys within EXTRA_WEARABLE_EXTENSIONS for wearable options.
			private static final String KEY_FLAGS = "flags";
			private static final String KEY_IN_PROGRESS_LABEL = "inProgressLabel";
			private static final String KEY_CONFIRM_LABEL = "confirmLabel";
			private static final String KEY_CANCEL_LABEL = "cancelLabel";

			// Flags bitwise-ored to mFlags
			private static final int FLAG_AVAILABLE_OFFLINE = 0x1;
			private static final int FLAG_HINT_LAUNCHES_ACTIVITY = 1 << 1;
			private static final int FLAG_HINT_DISPLAY_INLINE = 1 << 2;

			// Default value for flags integer
			private static final int DEFAULT_FLAGS = FLAG_AVAILABLE_OFFLINE;

			private int mFlags = DEFAULT_FLAGS;

			private CharSequence mInProgressLabel;
			private CharSequence mConfirmLabel;
			private CharSequence mCancelLabel;

			public WearableExtender() {
			}

			public WearableExtender(Action action) {
				Bundle wearableBundle = action.getExtras().getBundle(EXTRA_WEARABLE_EXTENSIONS);
				if (wearableBundle != null) {
					mFlags = wearableBundle.getInt(KEY_FLAGS, DEFAULT_FLAGS);
					mInProgressLabel = wearableBundle.getCharSequence(KEY_IN_PROGRESS_LABEL);
					mConfirmLabel = wearableBundle.getCharSequence(KEY_CONFIRM_LABEL);
					mCancelLabel = wearableBundle.getCharSequence(KEY_CANCEL_LABEL);
				}
			}

			@Override
			public Action.Builder extend(Action.Builder builder) {
				Bundle wearableBundle = new Bundle();

				if (mFlags != DEFAULT_FLAGS) {
					wearableBundle.putInt(KEY_FLAGS, mFlags);
				}
				if (mInProgressLabel != null) {
					wearableBundle.putCharSequence(KEY_IN_PROGRESS_LABEL, mInProgressLabel);
				}
				if (mConfirmLabel != null) {
					wearableBundle.putCharSequence(KEY_CONFIRM_LABEL, mConfirmLabel);
				}
				if (mCancelLabel != null) {
					wearableBundle.putCharSequence(KEY_CANCEL_LABEL, mCancelLabel);
				}

				builder.getExtras().putBundle(EXTRA_WEARABLE_EXTENSIONS, wearableBundle);
				return builder;
			}

			@Override
			public WearableExtender clone() {
				WearableExtender that = new WearableExtender();
				that.mFlags = this.mFlags;
				that.mInProgressLabel = this.mInProgressLabel;
				that.mConfirmLabel = this.mConfirmLabel;
				that.mCancelLabel = this.mCancelLabel;
				return that;
			}

			public WearableExtender setAvailableOffline(boolean availableOffline) {
				setFlag(FLAG_AVAILABLE_OFFLINE, availableOffline);
				return this;
			}

			public boolean isAvailableOffline() {
				return (mFlags & FLAG_AVAILABLE_OFFLINE) != 0;
			}

			private void setFlag(int mask, boolean value) {
				if (value) {
					mFlags |= mask;
				} else {
					mFlags &= ~mask;
				}
			}

			@Deprecated
			public WearableExtender setInProgressLabel(CharSequence label) {
				mInProgressLabel = label;
				return this;
			}

			@Deprecated
			public CharSequence getInProgressLabel() {
				return mInProgressLabel;
			}

			@Deprecated
			public WearableExtender setConfirmLabel(CharSequence label) {
				mConfirmLabel = label;
				return this;
			}

			@Deprecated
			public CharSequence getConfirmLabel() {
				return mConfirmLabel;
			}

			@Deprecated
			public WearableExtender setCancelLabel(CharSequence label) {
				mCancelLabel = label;
				return this;
			}

			@Deprecated
			public CharSequence getCancelLabel() {
				return mCancelLabel;
			}

			public WearableExtender setHintLaunchesActivity(
					boolean hintLaunchesActivity) {
				setFlag(FLAG_HINT_LAUNCHES_ACTIVITY, hintLaunchesActivity);
				return this;
			}

			public boolean getHintLaunchesActivity() {
				return (mFlags & FLAG_HINT_LAUNCHES_ACTIVITY) != 0;
			}

			public WearableExtender setHintDisplayActionInline(
					boolean hintDisplayInline) {
				setFlag(FLAG_HINT_DISPLAY_INLINE, hintDisplayInline);
				return this;
			}

			public boolean getHintDisplayActionInline() {
				return (mFlags & FLAG_HINT_DISPLAY_INLINE) != 0;
			}
		}
	}

	public Action[] actions;

	public Notification publicVersion;

	public Notification() {
		this.when = System.currentTimeMillis();
		this.creationTime = System.currentTimeMillis();
		this.priority = PRIORITY_DEFAULT;
	}

	public Notification(Context context, int icon, CharSequence tickerText, long when,
	                    CharSequence contentTitle, CharSequence contentText, Intent contentIntent) {
		new Builder(context)
		    .setWhen(when)
		    .setSmallIcon(icon)
		    .setTicker(tickerText)
		    .setContentTitle(contentTitle)
		    .setContentText(contentText)
		    .setContentIntent(PendingIntent.getActivity(context, 0, contentIntent, PendingIntent.FLAG_MUTABLE))
		    .buildInto(this);
	}

	@Deprecated
	public Notification(int icon, CharSequence tickerText, long when) {
		this.icon = icon;
		this.tickerText = tickerText;
		this.when = when;
		this.creationTime = System.currentTimeMillis();
	}

	@Override
	public Notification clone() {
		Notification that = new Notification();
		cloneInto(that, true);
		return that;
	}

	public void cloneInto(Notification that, boolean heavy) {
		that.when = this.when;
		that.creationTime = this.creationTime;
		that.mSmallIcon = this.mSmallIcon;
		that.number = this.number;
		that.contentIntent = this.contentIntent;
		that.deleteIntent = this.deleteIntent;
		that.fullScreenIntent = this.fullScreenIntent;
		if (this.tickerText != null) {
			that.tickerText = this.tickerText.toString();
		}
		if (heavy && this.tickerView != null) {
			that.tickerView = this.tickerView.clone();
		}
		if (heavy && this.contentView != null) {
			that.contentView = this.contentView.clone();
		}
		if (heavy && this.mLargeIcon != null) {
			that.mLargeIcon = this.mLargeIcon;
		}
		that.iconLevel = this.iconLevel;
		that.sound = this.sound;
		that.audioStreamType = this.audioStreamType;
		if (this.audioAttributes != null) {
			that.audioAttributes = new AudioAttributes.Builder(this.audioAttributes).build();
		}
		final long[] vibrate = this.vibrate;
		if (vibrate != null) {
			final int N = vibrate.length;
			final long[] vib = that.vibrate = new long[N];
			System.arraycopy(vibrate, 0, vib, 0, N);
		}
		that.ledARGB = this.ledARGB;
		that.ledOnMS = this.ledOnMS;
		that.ledOffMS = this.ledOffMS;
		that.defaults = this.defaults;
		that.flags = this.flags;
		that.priority = this.priority;
		that.category = this.category;
		that.mGroupKey = this.mGroupKey;
		that.mSortKey = this.mSortKey;
		if (this.extras != null) {
			that.extras = new Bundle(this.extras);
		}
		if (this.actions != null) {
			that.actions = new Action[this.actions.length];
			for (int i = 0; i < this.actions.length; i++) {
				if (this.actions[i] != null) {
					that.actions[i] = this.actions[i].clone();
				}
			}
		}
		if (heavy && this.bigContentView != null) {
			that.bigContentView = this.bigContentView.clone();
		}
		if (heavy && this.headsUpContentView != null) {
			that.headsUpContentView = this.headsUpContentView.clone();
		}
		that.visibility = this.visibility;
		if (this.publicVersion != null) {
			that.publicVersion = new Notification();
			this.publicVersion.cloneInto(that.publicVersion, heavy);
		}
		that.color = this.color;
		that.mChannelId = this.mChannelId;
		that.mTimeout = this.mTimeout;
		that.mShortcutId = this.mShortcutId;
		that.mLocusId = this.mLocusId;
		that.mBadgeIcon = this.mBadgeIcon;
		that.mSettingsText = this.mSettingsText;
		that.mGroupAlertBehavior = this.mGroupAlertBehavior;
		that.mFgsDeferBehavior = this.mFgsDeferBehavior;
		that.mBubbleMetadata = this.mBubbleMetadata;
		that.mAllowSystemGeneratedContextualActions = this.mAllowSystemGeneratedContextualActions;
		if (!heavy) {
			that.lightenPayload();
		}
	}

	public final void lightenPayload() {
		tickerView = null;
		contentView = null;
		bigContentView = null;
		headsUpContentView = null;
		mLargeIcon = null;
		if (extras != null && !extras.isEmpty()) {
			final Set<String> keyset = extras.keySet();
			final int N = keyset.size();
			final String[] keys = keyset.toArray(new String[N]);
			for (int i = 0; i < N; i++) {
				final String key = keys[i];
				if ("android.tv.EXTENSIONS".equals(key)) {
					continue;
				}
				final Object obj = extras.get(key);
				if (obj != null && (obj instanceof Parcelable || obj instanceof Parcelable[] || obj instanceof SparseArray || obj instanceof ArrayList)) {
					extras.remove(key);
				}
			}
		}
	}

	public static CharSequence safeCharSequence(CharSequence cs) {
		if (cs == null)
			return cs;
		if (cs.length() > MAX_CHARSEQUENCE_LENGTH) {
			cs = cs.subSequence(0, MAX_CHARSEQUENCE_LENGTH);
		}
		if (cs instanceof Parcelable) {
			Log.e(TAG, "warning: " + cs.getClass().getCanonicalName() + " instance is a custom Parcelable and not allowed in Notification");
			return cs.toString();
		}
		return removeTextSizeSpans(cs);
	}

	private static CharSequence removeTextSizeSpans(CharSequence charSequence) {
		if (charSequence instanceof Spanned) {
			Spanned ss = (Spanned)charSequence;
			Object[] spans = ss.getSpans(0, ss.length(), Object.class);
			SpannableStringBuilder builder = new SpannableStringBuilder(ss.toString());
			for (Object span : spans) {
				Object resultSpan = span;
				if (resultSpan instanceof CharacterStyle) {
					resultSpan = ((CharacterStyle)span).getUnderlying();
				}
				if (resultSpan instanceof TextAppearanceSpan) {
					TextAppearanceSpan originalSpan = (TextAppearanceSpan)resultSpan;
					resultSpan = new TextAppearanceSpan(
					    originalSpan.getFamily(),
					    originalSpan.getTextStyle(),
					    -1,
					    originalSpan.getTextColor(),
					    originalSpan.getLinkTextColor());
				} else if (resultSpan instanceof RelativeSizeSpan || resultSpan instanceof AbsoluteSizeSpan) {
					continue;
				} else {
					resultSpan = span;
				}
				builder.setSpan(resultSpan, ss.getSpanStart(span), ss.getSpanEnd(span), ss.getSpanFlags(span));
			}
			return builder;
		}
		return charSequence;
	}

	@Deprecated
	public void setLatestEventInfo(Context context, CharSequence contentTitle, CharSequence contentText, PendingIntent contentIntent) {
		if (context.getApplicationInfo().targetSdkVersion > Build.VERSION_CODES.LOLLIPOP_MR1) {
			Log.e(TAG, "setLatestEventInfo() is deprecated and you should feel deprecated.", new Throwable());
		}
		if (context.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.N) {
			extras.putBoolean(EXTRA_SHOW_WHEN, true);
		}
		final Notification.Builder builder = new Notification.Builder(context, this);
		if (contentTitle != null) {
			builder.setContentTitle(contentTitle);
		}
		if (contentText != null) {
			builder.setContentText(contentText);
		}
		builder.setContentIntent(contentIntent);
		builder.build();
	}

	private static <T extends Parcelable> T[] getParcelableArrayFromBundle(Bundle bundle, String key, Class<T> itemClass) {
		final Parcelable[] array = bundle.getParcelableArray(key);
		final Class<?> arrayClass = Array.newInstance(itemClass, 0).getClass();
		if (arrayClass.isInstance(array) || array == null) {
			return (T[])array;
		}
		final T[] typedArray = (T[])Array.newInstance(itemClass, array.length);
		for (int i = 0; i < array.length; i++) {
			typedArray[i] = (T)array[i];
		}
		bundle.putParcelableArray(key, typedArray);
		return typedArray;
	}

	public static void addFieldsFromContext(Context context, Notification notification) {
		addFieldsFromContext(context.getApplicationInfo(), notification);
	}

	public static void addFieldsFromContext(ApplicationInfo ai, Notification notification) {
		notification.extras.putParcelable(EXTRA_BUILDER_APPLICATION_INFO, ai);
	}

	@Override
	public String toString() {
		StringBuilder sb = new StringBuilder();
		sb.append("Notification(channel=");
		sb.append(getChannelId());
		sb.append(" shortcut=");
		sb.append(getShortcutId());
		sb.append(" contentView=");
		if (contentView != null) {
			sb.append(contentView.getPackage());
			sb.append("/0x");
			sb.append(Integer.toHexString(contentView.getLayoutId()));
		} else {
			sb.append("null");
		}
		sb.append(" vibrate=");
		if ((this.defaults & DEFAULT_VIBRATE) != 0) {
			sb.append("default");
		} else if (this.vibrate != null) {
			int N = this.vibrate.length - 1;
			sb.append("[");
			for (int i = 0; i < N; i++) {
				sb.append(this.vibrate[i]);
				sb.append(',');
			}
			if (N != -1) {
				sb.append(this.vibrate[N]);
			}
			sb.append("]");
		} else {
			sb.append("null");
		}
		sb.append(" sound=");
		if ((this.defaults & DEFAULT_SOUND) != 0) {
			sb.append("default");
		} else if (this.sound != null) {
			sb.append(this.sound.toString());
		} else {
			sb.append("null");
		}
		if (this.tickerText != null) {
			sb.append(" tick");
		}
		sb.append(" defaults=0x");
		sb.append(Integer.toHexString(this.defaults));
		sb.append(" flags=0x");
		sb.append(Integer.toHexString(this.flags));
		sb.append(String.format(" color=0x%08x", this.color));
		if (this.category != null) {
			sb.append(" category=");
			sb.append(this.category);
		}
		if (this.mGroupKey != null) {
			sb.append(" groupKey=");
			sb.append(this.mGroupKey);
		}
		if (this.mSortKey != null) {
			sb.append(" sortKey=");
			sb.append(this.mSortKey);
		}
		if (actions != null) {
			sb.append(" actions=");
			sb.append(actions.length);
		}
		sb.append(" vis=");
		sb.append(visibilityToString(this.visibility));
		if (this.publicVersion != null) {
			sb.append(" publicVersion=");
			sb.append(publicVersion.toString());
		}
		if (this.mLocusId != null) {
			sb.append(" locusId=");
			sb.append(this.mLocusId);
		}
		sb.append(")");
		return sb.toString();
	}

	public static String visibilityToString(int vis) {
		switch (vis) {
			case VISIBILITY_PRIVATE:
				return "PRIVATE";
			case VISIBILITY_PUBLIC:
				return "PUBLIC";
			case VISIBILITY_SECRET:
				return "SECRET";
			default:
				return "UNKNOWN(" + String.valueOf(vis) + ")";
		}
	}

	public static String priorityToString(int pri) {
		switch (pri) {
			case PRIORITY_MIN:
				return "MIN";
			case PRIORITY_LOW:
				return "LOW";
			case PRIORITY_DEFAULT:
				return "DEFAULT";
			case PRIORITY_HIGH:
				return "HIGH";
			case PRIORITY_MAX:
				return "MAX";
			default:
				return "UNKNOWN(" + String.valueOf(pri) + ")";
		}
	}

	public boolean hasCompletedProgress() {
		if (!extras.containsKey(EXTRA_PROGRESS) || !extras.containsKey(EXTRA_PROGRESS_MAX)) {
			return false;
		}
		if (extras.getInt(EXTRA_PROGRESS_MAX) == 0) {
			return false;
		}
		return extras.getInt(EXTRA_PROGRESS) == extras.getInt(EXTRA_PROGRESS_MAX);
	}

	@Deprecated
	public String getChannel() {
		return mChannelId;
	}

	public String getChannelId() {
		return mChannelId;
	}

	@Deprecated
	public long getTimeout() {
		return mTimeout;
	}

	public long getTimeoutAfter() {
		return mTimeout;
	}

	public int getBadgeIconType() {
		return mBadgeIcon;
	}

	public String getShortcutId() {
		return mShortcutId;
	}

	public LocusId getLocusId() {
		return mLocusId;
	}

	public CharSequence getSettingsText() {
		return mSettingsText;
	}

	public int getGroupAlertBehavior() {
		return mGroupAlertBehavior;
	}

	public BubbleMetadata getBubbleMetadata() {
		return mBubbleMetadata;
	}

	public void setBubbleMetadata(BubbleMetadata data) {
		mBubbleMetadata = data;
	}

	public boolean getAllowSystemGeneratedContextualActions() {
		return mAllowSystemGeneratedContextualActions;
	}

	public Icon getSmallIcon() {
		return mSmallIcon;
	}

	public void setSmallIcon(Icon icon) {
		mSmallIcon = icon;
	}

	public Icon getLargeIcon() {
		return mLargeIcon;
	}

	public boolean isGroupSummary() {
		return mGroupKey != null && (flags & FLAG_GROUP_SUMMARY) != 0;
	}

	public boolean isGroupChild() {
		return mGroupKey != null && (flags & FLAG_GROUP_SUMMARY) == 0;
	}

	public boolean suppressAlertingDueToGrouping() {
		if (isGroupSummary() && getGroupAlertBehavior() == Notification.GROUP_ALERT_CHILDREN) {
			return true;
		} else if (isGroupChild() && getGroupAlertBehavior() == Notification.GROUP_ALERT_SUMMARY) {
			return true;
		}
		return false;
	}

	public Pair<RemoteInput, Action> findRemoteInputActionPair(boolean requiresFreeform) {
		if (actions == null) {
			return null;
		}
		for (Notification.Action action : actions) {
			if (action.getRemoteInputs() == null) {
				continue;
			}
			RemoteInput resultRemoteInput = null;
			for (RemoteInput remoteInput : action.getRemoteInputs()) {
				if (remoteInput.getAllowFreeFormInput() || !requiresFreeform) {
					resultRemoteInput = remoteInput;
				}
			}
			if (resultRemoteInput != null) {
				return Pair.create(resultRemoteInput, action);
			}
		}
		return null;
	}

	public List<Notification.Action> getContextualActions() {
		if (actions == null)
			return Collections.emptyList();
		List<Notification.Action> contextualActions = new ArrayList<>();
		for (Notification.Action action : actions) {
			if (action.isContextual()) {
				contextualActions.add(action);
			}
		}
		return contextualActions;
	}

	public static class Builder {
		private Context mContext;
		private Notification mN;
		private Bundle mUserExtras = new Bundle();
		private Style mStyle;
		private ArrayList<Action> mActions = new ArrayList<>(MAX_ACTION_BUTTONS);
		private ArrayList<Person> mPersonList = new ArrayList<>();

		public Builder(Context context, String channelId) {
			this(context, (Notification)null);
			mN.mChannelId = channelId;
		}

		@Deprecated
		public Builder(Context context) {
			this(context, (Notification)null);
		}

		public Builder(Context context, Notification toAdopt) {
			mContext = context;
			if (toAdopt == null) {
				mN = new Notification();
				if (context.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.N) {
					mN.extras.putBoolean(EXTRA_SHOW_WHEN, true);
				}
				mN.priority = PRIORITY_DEFAULT;
				mN.visibility = VISIBILITY_PRIVATE;
			} else {
				mN = toAdopt;
				if (mN.actions != null) {
					Collections.addAll(mActions, mN.actions);
				}
				if (mN.extras.containsKey(EXTRA_PEOPLE_LIST)) {
					ArrayList<Person> people = mN.extras.getParcelableArrayList(EXTRA_PEOPLE_LIST);
					mPersonList.addAll(people);
				}
				if (mN.getSmallIcon() == null && mN.icon != 0) {
					setSmallIcon(mN.icon);
				}
				if (mN.getLargeIcon() == null && mN.largeIcon != null) {
					setLargeIcon(mN.largeIcon);
				}
				String templateClass = mN.extras.getString(EXTRA_TEMPLATE);
				if (!TextUtils.isEmpty(templateClass)) {
					final Class<? extends Style> styleClass = getNotificationStyleClass(templateClass);
					if (styleClass == null) {
						Log.d(TAG, "Unknown style class: " + templateClass);
					} else {
						try {
							final Constructor<? extends Style> ctor = styleClass.getDeclaredConstructor();
							ctor.setAccessible(true);
							final Style style = ctor.newInstance();
							style.restoreFromExtras(mN.extras);
							if (style != null) {
								setStyle(style);
							}
						} catch (Throwable t) {
							Log.e(TAG, "Could not create Style", t);
						}
					}
				}
			}
		}

		public Builder setShortcutId(String shortcutId) {
			mN.mShortcutId = shortcutId;
			return this;
		}

		public Builder setLocusId(LocusId locusId) {
			mN.mLocusId = locusId;
			return this;
		}

		public Builder setBadgeIconType(int icon) {
			mN.mBadgeIcon = icon;
			return this;
		}

		public Builder setGroupAlertBehavior(int groupAlertBehavior) {
			mN.mGroupAlertBehavior = groupAlertBehavior;
			return this;
		}

		public Builder setBubbleMetadata(BubbleMetadata data) {
			mN.mBubbleMetadata = data;
			return this;
		}

		@Deprecated
		public Builder setChannel(String channelId) {
			mN.mChannelId = channelId;
			return this;
		}

		public Builder setChannelId(String channelId) {
			mN.mChannelId = channelId;
			return this;
		}

		@Deprecated
		public Builder setTimeout(long durationMs) {
			mN.mTimeout = durationMs;
			return this;
		}

		public Builder setTimeoutAfter(long durationMs) {
			mN.mTimeout = durationMs;
			return this;
		}

		public Builder setWhen(long when) {
			mN.when = when;
			return this;
		}

		public Builder setShowWhen(boolean show) {
			mN.extras.putBoolean(EXTRA_SHOW_WHEN, show);
			return this;
		}

		public Builder setUsesChronometer(boolean b) {
			mN.extras.putBoolean(EXTRA_SHOW_CHRONOMETER, b);
			return this;
		}

		public Builder setChronometerCountDown(boolean countDown) {
			mN.extras.putBoolean(EXTRA_CHRONOMETER_COUNT_DOWN, countDown);
			return this;
		}

		public Builder setSmallIcon(int icon) {
			return setSmallIcon(icon != 0 ? Icon.createWithResource(mContext, icon) : null);
		}

		public Builder setSmallIcon(int icon, int level) {
			mN.iconLevel = level;
			return setSmallIcon(icon);
		}

		public Builder setSmallIcon(Icon icon) {
			mN.setSmallIcon(icon);
			if (icon != null && icon.getType() == Icon.TYPE_RESOURCE) {
				mN.icon = icon.getResId();
			}
			return this;
		}

		public Builder setContentTitle(CharSequence title) {
			mN.extras.putCharSequence(EXTRA_TITLE, safeCharSequence(title));
			return this;
		}

		public Builder setContentText(CharSequence text) {
			mN.extras.putCharSequence(EXTRA_TEXT, safeCharSequence(text));
			return this;
		}

		public Builder setSubText(CharSequence text) {
			mN.extras.putCharSequence(EXTRA_SUB_TEXT, safeCharSequence(text));
			return this;
		}

		public Builder setSettingsText(CharSequence text) {
			mN.mSettingsText = safeCharSequence(text);
			return this;
		}

		public Builder setRemoteInputHistory(CharSequence[] text) {
			if (text == null) {
				mN.extras.putCharSequenceArray(EXTRA_REMOTE_INPUT_HISTORY, null);
			} else {
				final int itemCount = Math.min(MAX_REPLY_HISTORY, text.length);
				CharSequence[] safe = new CharSequence[itemCount];
				RemoteInputHistoryItem[] items = new RemoteInputHistoryItem[itemCount];
				for (int i = 0; i < itemCount; i++) {
					safe[i] = safeCharSequence(text[i]);
					items[i] = new RemoteInputHistoryItem(text[i]);
				}
				mN.extras.putCharSequenceArray(EXTRA_REMOTE_INPUT_HISTORY, safe);
				mN.extras.putParcelableArray(EXTRA_REMOTE_INPUT_HISTORY_ITEMS, items);
			}
			return this;
		}

		public Builder setRemoteInputHistory(RemoteInputHistoryItem[] items) {
			if (items == null) {
				mN.extras.putParcelableArray(EXTRA_REMOTE_INPUT_HISTORY_ITEMS, null);
			} else {
				final int itemCount = Math.min(MAX_REPLY_HISTORY, items.length);
				RemoteInputHistoryItem[] history = new RemoteInputHistoryItem[itemCount];
				for (int i = 0; i < itemCount; i++) {
					history[i] = items[i];
				}
				mN.extras.putParcelableArray(EXTRA_REMOTE_INPUT_HISTORY_ITEMS, history);
			}
			return this;
		}

		public Builder setShowRemoteInputSpinner(boolean showSpinner) {
			mN.extras.putBoolean(EXTRA_SHOW_REMOTE_INPUT_SPINNER, showSpinner);
			return this;
		}

		public Builder setHideSmartReplies(boolean hideSmartReplies) {
			mN.extras.putBoolean(EXTRA_HIDE_SMART_REPLIES, hideSmartReplies);
			return this;
		}

		public Builder setNumber(int number) {
			mN.number = number;
			return this;
		}

		@Deprecated
		public Builder setContentInfo(CharSequence info) {
			mN.extras.putCharSequence(EXTRA_INFO_TEXT, safeCharSequence(info));
			return this;
		}

		public Builder setProgress(int max, int progress, boolean indeterminate) {
			mN.extras.putInt(EXTRA_PROGRESS, progress);
			mN.extras.putInt(EXTRA_PROGRESS_MAX, max);
			mN.extras.putBoolean(EXTRA_PROGRESS_INDETERMINATE, indeterminate);
			return this;
		}

		@Deprecated
		public Builder setContent(RemoteViews views) {
			return setCustomContentView(views);
		}

		public Builder setCustomContentView(RemoteViews contentView) {
			mN.contentView = contentView;
			return this;
		}

		public Builder setCustomBigContentView(RemoteViews contentView) {
			mN.bigContentView = contentView;
			return this;
		}

		public Builder setCustomHeadsUpContentView(RemoteViews contentView) {
			mN.headsUpContentView = contentView;
			return this;
		}

		public Builder setContentIntent(PendingIntent intent) {
			mN.contentIntent = intent;
			return this;
		}

		public Builder setDeleteIntent(PendingIntent intent) {
			mN.deleteIntent = intent;
			return this;
		}

		public Builder setFullScreenIntent(PendingIntent intent, boolean highPriority) {
			mN.fullScreenIntent = intent;
			setFlag(FLAG_HIGH_PRIORITY, highPriority);
			return this;
		}

		public Builder setTicker(CharSequence tickerText) {
			mN.tickerText = safeCharSequence(tickerText);
			return this;
		}

		@Deprecated
		public Builder setTicker(CharSequence tickerText, RemoteViews views) {
			setTicker(tickerText);
			return this;
		}

		public Builder setLargeIcon(Bitmap b) {
			return setLargeIcon(b != null ? Icon.createWithBitmap(b) : null);
		}

		public Builder setLargeIcon(Icon icon) {
			mN.mLargeIcon = icon;
			mN.extras.putParcelable(EXTRA_LARGE_ICON, icon);
			return this;
		}

		@Deprecated
		public Builder setSound(Uri sound) {
			mN.sound = sound;
			mN.audioAttributes = AUDIO_ATTRIBUTES_DEFAULT;
			return this;
		}

		@Deprecated
		public Builder setSound(Uri sound, int streamType) {
			mN.sound = sound;
			mN.audioStreamType = streamType;
			return this;
		}

		@Deprecated
		public Builder setSound(Uri sound, AudioAttributes audioAttributes) {
			mN.sound = sound;
			mN.audioAttributes = audioAttributes;
			return this;
		}

		@Deprecated
		public Builder setVibrate(long[] pattern) {
			mN.vibrate = pattern;
			return this;
		}

		@Deprecated
		public Builder setLights(int argb, int onMs, int offMs) {
			mN.ledARGB = argb;
			mN.ledOnMS = onMs;
			mN.ledOffMS = offMs;
			if (onMs != 0 || offMs != 0) {
				mN.flags |= FLAG_SHOW_LIGHTS;
			}
			return this;
		}

		public Builder setOngoing(boolean ongoing) {
			setFlag(FLAG_ONGOING_EVENT, ongoing);
			return this;
		}

		public Builder setColorized(boolean colorize) {
			mN.extras.putBoolean(EXTRA_COLORIZED, colorize);
			return this;
		}

		public Builder setOnlyAlertOnce(boolean onlyAlertOnce) {
			setFlag(FLAG_ONLY_ALERT_ONCE, onlyAlertOnce);
			return this;
		}

		public Builder setForegroundServiceBehavior(int behavior) {
			mN.mFgsDeferBehavior = behavior;
			return this;
		}

		public Builder setAutoCancel(boolean autoCancel) {
			setFlag(FLAG_AUTO_CANCEL, autoCancel);
			return this;
		}

		public Builder setLocalOnly(boolean localOnly) {
			setFlag(FLAG_LOCAL_ONLY, localOnly);
			return this;
		}

		@Deprecated
		public Builder setDefaults(int defaults) {
			mN.defaults = defaults;
			return this;
		}

		@Deprecated
		public Builder setPriority(int pri) {
			mN.priority = pri;
			return this;
		}

		public Builder setCategory(String category) {
			mN.category = category;
			return this;
		}

		public Builder addPerson(String uri) {
			addPerson(new Person.Builder().setUri(uri).build());
			return this;
		}

		public Builder addPerson(Person person) {
			mPersonList.add(person);
			return this;
		}

		public Builder setGroup(String groupKey) {
			mN.mGroupKey = groupKey;
			return this;
		}

		public Builder setGroupSummary(boolean isGroupSummary) {
			setFlag(FLAG_GROUP_SUMMARY, isGroupSummary);
			return this;
		}

		public Builder setSortKey(String sortKey) {
			mN.mSortKey = sortKey;
			return this;
		}

		public Builder addExtras(Bundle extras) {
			if (extras != null) {
				mUserExtras.putAll(extras);
			}
			return this;
		}

		public Builder setExtras(Bundle extras) {
			if (extras != null) {
				mUserExtras = extras;
			}
			return this;
		}

		public Bundle getExtras() {
			return mUserExtras;
		}

		private Bundle getAllExtras() {
			final Bundle saveExtras = (Bundle)mUserExtras.clone();
			saveExtras.putAll(mN.extras);
			return saveExtras;
		}

		@Deprecated
		public Builder addAction(int icon, CharSequence title, PendingIntent intent) {
			mActions.add(new Action(icon, safeCharSequence(title), intent));
			return this;
		}

		public Builder addAction(Action action) {
			if (action != null) {
				mActions.add(action);
			}
			return this;
		}

		public Builder setActions(Action... actions) {
			mActions.clear();
			for (int i = 0; i < actions.length; i++) {
				if (actions[i] != null) {
					mActions.add(actions[i]);
				}
			}
			return this;
		}

		public Builder setStyle(Style style) {
			if (mStyle != style) {
				mStyle = style;
				if (mStyle != null) {
					mStyle.setBuilder(this);
					mN.extras.putString(EXTRA_TEMPLATE, style.getClass().getName());
				} else {
					mN.extras.remove(EXTRA_TEMPLATE);
				}
			}
			return this;
		}

		public Style getStyle() {
			return mStyle;
		}

		public Builder setVisibility(int visibility) {
			mN.visibility = visibility;
			return this;
		}

		public Builder setPublicVersion(Notification n) {
			if (n != null) {
				mN.publicVersion = new Notification();
				n.cloneInto(mN.publicVersion, true);
			} else {
				mN.publicVersion = null;
			}
			return this;
		}

		public Builder extend(Extender extender) {
			extender.extend(this);
			return this;
		}

		public Builder setFlag(int mask, boolean value) {
			if (value) {
				mN.flags |= mask;
			} else {
				mN.flags &= ~mask;
			}
			return this;
		}

		public Builder setColor(int argb) {
			mN.color = argb;
			sanitizeColor();
			return this;
		}

		private void sanitizeColor() {
			if (mN.color != COLOR_DEFAULT) {
				mN.color |= 0xFF000000;
			}
		}

		public Notification buildUnstyled() {
			if (mActions.size() > 0) {
				mN.actions = new Action[mActions.size()];
				mActions.toArray(mN.actions);
			}
			if (!mPersonList.isEmpty()) {
				mN.extras.putParcelableArrayList(EXTRA_PEOPLE_LIST, mPersonList);
			}
			if (mN.bigContentView != null || mN.contentView != null || mN.headsUpContentView != null) {
				mN.extras.putBoolean(EXTRA_CONTAINS_CUSTOM_VIEW, true);
			}
			return mN;
		}

		/** Gives a copy: on Android the binder copies the notification, so a later change of the app has no effect. */
		public static Notification maybeCloneStrippedForDelivery(Notification n) {
			return n.clone();
		}

		public static Notification.Builder recoverBuilder(Context context, Notification n) {
			ApplicationInfo applicationInfo = n.extras.getParcelable(EXTRA_BUILDER_APPLICATION_INFO);
			Context builderContext;
			if (applicationInfo != null) {
				try {
					builderContext = context.createApplicationContext(applicationInfo, Context.CONTEXT_RESTRICTED);
				} catch (NameNotFoundException e) {
					Log.e(TAG, "ApplicationInfo " + applicationInfo + " not found");
					builderContext = context;
				}
			} else {
				builderContext = context;
			}
			return new Builder(builderContext, n);
		}

		public Builder setAllowSystemGeneratedContextualActions(boolean allowed) {
			mN.mAllowSystemGeneratedContextualActions = allowed;
			return this;
		}

		@Deprecated
		public Notification getNotification() {
			return build();
		}

		public Notification build() {
			if (mN.mShortcutId != null && mN.mBubbleMetadata != null && mN.mBubbleMetadata.getShortcutId() != null && !mN.mShortcutId.equals(mN.mBubbleMetadata.getShortcutId())) {
				throw new IllegalArgumentException("Notification and BubbleMetadata shortcut id's don't match,"
				                                   + " notification: " + mN.mShortcutId
				                                   + " vs bubble: " + mN.mBubbleMetadata.getShortcutId());
			}
			if (mUserExtras != null) {
				mN.extras = getAllExtras();
			}
			mN.creationTime = System.currentTimeMillis();
			Notification.addFieldsFromContext(mContext, mN);
			buildUnstyled();
			if (mStyle != null) {
				mStyle.reduceImageSizes(mContext);
				mStyle.purgeResources();
				mStyle.validate(mContext);
				mStyle.buildStyled(mN);
			}
			mN.reduceImageSizes(mContext);
			if ((mN.defaults & DEFAULT_LIGHTS) != 0) {
				mN.flags |= FLAG_SHOW_LIGHTS;
			}
			return mN;
		}

		public Notification buildInto(Notification n) {
			build().cloneInto(n, true);
			return n;
		}
	}

	void reduceImageSizes(Context context) {
		if (extras.getBoolean(EXTRA_REDUCED_IMAGES)) {
			return;
		}
		boolean isLowRam = ActivityManager.isLowRamDeviceStatic();
		if (mLargeIcon != null || largeIcon != null) {
			Resources resources = context.getResources();
			int maxSize = resources.getDimensionPixelSize(isLowRam
			                                                  ? R.dimen.notification_right_icon_size_low_ram
			                                                  : R.dimen.notification_right_icon_size);
			if (mLargeIcon != null) {
				mLargeIcon.scaleDownIfNecessary(maxSize, maxSize);
			}
			if (largeIcon != null) {
				largeIcon = Icon.scaleDownIfNecessary(largeIcon, maxSize, maxSize);
			}
		}
		extras.putBoolean(EXTRA_REDUCED_IMAGES, true);
	}

	public boolean isForegroundService() {
		return (flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;
	}

	public boolean shouldShowForegroundImmediately() {
		if (mFgsDeferBehavior == FOREGROUND_SERVICE_IMMEDIATE) {
			return true;
		}
		if (mFgsDeferBehavior == FOREGROUND_SERVICE_DEFERRED) {
			return false;
		}
		if (isMediaNotification() || hasMediaSession() || CATEGORY_CALL.equals(category) || CATEGORY_NAVIGATION.equals(category) || (actions != null && actions.length > 0)) {
			return true;
		}
		return false;
	}

	public boolean isForegroundDisplayForceDeferred() {
		return FOREGROUND_SERVICE_DEFERRED == mFgsDeferBehavior;
	}

	public boolean hasMediaSession() {
		return extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) != null;
	}

	public Class<? extends Notification.Style> getNotificationStyle() {
		String templateClass = extras.getString(Notification.EXTRA_TEMPLATE);
		if (!TextUtils.isEmpty(templateClass)) {
			return Notification.getNotificationStyleClass(templateClass);
		}
		return null;
	}

	public boolean isStyle(Class<? extends Style> styleClass) {
		String templateClass = extras.getString(Notification.EXTRA_TEMPLATE);
		return Objects.equals(templateClass, styleClass.getName());
	}

	public boolean isColorized() {
		return extras.getBoolean(EXTRA_COLORIZED) && (hasColorizedPermission() || isForegroundService());
	}

	private boolean hasColorizedPermission() {
		return (flags & Notification.FLAG_CAN_COLORIZE) != 0;
	}

	public boolean isMediaNotification() {
		Class<? extends Style> style = getNotificationStyle();
		if (MediaStyle.class.equals(style)) {
			return true;
		} else if (DecoratedMediaCustomViewStyle.class.equals(style)) {
			return true;
		}
		return false;
	}

	public boolean isBubbleNotification() {
		return (flags & Notification.FLAG_BUBBLE) != 0;
	}

	private boolean hasLargeIcon() {
		return mLargeIcon != null || largeIcon != null;
	}

	public boolean showsTime() {
		return when != 0 && extras.getBoolean(EXTRA_SHOW_WHEN);
	}

	public boolean showsChronometer() {
		return when != 0 && extras.getBoolean(EXTRA_SHOW_CHRONOMETER);
	}

	public static Class<? extends Style> getNotificationStyleClass(String templateClass) {
		for (Class<? extends Style> innerClass : PLATFORM_STYLE_CLASSES) {
			if (templateClass.equals(innerClass.getName())) {
				return innerClass;
			}
		}
		return null;
	}

	public static abstract class Style {
		private CharSequence mBigContentTitle;
		protected CharSequence mSummaryText = null;
		protected boolean mSummaryTextSet = false;
		protected Builder mBuilder;

		protected void internalSetBigContentTitle(CharSequence title) {
			mBigContentTitle = title;
		}

		protected void internalSetSummaryText(CharSequence cs) {
			mSummaryText = cs;
			mSummaryTextSet = true;
		}

		public void setBuilder(Builder builder) {
			if (mBuilder != builder) {
				mBuilder = builder;
				if (mBuilder != null) {
					mBuilder.setStyle(this);
				}
			}
		}

		protected void checkBuilder() {
			if (mBuilder == null) {
				throw new IllegalArgumentException("Style requires a valid Builder object");
			}
		}

		public void addExtras(Bundle extras) {
			if (mSummaryTextSet) {
				extras.putCharSequence(EXTRA_SUMMARY_TEXT, mSummaryText);
			}
			if (mBigContentTitle != null) {
				extras.putCharSequence(EXTRA_TITLE_BIG, mBigContentTitle);
			}
			extras.putString(EXTRA_TEMPLATE, this.getClass().getName());
		}

		protected void restoreFromExtras(Bundle extras) {
			if (extras.containsKey(EXTRA_SUMMARY_TEXT)) {
				mSummaryText = extras.getCharSequence(EXTRA_SUMMARY_TEXT);
				mSummaryTextSet = true;
			}
			if (extras.containsKey(EXTRA_TITLE_BIG)) {
				mBigContentTitle = extras.getCharSequence(EXTRA_TITLE_BIG);
			}
		}

		public Notification buildStyled(Notification wip) {
			addExtras(wip.extras);
			return wip;
		}

		public void purgeResources() {}

		public Notification build() {
			checkBuilder();
			return mBuilder.build();
		}

		public boolean hasSummaryInHeader() {
			return true;
		}

		public boolean displayCustomViewInline() {
			return false;
		}

		public void reduceImageSizes(Context context) {
		}

		public void validate(Context context) {
		}

		public abstract boolean areNotificationsVisiblyDifferent(Style other);

		public CharSequence getHeadsUpStatusBarText() {
			return null;
		}
	}

	public static class BigPictureStyle extends Style {
		private Icon mPictureIcon;
		private Icon mBigLargeIcon;
		private boolean mBigLargeIconSet = false;
		private CharSequence mPictureContentDescription;
		private boolean mShowBigPictureWhenCollapsed;

		public BigPictureStyle() {
		}

		@Deprecated
		public BigPictureStyle(Builder builder) {
			setBuilder(builder);
		}

		public BigPictureStyle setBigContentTitle(CharSequence title) {
			internalSetBigContentTitle(safeCharSequence(title));
			return this;
		}

		public BigPictureStyle setSummaryText(CharSequence cs) {
			internalSetSummaryText(safeCharSequence(cs));
			return this;
		}

		public BigPictureStyle setContentDescription(CharSequence contentDescription) {
			mPictureContentDescription = contentDescription;
			return this;
		}

		public Icon getBigPicture() {
			if (mPictureIcon != null) {
				return mPictureIcon;
			}
			return null;
		}

		public BigPictureStyle bigPicture(Bitmap b) {
			mPictureIcon = b == null ? null : Icon.createWithBitmap(b);
			return this;
		}

		public BigPictureStyle bigPicture(Icon icon) {
			mPictureIcon = icon;
			return this;
		}

		public BigPictureStyle showBigPictureWhenCollapsed(boolean show) {
			mShowBigPictureWhenCollapsed = show;
			return this;
		}

		public BigPictureStyle bigLargeIcon(Bitmap b) {
			return bigLargeIcon(b != null ? Icon.createWithBitmap(b) : null);
		}

		public BigPictureStyle bigLargeIcon(Icon icon) {
			mBigLargeIconSet = true;
			mBigLargeIcon = icon;
			return this;
		}

		public static final int MIN_ASHMEM_BITMAP_SIZE = 128 * (1 << 10);

		@Override
		public void reduceImageSizes(Context context) {
			super.reduceImageSizes(context);
			Resources resources = context.getResources();
			boolean isLowRam = ActivityManager.isLowRamDeviceStatic();
			if (mPictureIcon != null) {
				int maxPictureWidth = resources.getDimensionPixelSize(isLowRam
				                                                          ? R.dimen.notification_big_picture_max_height_low_ram
				                                                          : R.dimen.notification_big_picture_max_height);
				int maxPictureHeight = resources.getDimensionPixelSize(isLowRam
				                                                           ? R.dimen.notification_big_picture_max_width_low_ram
				                                                           : R.dimen.notification_big_picture_max_width);
				mPictureIcon.scaleDownIfNecessary(maxPictureWidth, maxPictureHeight);
			}
			if (mBigLargeIcon != null) {
				int rightIconSize = resources.getDimensionPixelSize(isLowRam
				                                                        ? R.dimen.notification_right_icon_size_low_ram
				                                                        : R.dimen.notification_right_icon_size);
				mBigLargeIcon.scaleDownIfNecessary(rightIconSize, rightIconSize);
			}
		}

		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			if (mBigLargeIconSet) {
				extras.putParcelable(EXTRA_LARGE_ICON_BIG, mBigLargeIcon);
			}
			if (mPictureContentDescription != null) {
				extras.putCharSequence(EXTRA_PICTURE_CONTENT_DESCRIPTION, mPictureContentDescription);
			}
			extras.putBoolean(EXTRA_SHOW_BIG_PICTURE_WHEN_COLLAPSED, mShowBigPictureWhenCollapsed);
			if (mPictureIcon != null && mPictureIcon.getType() == Icon.TYPE_BITMAP) {
				extras.putParcelable(EXTRA_PICTURE, mPictureIcon.getBitmap());
				extras.putParcelable(EXTRA_PICTURE_ICON, null);
			} else {
				extras.putParcelable(EXTRA_PICTURE, null);
				extras.putParcelable(EXTRA_PICTURE_ICON, mPictureIcon);
			}
		}

		@Override
		protected void restoreFromExtras(Bundle extras) {
			super.restoreFromExtras(extras);
			if (extras.containsKey(EXTRA_LARGE_ICON_BIG)) {
				mBigLargeIconSet = true;
				mBigLargeIcon = extras.getParcelable(EXTRA_LARGE_ICON_BIG);
			}
			if (extras.containsKey(EXTRA_PICTURE_CONTENT_DESCRIPTION)) {
				mPictureContentDescription = extras.getCharSequence(EXTRA_PICTURE_CONTENT_DESCRIPTION);
			}
			mShowBigPictureWhenCollapsed = extras.getBoolean(EXTRA_SHOW_BIG_PICTURE_WHEN_COLLAPSED);
			mPictureIcon = getPictureIcon(extras);
		}

		public static Icon getPictureIcon(Bundle extras) {
			if (extras == null)
				return null;
			Bitmap bitmapPicture = extras.getParcelable(EXTRA_PICTURE);
			if (bitmapPicture != null) {
				return Icon.createWithBitmap(bitmapPicture);
			} else {
				return extras.getParcelable(EXTRA_PICTURE_ICON);
			}
		}

		@Override
		public boolean hasSummaryInHeader() {
			return false;
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			BigPictureStyle otherS = (BigPictureStyle)other;
			return areIconsObviouslyDifferent(getBigPicture(), otherS.getBigPicture());
		}

		private static boolean areIconsObviouslyDifferent(Icon a, Icon b) {
			if (a == b) {
				return false;
			}
			if (a == null || b == null) {
				return true;
			}
			final int aType = a.getType();
			if (aType != b.getType()) {
				return true;
			}
			if (aType == Icon.TYPE_BITMAP || aType == Icon.TYPE_ADAPTIVE_BITMAP) {
				final Bitmap aBitmap = a.getBitmap();
				final Bitmap bBitmap = b.getBitmap();
				return aBitmap.getWidth() != bBitmap.getWidth() || aBitmap.getHeight() != bBitmap.getHeight() || aBitmap.getConfig() != bBitmap.getConfig() || aBitmap.getGenerationId() != bBitmap.getGenerationId();
			}
			return true;
		}
	}

	public static class MessagingStyle extends Style {
		public static final int MAXIMUM_RETAINED_MESSAGES = 25;
		public static final int CONVERSATION_TYPE_LEGACY = 0;
		public static final int CONVERSATION_TYPE_NORMAL = 1;
		public static final int CONVERSATION_TYPE_IMPORTANT = 2;

		private Person mUser;
		private CharSequence mConversationTitle;
		private Icon mShortcutIcon;
		private final List<Message> mMessages = new ArrayList<>();
		private final List<Message> mHistoricMessages = new ArrayList<>();
		private boolean mIsGroupConversation;
		private int mConversationType = CONVERSATION_TYPE_LEGACY;
		private int mUnreadMessageCount;

		MessagingStyle() {
		}

		public MessagingStyle(CharSequence userDisplayName) {
			this(new Person.Builder().setName(userDisplayName).build());
		}

		public MessagingStyle(Person user) {
			mUser = user;
		}

		@Override
		public void validate(Context context) {
			super.validate(context);
			if (context.getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.P && (mUser == null || mUser.getName() == null)) {
				throw new RuntimeException("User must be valid and have a name.");
			}
		}

		public Person getUser() {
			return mUser;
		}

		public CharSequence getUserDisplayName() {
			return mUser.getName();
		}

		public MessagingStyle setConversationTitle(CharSequence conversationTitle) {
			mConversationTitle = conversationTitle;
			return this;
		}

		public CharSequence getConversationTitle() {
			return mConversationTitle;
		}

		public MessagingStyle setShortcutIcon(Icon conversationIcon) {
			mShortcutIcon = conversationIcon;
			return this;
		}

		public Icon getShortcutIcon() {
			return mShortcutIcon;
		}

		public MessagingStyle setConversationType(int conversationType) {
			mConversationType = conversationType;
			return this;
		}

		public int getConversationType() {
			return mConversationType;
		}

		public MessagingStyle addMessage(CharSequence text, long timestamp, CharSequence sender) {
			return addMessage(text, timestamp, sender == null ? null : new Person.Builder().setName(sender).build());
		}

		public MessagingStyle addMessage(CharSequence text, long timestamp, Person sender) {
			return addMessage(new Message(text, timestamp, sender));
		}

		public MessagingStyle addMessage(Message message) {
			mMessages.add(message);
			if (mMessages.size() > MAXIMUM_RETAINED_MESSAGES) {
				mMessages.remove(0);
			}
			return this;
		}

		public MessagingStyle addHistoricMessage(Message message) {
			mHistoricMessages.add(message);
			if (mHistoricMessages.size() > MAXIMUM_RETAINED_MESSAGES) {
				mHistoricMessages.remove(0);
			}
			return this;
		}

		public List<Message> getMessages() {
			return mMessages;
		}

		public List<Message> getHistoricMessages() {
			return mHistoricMessages;
		}

		public MessagingStyle setGroupConversation(boolean isGroupConversation) {
			mIsGroupConversation = isGroupConversation;
			return this;
		}

		public boolean isGroupConversation() {
			if (mBuilder != null && mBuilder.mContext.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.P) {
				return mConversationTitle != null;
			}
			return mIsGroupConversation;
		}

		@Override
		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			if (mUser != null) {
				extras.putCharSequence(EXTRA_SELF_DISPLAY_NAME, mUser.getName());
				extras.putParcelable(EXTRA_MESSAGING_PERSON, mUser);
			}
			if (mConversationTitle != null) {
				extras.putCharSequence(EXTRA_CONVERSATION_TITLE, mConversationTitle);
			}
			if (!mMessages.isEmpty()) {
				extras.putParcelableArray(EXTRA_MESSAGES, Message.getBundleArrayForMessages(mMessages));
			}
			if (!mHistoricMessages.isEmpty()) {
				extras.putParcelableArray(EXTRA_HISTORIC_MESSAGES, Message.getBundleArrayForMessages(mHistoricMessages));
			}
			if (mShortcutIcon != null) {
				extras.putParcelable(EXTRA_CONVERSATION_ICON, mShortcutIcon);
			}
			extras.putInt(EXTRA_CONVERSATION_UNREAD_MESSAGE_COUNT, mUnreadMessageCount);
			fixTitleAndTextExtras(extras);
			extras.putBoolean(EXTRA_IS_GROUP_CONVERSATION, mIsGroupConversation);
		}

		private void fixTitleAndTextExtras(Bundle extras) {
			Message m = findLatestIncomingMessage(mMessages);
			CharSequence text = m == null ? null : m.mText;
			CharSequence sender = m == null ? null : m.mSender == null || TextUtils.isEmpty(m.mSender.getName()) ? mUser.getName() : m.mSender.getName();
			CharSequence title;
			if (!TextUtils.isEmpty(mConversationTitle)) {
				if (!TextUtils.isEmpty(sender)) {
					android.text.BidiFormatter bidi = android.text.BidiFormatter.getInstance();
					title = mBuilder.mContext.getString(R.string.notification_messaging_title_template, bidi.unicodeWrap(mConversationTitle), bidi.unicodeWrap(sender));
				} else {
					title = mConversationTitle;
				}
			} else {
				title = sender;
			}
			if (title != null) {
				extras.putCharSequence(EXTRA_TITLE, title);
			}
			if (text != null) {
				extras.putCharSequence(EXTRA_TEXT, text);
			}
		}

		public static Message findLatestIncomingMessage(List<Message> messages) {
			for (int i = messages.size() - 1; i >= 0; i--) {
				Message m = messages.get(i);
				if (m.mSender != null && !TextUtils.isEmpty(m.mSender.getName())) {
					return m;
				}
			}
			if (!messages.isEmpty()) {
				return messages.get(messages.size() - 1);
			}
			return null;
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			MessagingStyle newS = (MessagingStyle)other;
			return !Objects.equals(String.valueOf(mConversationTitle), String.valueOf(newS.mConversationTitle)) || mMessages.size() != newS.mMessages.size();
		}

		public static final class Message {
			public static final String KEY_TEXT = "text";
			static final String KEY_TIMESTAMP = "time";
			static final String KEY_SENDER = "sender";
			static final String KEY_SENDER_PERSON = "sender_person";
			static final String KEY_DATA_MIME_TYPE = "type";
			static final String KEY_DATA_URI = "uri";
			static final String KEY_EXTRAS_BUNDLE = "extras";
			static final String KEY_REMOTE_INPUT_HISTORY = "remote_input_history";

			private final CharSequence mText;
			private final long mTimestamp;
			private final Person mSender;
			private final boolean mRemoteInputHistory;
			private final Bundle mExtras = new Bundle();
			private String mDataMimeType;
			private Uri mDataUri;

			public Message(CharSequence text, long timestamp, CharSequence sender) {
				this(text, timestamp, sender == null ? null : new Person.Builder().setName(sender).build());
			}

			public Message(CharSequence text, long timestamp, Person sender) {
				this(text, timestamp, sender, false);
			}

			public Message(CharSequence text, long timestamp, Person sender, boolean remoteInputHistory) {
				mText = safeCharSequence(text);
				mTimestamp = timestamp;
				mSender = sender;
				mRemoteInputHistory = remoteInputHistory;
			}

			public Message setData(String dataMimeType, Uri dataUri) {
				mDataMimeType = dataMimeType;
				mDataUri = dataUri;
				return this;
			}

			public CharSequence getText() {
				return mText;
			}

			public long getTimestamp() {
				return mTimestamp;
			}

			public Bundle getExtras() {
				return mExtras;
			}

			public CharSequence getSender() {
				return mSender == null ? null : mSender.getName();
			}

			public Person getSenderPerson() {
				return mSender;
			}

			public String getDataMimeType() {
				return mDataMimeType;
			}

			public Uri getDataUri() {
				return mDataUri;
			}

			public boolean isRemoteInputHistory() {
				return mRemoteInputHistory;
			}

			public Bundle toBundle() {
				Bundle bundle = new Bundle();
				if (mText != null) {
					bundle.putCharSequence(KEY_TEXT, mText);
				}
				bundle.putLong(KEY_TIMESTAMP, mTimestamp);
				if (mSender != null) {
					bundle.putCharSequence(KEY_SENDER, safeCharSequence(mSender.getName()));
					bundle.putParcelable(KEY_SENDER_PERSON, mSender);
				}
				if (mDataMimeType != null) {
					bundle.putString(KEY_DATA_MIME_TYPE, mDataMimeType);
				}
				if (mDataUri != null) {
					bundle.putParcelable(KEY_DATA_URI, mDataUri);
				}
				bundle.putBundle(KEY_EXTRAS_BUNDLE, mExtras);
				if (mRemoteInputHistory) {
					bundle.putBoolean(KEY_REMOTE_INPUT_HISTORY, mRemoteInputHistory);
				}
				return bundle;
			}

			@NonNull
			public static List<Message> getMessagesFromBundleArray(@Nullable Parcelable[] bundles) {
				if (bundles == null) {
					return new ArrayList<>();
				}
				List<Message> messages = new ArrayList<>(bundles.length);
				for (int i = 0; i < bundles.length; i++) {
					if (bundles[i] instanceof Bundle) {
						Message message = getMessageFromBundle((Bundle)bundles[i]);
						if (message != null) {
							messages.add(message);
						}
					}
				}
				return messages;
			}

			@Nullable
			public static Message getMessageFromBundle(@NonNull Bundle bundle) {
				try {
					if (!bundle.containsKey(KEY_TEXT) || !bundle.containsKey(KEY_TIMESTAMP)) {
						return null;
					} else {

						Person senderPerson = bundle.getParcelable(KEY_SENDER_PERSON);
						if (senderPerson == null) {
							// Legacy apps that use compat don't actually provide the sender objects
							// We need to fix the compat version to provide people / use
							// the native api instead
							CharSequence senderName = bundle.getCharSequence(KEY_SENDER);
							if (senderName != null) {
								senderPerson = new Person.Builder().setName(senderName).build();
							}
						}
						Message message = new Message(bundle.getCharSequence(KEY_TEXT),
								bundle.getLong(KEY_TIMESTAMP),
								senderPerson,
								bundle.getBoolean(KEY_REMOTE_INPUT_HISTORY, false));
						if (bundle.containsKey(KEY_DATA_MIME_TYPE) &&
								bundle.containsKey(KEY_DATA_URI)) {
							message.setData(bundle.getString(KEY_DATA_MIME_TYPE),
									(Uri) bundle.getParcelable(KEY_DATA_URI));
						}
						if (bundle.containsKey(KEY_EXTRAS_BUNDLE)) {
							message.getExtras().putAll(bundle.getBundle(KEY_EXTRAS_BUNDLE));
						}
						return message;
					}
				} catch (ClassCastException e) {
					return null;
				}
			}

			static Bundle[] getBundleArrayForMessages(List<Message> messages) {
				Bundle[] bundles = new Bundle[messages.size()];
				for (int i = 0; i < messages.size(); i++) {
					bundles[i] = messages.get(i).toBundle();
				}
				return bundles;
			}
		}
	}

	public static class CallStyle extends Style {
		public static final int CALL_TYPE_INCOMING = 1;
		public static final int CALL_TYPE_ONGOING = 2;
		public static final int CALL_TYPE_SCREENING = 3;

		private int mCallType;
		private Person mPerson;
		private PendingIntent mAnswerIntent;
		private PendingIntent mDeclineIntent;
		private PendingIntent mHangUpIntent;
		private boolean mIsVideo;
		private Integer mAnswerButtonColor;
		private Integer mDeclineButtonColor;
		private Icon mVerificationIcon;
		private CharSequence mVerificationText;

		CallStyle() {
		}

		public static CallStyle forIncomingCall(Person person, PendingIntent declineIntent, PendingIntent answerIntent) {
			return new CallStyle(CALL_TYPE_INCOMING, person, null, Objects.requireNonNull(declineIntent, "declineIntent is required"), Objects.requireNonNull(answerIntent, "answerIntent is required"));
		}

		public static CallStyle forOngoingCall(Person person, PendingIntent hangUpIntent) {
			return new CallStyle(CALL_TYPE_ONGOING, person, Objects.requireNonNull(hangUpIntent, "hangUpIntent is required"), null, null);
		}

		public static CallStyle forScreeningCall(Person person, PendingIntent hangUpIntent, PendingIntent answerIntent) {
			return new CallStyle(CALL_TYPE_SCREENING, person, Objects.requireNonNull(hangUpIntent, "hangUpIntent is required"), null, Objects.requireNonNull(answerIntent, "answerIntent is required"));
		}

		private CallStyle(int callType, Person person, PendingIntent hangUpIntent, PendingIntent declineIntent, PendingIntent answerIntent) {
			if (person == null || TextUtils.isEmpty(person.getName())) {
				throw new IllegalArgumentException("person must have a non-empty a name");
			}
			mCallType = callType;
			mPerson = person;
			mAnswerIntent = answerIntent;
			mDeclineIntent = declineIntent;
			mHangUpIntent = hangUpIntent;
		}

		public CallStyle setIsVideo(boolean isVideo) {
			mIsVideo = isVideo;
			return this;
		}

		public CallStyle setVerificationIcon(Icon verificationIcon) {
			mVerificationIcon = verificationIcon;
			return this;
		}

		public CallStyle setVerificationText(CharSequence verificationText) {
			mVerificationText = safeCharSequence(verificationText);
			return this;
		}

		public CallStyle setAnswerButtonColorHint(int color) {
			mAnswerButtonColor = color;
			return this;
		}

		public CallStyle setDeclineButtonColorHint(int color) {
			mDeclineButtonColor = color;
			return this;
		}

		@Override
		public boolean displayCustomViewInline() {
			return true;
		}

		@Override
		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			extras.putInt(EXTRA_CALL_TYPE, mCallType);
			extras.putBoolean(EXTRA_CALL_IS_VIDEO, mIsVideo);
			extras.putParcelable(EXTRA_CALL_PERSON, mPerson);
			if (mVerificationIcon != null) {
				extras.putParcelable(EXTRA_VERIFICATION_ICON, mVerificationIcon);
			}
			if (mVerificationText != null) {
				extras.putCharSequence(EXTRA_VERIFICATION_TEXT, mVerificationText);
			}
			if (mAnswerIntent != null) {
				extras.putParcelable(EXTRA_ANSWER_INTENT, mAnswerIntent);
			}
			if (mDeclineIntent != null) {
				extras.putParcelable(EXTRA_DECLINE_INTENT, mDeclineIntent);
			}
			if (mHangUpIntent != null) {
				extras.putParcelable(EXTRA_HANG_UP_INTENT, mHangUpIntent);
			}
			if (mAnswerButtonColor != null) {
				extras.putInt(EXTRA_ANSWER_COLOR, mAnswerButtonColor);
			}
			if (mDeclineButtonColor != null) {
				extras.putInt(EXTRA_DECLINE_COLOR, mDeclineButtonColor);
			}
			extras.putCharSequence(EXTRA_TITLE, mPerson.getName());
			if (extras.getCharSequence(EXTRA_TEXT) == null) {
				extras.putCharSequence(EXTRA_TEXT, getDefaultText());
			}
		}

		private String getDefaultText() {
			switch (mCallType) {
				case CALL_TYPE_INCOMING:
					return mBuilder.mContext.getString(R.string.call_notification_incoming_text);
				case CALL_TYPE_ONGOING:
					return mBuilder.mContext.getString(R.string.call_notification_ongoing_text);
				case CALL_TYPE_SCREENING:
					return mBuilder.mContext.getString(R.string.call_notification_screening_text);
			}
			return null;
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			CallStyle otherS = (CallStyle)other;
			return !Objects.equals(mCallType, otherS.mCallType) || !Objects.equals(mPerson, otherS.mPerson) || !Objects.equals(mVerificationText, otherS.mVerificationText);
		}
	}

	public static class BigTextStyle extends Style {
		private CharSequence mBigText;

		public BigTextStyle() {
		}

		@Deprecated
		public BigTextStyle(Builder builder) {
			setBuilder(builder);
		}

		public BigTextStyle setBigContentTitle(CharSequence title) {
			internalSetBigContentTitle(safeCharSequence(title));
			return this;
		}

		public BigTextStyle setSummaryText(CharSequence cs) {
			internalSetSummaryText(safeCharSequence(cs));
			return this;
		}

		public BigTextStyle bigText(CharSequence cs) {
			mBigText = safeCharSequence(cs);
			return this;
		}

		public CharSequence getBigText() {
			return mBigText;
		}

		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			extras.putCharSequence(EXTRA_BIG_TEXT, mBigText);
		}

		@Override
		protected void restoreFromExtras(Bundle extras) {
			super.restoreFromExtras(extras);
			mBigText = extras.getCharSequence(EXTRA_BIG_TEXT);
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			BigTextStyle newS = (BigTextStyle)other;
			return !Objects.equals(String.valueOf(getBigText()), String.valueOf(newS.getBigText()));
		}
	}

	public static class InboxStyle extends Style {
		private ArrayList<CharSequence> mTexts = new ArrayList<CharSequence>(5);

		public InboxStyle() {
		}

		@Deprecated
		public InboxStyle(Builder builder) {
			setBuilder(builder);
		}

		public InboxStyle setBigContentTitle(CharSequence title) {
			internalSetBigContentTitle(safeCharSequence(title));
			return this;
		}

		public InboxStyle setSummaryText(CharSequence cs) {
			internalSetSummaryText(safeCharSequence(cs));
			return this;
		}

		public InboxStyle addLine(CharSequence cs) {
			mTexts.add(safeCharSequence(cs));
			return this;
		}

		public ArrayList<CharSequence> getLines() {
			return mTexts;
		}

		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			CharSequence[] a = new CharSequence[mTexts.size()];
			extras.putCharSequenceArray(EXTRA_TEXT_LINES, mTexts.toArray(a));
		}

		@Override
		protected void restoreFromExtras(Bundle extras) {
			super.restoreFromExtras(extras);
			mTexts.clear();
			if (extras.containsKey(EXTRA_TEXT_LINES)) {
				Collections.addAll(mTexts, extras.getCharSequenceArray(EXTRA_TEXT_LINES));
			}
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			InboxStyle newS = (InboxStyle)other;
			final ArrayList<CharSequence> myLines = getLines();
			final ArrayList<CharSequence> newLines = newS.getLines();
			final int n = myLines.size();
			if (n != newLines.size()) {
				return true;
			}
			for (int i = 0; i < n; i++) {
				if (!Objects.equals(String.valueOf(myLines.get(i)), String.valueOf(newLines.get(i)))) {
					return true;
				}
			}
			return false;
		}
	}

	public static class MediaStyle extends Style {
		static final int MAX_MEDIA_BUTTONS_IN_COMPACT = 3;
		static final int MAX_MEDIA_BUTTONS = 5;

		private int[] mActionsToShowInCompact = null;
		private MediaSession.Token mToken;

		public MediaStyle() {
		}

		@Deprecated
		public MediaStyle(Builder builder) {
			setBuilder(builder);
		}

		public MediaStyle setShowActionsInCompactView(int... actions) {
			mActionsToShowInCompact = actions;
			return this;
		}

		public MediaStyle setMediaSession(MediaSession.Token token) {
			mToken = token;
			return this;
		}

		@Override
		public Notification buildStyled(Notification wip) {
			super.buildStyled(wip);
			if (wip.category == null) {
				wip.category = Notification.CATEGORY_TRANSPORT;
			}
			return wip;
		}

		@Override
		public void addExtras(Bundle extras) {
			super.addExtras(extras);
			if (mToken != null) {
				extras.putParcelable(EXTRA_MEDIA_SESSION, mToken);
			}
			if (mActionsToShowInCompact != null) {
				extras.putIntArray(EXTRA_COMPACT_ACTIONS, mActionsToShowInCompact);
			}
		}

		@Override
		protected void restoreFromExtras(Bundle extras) {
			super.restoreFromExtras(extras);
			if (extras.containsKey(EXTRA_MEDIA_SESSION)) {
				mToken = extras.getParcelable(EXTRA_MEDIA_SESSION);
			}
			if (extras.containsKey(EXTRA_COMPACT_ACTIONS)) {
				mActionsToShowInCompact = extras.getIntArray(EXTRA_COMPACT_ACTIONS);
			}
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			return false;
		}
	}

	public static class DecoratedCustomViewStyle extends Style {
		public DecoratedCustomViewStyle() {
		}

		public boolean displayCustomViewInline() {
			return true;
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			return false;
		}
	}

	public static class DecoratedMediaCustomViewStyle extends MediaStyle {
		public DecoratedMediaCustomViewStyle() {
		}

		public boolean displayCustomViewInline() {
			return true;
		}

		@Override
		public boolean areNotificationsVisiblyDifferent(Style other) {
			if (other == null || getClass() != other.getClass()) {
				return true;
			}
			return false;
		}
	}

	public static final class BubbleMetadata implements Parcelable {
		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel out, int flags) {
			out.writeInt(mPendingIntent != null ? 1 : 0);
			if (mPendingIntent != null) {
				mPendingIntent.writeToParcel(out, 0);
			}
			out.writeInt(mIcon != null ? 1 : 0);
			if (mIcon != null) {
				mIcon.writeToParcel(out, 0);
			}
			out.writeInt(mDesiredHeight);
			out.writeInt(mFlags);
			out.writeInt(mDeleteIntent != null ? 1 : 0);
			if (mDeleteIntent != null) {
				mDeleteIntent.writeToParcel(out, 0);
			}
			out.writeInt(mDesiredHeightResId);
			out.writeInt(TextUtils.isEmpty(mShortcutId) ? 0 : 1);
			if (!TextUtils.isEmpty(mShortcutId)) {
				out.writeString8(mShortcutId);
			}
		}

		private BubbleMetadata(Parcel in) {
			if (in.readInt() != 0) {
				mPendingIntent = PendingIntent.CREATOR.createFromParcel(in);
			}
			if (in.readInt() != 0) {
				mIcon = Icon.CREATOR.createFromParcel(in);
			}
			mDesiredHeight = in.readInt();
			mFlags = in.readInt();
			if (in.readInt() != 0) {
				mDeleteIntent = PendingIntent.CREATOR.createFromParcel(in);
			}
			mDesiredHeightResId = in.readInt();
			if (in.readInt() != 0) {
				mShortcutId = in.readString8();
			}
		}

		public static final Parcelable.Creator<BubbleMetadata> CREATOR = new Parcelable.Creator<BubbleMetadata>() {
			@Override
			public BubbleMetadata createFromParcel(Parcel in) {
				return new BubbleMetadata(in);
			}

			@Override
			public BubbleMetadata[] newArray(int size) {
				return new BubbleMetadata[size];
			}
		};

		private PendingIntent mPendingIntent;
		private PendingIntent mDeleteIntent;
		private Icon mIcon;
		private int mDesiredHeight;
		private int mDesiredHeightResId;
		private int mFlags;
		private String mShortcutId;

		public static final int FLAG_AUTO_EXPAND_BUBBLE = 0x00000001;
		public static final int FLAG_SUPPRESS_NOTIFICATION = 0x00000002;
		public static final int FLAG_SUPPRESSABLE_BUBBLE = 0x00000004;
		public static final int FLAG_SUPPRESS_BUBBLE = 0x00000008;

		private BubbleMetadata(PendingIntent expandIntent, PendingIntent deleteIntent,
		                       Icon icon, int height, int heightResId, String shortcutId) {
			mPendingIntent = expandIntent;
			mIcon = icon;
			mDesiredHeight = height;
			mDesiredHeightResId = heightResId;
			mDeleteIntent = deleteIntent;
			mShortcutId = shortcutId;
		}

		public String getShortcutId() {
			return mShortcutId;
		}

		public PendingIntent getIntent() {
			return mPendingIntent;
		}

		@Deprecated
		public PendingIntent getBubbleIntent() {
			return mPendingIntent;
		}

		public PendingIntent getDeleteIntent() {
			return mDeleteIntent;
		}

		public Icon getIcon() {
			return mIcon;
		}

		@Deprecated
		public Icon getBubbleIcon() {
			return mIcon;
		}

		public int getDesiredHeight() {
			return mDesiredHeight;
		}

		public int getDesiredHeightResId() {
			return mDesiredHeightResId;
		}

		public boolean getAutoExpandBubble() {
			return (mFlags & FLAG_AUTO_EXPAND_BUBBLE) != 0;
		}

		public boolean isNotificationSuppressed() {
			return (mFlags & FLAG_SUPPRESS_NOTIFICATION) != 0;
		}

		public boolean isBubbleSuppressable() {
			return (mFlags & FLAG_SUPPRESSABLE_BUBBLE) != 0;
		}

		public boolean isBubbleSuppressed() {
			return (mFlags & FLAG_SUPPRESS_BUBBLE) != 0;
		}

		public void setSuppressNotification(boolean suppressed) {
			if (suppressed) {
				mFlags |= Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION;
			} else {
				mFlags &= ~Notification.BubbleMetadata.FLAG_SUPPRESS_NOTIFICATION;
			}
		}

		public void setSuppressBubble(boolean suppressed) {
			if (suppressed) {
				mFlags |= Notification.BubbleMetadata.FLAG_SUPPRESS_BUBBLE;
			} else {
				mFlags &= ~Notification.BubbleMetadata.FLAG_SUPPRESS_BUBBLE;
			}
		}

		public void setFlags(int flags) {
			mFlags = flags;
		}

		public int getFlags() {
			return mFlags;
		}

		public static final class Builder {
			private PendingIntent mPendingIntent;
			private Icon mIcon;
			private int mDesiredHeight;
			private int mDesiredHeightResId;
			private int mFlags;
			private PendingIntent mDeleteIntent;
			private String mShortcutId;

			@Deprecated
			public Builder() {
			}

			public Builder(String shortcutId) {
				if (TextUtils.isEmpty(shortcutId)) {
					throw new NullPointerException("Bubble requires a non-null shortcut id");
				}
				mShortcutId = shortcutId;
			}

			public Builder(PendingIntent intent, Icon icon) {
				if (intent == null) {
					throw new NullPointerException("Bubble requires non-null pending intent");
				}
				if (icon == null) {
					throw new NullPointerException("Bubbles require non-null icon");
				}
				if (icon.getType() != Icon.TYPE_URI_ADAPTIVE_BITMAP && icon.getType() != Icon.TYPE_URI) {
					Log.w(TAG, "Bubbles work best with icons of TYPE_URI or "
					               + "TYPE_URI_ADAPTIVE_BITMAP. "
					               + "In the future, using an icon of this type will be required.");
				}
				mPendingIntent = intent;
				mIcon = icon;
			}

			@Deprecated
			public BubbleMetadata.Builder createShortcutBubble(String shortcutId) {
				if (!TextUtils.isEmpty(shortcutId)) {
					mPendingIntent = null;
					mIcon = null;
				}
				mShortcutId = shortcutId;
				return this;
			}

			@Deprecated
			public BubbleMetadata.Builder createIntentBubble(PendingIntent intent, Icon icon) {
				if (intent == null) {
					throw new IllegalArgumentException("Bubble requires non-null pending intent");
				}
				if (icon == null) {
					throw new IllegalArgumentException("Bubbles require non-null icon");
				}
				if (icon.getType() != Icon.TYPE_URI_ADAPTIVE_BITMAP && icon.getType() != Icon.TYPE_URI) {
					Log.w(TAG, "Bubbles work best with icons of TYPE_URI or "
					               + "TYPE_URI_ADAPTIVE_BITMAP. "
					               + "In the future, using an icon of this type will be required.");
				}
				mShortcutId = null;
				mPendingIntent = intent;
				mIcon = icon;
				return this;
			}

			public BubbleMetadata.Builder setIntent(PendingIntent intent) {
				if (mShortcutId != null) {
					throw new IllegalStateException("Created as a shortcut bubble, cannot set a "
					                                + "PendingIntent. Consider using "
					                                + "BubbleMetadata.Builder(PendingIntent,Icon) instead.");
				}
				if (intent == null) {
					throw new NullPointerException("Bubble requires non-null pending intent");
				}
				mPendingIntent = intent;
				return this;
			}

			public BubbleMetadata.Builder setIcon(Icon icon) {
				if (mShortcutId != null) {
					throw new IllegalStateException("Created as a shortcut bubble, cannot set an "
					                                + "Icon. Consider using "
					                                + "BubbleMetadata.Builder(PendingIntent,Icon) instead.");
				}
				if (icon == null) {
					throw new NullPointerException("Bubbles require non-null icon");
				}
				if (icon.getType() != Icon.TYPE_URI_ADAPTIVE_BITMAP && icon.getType() != Icon.TYPE_URI) {
					Log.w(TAG, "Bubbles work best with icons of TYPE_URI or "
					               + "TYPE_URI_ADAPTIVE_BITMAP. "
					               + "In the future, using an icon of this type will be required.");
				}
				mIcon = icon;
				return this;
			}

			public BubbleMetadata.Builder setDesiredHeight(int height) {
				mDesiredHeight = Math.max(height, 0);
				mDesiredHeightResId = 0;
				return this;
			}

			public BubbleMetadata.Builder setDesiredHeightResId(int heightResId) {
				mDesiredHeightResId = heightResId;
				mDesiredHeight = 0;
				return this;
			}

			public BubbleMetadata.Builder setAutoExpandBubble(boolean shouldExpand) {
				setFlag(FLAG_AUTO_EXPAND_BUBBLE, shouldExpand);
				return this;
			}

			public BubbleMetadata.Builder setSuppressNotification(boolean shouldSuppressNotif) {
				setFlag(FLAG_SUPPRESS_NOTIFICATION, shouldSuppressNotif);
				return this;
			}

			public BubbleMetadata.Builder setSuppressableBubble(boolean suppressBubble) {
				setFlag(FLAG_SUPPRESSABLE_BUBBLE, suppressBubble);
				return this;
			}

			public BubbleMetadata.Builder setDeleteIntent(PendingIntent deleteIntent) {
				mDeleteIntent = deleteIntent;
				return this;
			}

			public BubbleMetadata build() {
				if (mShortcutId == null && mPendingIntent == null) {
					throw new NullPointerException("Must supply pending intent or shortcut to bubble");
				}
				if (mShortcutId == null && mIcon == null) {
					throw new NullPointerException("Must supply an icon or shortcut for the bubble");
				}
				BubbleMetadata data = new BubbleMetadata(mPendingIntent, mDeleteIntent, mIcon, mDesiredHeight, mDesiredHeightResId, mShortcutId);
				data.setFlags(mFlags);
				return data;
			}

			public BubbleMetadata.Builder setFlag(int mask, boolean value) {
				if (value) {
					mFlags |= mask;
				} else {
					mFlags &= ~mask;
				}
				return this;
			}
		}
	}

	public static final class WearableExtender implements Extender {
		public static final int UNSET_ACTION_INDEX = -1;

		@Deprecated
		public static final int SIZE_DEFAULT = 0;

		@Deprecated
		public static final int SIZE_XSMALL = 1;

		@Deprecated
		public static final int SIZE_SMALL = 2;

		@Deprecated
		public static final int SIZE_MEDIUM = 3;

		@Deprecated
		public static final int SIZE_LARGE = 4;

		@Deprecated
		public static final int SIZE_FULL_SCREEN = 5;

		@Deprecated
		public static final int SCREEN_TIMEOUT_SHORT = 0;

		@Deprecated
		public static final int SCREEN_TIMEOUT_LONG = -1;

		private static final String EXTRA_WEARABLE_EXTENSIONS = "android.wearable.EXTENSIONS";

		// Keys within EXTRA_WEARABLE_EXTENSIONS for wearable options.
		private static final String KEY_ACTIONS = "actions";
		private static final String KEY_FLAGS = "flags";
		private static final String KEY_DISPLAY_INTENT = "displayIntent";
		private static final String KEY_PAGES = "pages";
		private static final String KEY_BACKGROUND = "background";
		private static final String KEY_CONTENT_ICON = "contentIcon";
		private static final String KEY_CONTENT_ICON_GRAVITY = "contentIconGravity";
		private static final String KEY_CONTENT_ACTION_INDEX = "contentActionIndex";
		private static final String KEY_CUSTOM_SIZE_PRESET = "customSizePreset";
		private static final String KEY_CUSTOM_CONTENT_HEIGHT = "customContentHeight";
		private static final String KEY_GRAVITY = "gravity";
		private static final String KEY_HINT_SCREEN_TIMEOUT = "hintScreenTimeout";
		private static final String KEY_DISMISSAL_ID = "dismissalId";
		private static final String KEY_BRIDGE_TAG = "bridgeTag";

		// Flags bitwise-ored to mFlags
		private static final int FLAG_CONTENT_INTENT_AVAILABLE_OFFLINE = 0x1;
		private static final int FLAG_HINT_HIDE_ICON = 1 << 1;
		private static final int FLAG_HINT_SHOW_BACKGROUND_ONLY = 1 << 2;
		private static final int FLAG_START_SCROLL_BOTTOM = 1 << 3;
		private static final int FLAG_HINT_AVOID_BACKGROUND_CLIPPING = 1 << 4;
		private static final int FLAG_BIG_PICTURE_AMBIENT = 1 << 5;
		private static final int FLAG_HINT_CONTENT_INTENT_LAUNCHES_ACTIVITY = 1 << 6;

		// Default value for flags integer
		private static final int DEFAULT_FLAGS = FLAG_CONTENT_INTENT_AVAILABLE_OFFLINE;

		private static final int DEFAULT_CONTENT_ICON_GRAVITY = Gravity.END;
		private static final int DEFAULT_GRAVITY = Gravity.BOTTOM;

		private ArrayList<Action> mActions = new ArrayList<Action>();
		private int mFlags = DEFAULT_FLAGS;
		private PendingIntent mDisplayIntent;
		private ArrayList<Notification> mPages = new ArrayList<Notification>();
		private Bitmap mBackground;
		private int mContentIcon;
		private int mContentIconGravity = DEFAULT_CONTENT_ICON_GRAVITY;
		private int mContentActionIndex = UNSET_ACTION_INDEX;
		private int mCustomSizePreset = SIZE_DEFAULT;
		private int mCustomContentHeight;
		private int mGravity = DEFAULT_GRAVITY;
		private int mHintScreenTimeout;
		private String mDismissalId;
		private String mBridgeTag;

		public WearableExtender() {
		}

		public WearableExtender(Notification notif) {
			Bundle wearableBundle = notif.extras.getBundle(EXTRA_WEARABLE_EXTENSIONS);
			if (wearableBundle != null) {
				List<Action> actions = wearableBundle.getParcelableArrayList(KEY_ACTIONS);
				if (actions != null) {
					mActions.addAll(actions);
				}

				mFlags = wearableBundle.getInt(KEY_FLAGS, DEFAULT_FLAGS);
				mDisplayIntent = wearableBundle.getParcelable(KEY_DISPLAY_INTENT);

				Notification[] pages = getParcelableArrayFromBundle(
						wearableBundle, KEY_PAGES, Notification.class);
				if (pages != null) {
					Collections.addAll(mPages, pages);
				}

				mBackground = wearableBundle.getParcelable(KEY_BACKGROUND);
				mContentIcon = wearableBundle.getInt(KEY_CONTENT_ICON);
				mContentIconGravity = wearableBundle.getInt(KEY_CONTENT_ICON_GRAVITY,
						DEFAULT_CONTENT_ICON_GRAVITY);
				mContentActionIndex = wearableBundle.getInt(KEY_CONTENT_ACTION_INDEX,
						UNSET_ACTION_INDEX);
				mCustomSizePreset = wearableBundle.getInt(KEY_CUSTOM_SIZE_PRESET,
						SIZE_DEFAULT);
				mCustomContentHeight = wearableBundle.getInt(KEY_CUSTOM_CONTENT_HEIGHT);
				mGravity = wearableBundle.getInt(KEY_GRAVITY, DEFAULT_GRAVITY);
				mHintScreenTimeout = wearableBundle.getInt(KEY_HINT_SCREEN_TIMEOUT);
				mDismissalId = wearableBundle.getString(KEY_DISMISSAL_ID);
				mBridgeTag = wearableBundle.getString(KEY_BRIDGE_TAG);
			}
		}

		@Override
		public Notification.Builder extend(Notification.Builder builder) {
			Bundle wearableBundle = new Bundle();

			if (!mActions.isEmpty()) {
				wearableBundle.putParcelableArrayList(KEY_ACTIONS, mActions);
			}
			if (mFlags != DEFAULT_FLAGS) {
				wearableBundle.putInt(KEY_FLAGS, mFlags);
			}
			if (mDisplayIntent != null) {
				wearableBundle.putParcelable(KEY_DISPLAY_INTENT, mDisplayIntent);
			}
			if (!mPages.isEmpty()) {
				wearableBundle.putParcelableArray(KEY_PAGES, mPages.toArray(
						new Notification[mPages.size()]));
			}
			if (mBackground != null) {
				wearableBundle.putParcelable(KEY_BACKGROUND, mBackground);
			}
			if (mContentIcon != 0) {
				wearableBundle.putInt(KEY_CONTENT_ICON, mContentIcon);
			}
			if (mContentIconGravity != DEFAULT_CONTENT_ICON_GRAVITY) {
				wearableBundle.putInt(KEY_CONTENT_ICON_GRAVITY, mContentIconGravity);
			}
			if (mContentActionIndex != UNSET_ACTION_INDEX) {
				wearableBundle.putInt(KEY_CONTENT_ACTION_INDEX,
						mContentActionIndex);
			}
			if (mCustomSizePreset != SIZE_DEFAULT) {
				wearableBundle.putInt(KEY_CUSTOM_SIZE_PRESET, mCustomSizePreset);
			}
			if (mCustomContentHeight != 0) {
				wearableBundle.putInt(KEY_CUSTOM_CONTENT_HEIGHT, mCustomContentHeight);
			}
			if (mGravity != DEFAULT_GRAVITY) {
				wearableBundle.putInt(KEY_GRAVITY, mGravity);
			}
			if (mHintScreenTimeout != 0) {
				wearableBundle.putInt(KEY_HINT_SCREEN_TIMEOUT, mHintScreenTimeout);
			}
			if (mDismissalId != null) {
				wearableBundle.putString(KEY_DISMISSAL_ID, mDismissalId);
			}
			if (mBridgeTag != null) {
				wearableBundle.putString(KEY_BRIDGE_TAG, mBridgeTag);
			}

			builder.getExtras().putBundle(EXTRA_WEARABLE_EXTENSIONS, wearableBundle);
			return builder;
		}

		@Override
		public WearableExtender clone() {
			WearableExtender that = new WearableExtender();
			that.mActions = new ArrayList<Action>(this.mActions);
			that.mFlags = this.mFlags;
			that.mDisplayIntent = this.mDisplayIntent;
			that.mPages = new ArrayList<Notification>(this.mPages);
			that.mBackground = this.mBackground;
			that.mContentIcon = this.mContentIcon;
			that.mContentIconGravity = this.mContentIconGravity;
			that.mContentActionIndex = this.mContentActionIndex;
			that.mCustomSizePreset = this.mCustomSizePreset;
			that.mCustomContentHeight = this.mCustomContentHeight;
			that.mGravity = this.mGravity;
			that.mHintScreenTimeout = this.mHintScreenTimeout;
			that.mDismissalId = this.mDismissalId;
			that.mBridgeTag = this.mBridgeTag;
			return that;
		}

		public WearableExtender addAction(Action action) {
			mActions.add(action);
			return this;
		}

		public WearableExtender addActions(List<Action> actions) {
			mActions.addAll(actions);
			return this;
		}

		public WearableExtender clearActions() {
			mActions.clear();
			return this;
		}

		public List<Action> getActions() {
			return mActions;
		}

		@Deprecated
		public WearableExtender setDisplayIntent(PendingIntent intent) {
			mDisplayIntent = intent;
			return this;
		}

		@Deprecated
		public PendingIntent getDisplayIntent() {
			return mDisplayIntent;
		}

		@Deprecated
		public WearableExtender addPage(Notification page) {
			mPages.add(page);
			return this;
		}

		@Deprecated
		public WearableExtender addPages(List<Notification> pages) {
			mPages.addAll(pages);
			return this;
		}

		@Deprecated
		public WearableExtender clearPages() {
			mPages.clear();
			return this;
		}

		@Deprecated
		public List<Notification> getPages() {
			return mPages;
		}

		@Deprecated
		public WearableExtender setBackground(Bitmap background) {
			mBackground = background;
			return this;
		}

		@Deprecated
		public Bitmap getBackground() {
			return mBackground;
		}

		@Deprecated
		public WearableExtender setContentIcon(int icon) {
			mContentIcon = icon;
			return this;
		}

		@Deprecated
		public int getContentIcon() {
			return mContentIcon;
		}

		@Deprecated
		public WearableExtender setContentIconGravity(int contentIconGravity) {
			mContentIconGravity = contentIconGravity;
			return this;
		}

		@Deprecated
		public int getContentIconGravity() {
			return mContentIconGravity;
		}

		public WearableExtender setContentAction(int actionIndex) {
			mContentActionIndex = actionIndex;
			return this;
		}

		public int getContentAction() {
			return mContentActionIndex;
		}

		@Deprecated
		public WearableExtender setGravity(int gravity) {
			mGravity = gravity;
			return this;
		}

		@Deprecated
		public int getGravity() {
			return mGravity;
		}

		@Deprecated
		public WearableExtender setCustomSizePreset(int sizePreset) {
			mCustomSizePreset = sizePreset;
			return this;
		}

		@Deprecated
		public int getCustomSizePreset() {
			return mCustomSizePreset;
		}

		@Deprecated
		public WearableExtender setCustomContentHeight(int height) {
			mCustomContentHeight = height;
			return this;
		}

		@Deprecated
		public int getCustomContentHeight() {
			return mCustomContentHeight;
		}

		public WearableExtender setStartScrollBottom(boolean startScrollBottom) {
			setFlag(FLAG_START_SCROLL_BOTTOM, startScrollBottom);
			return this;
		}

		public boolean getStartScrollBottom() {
			return (mFlags & FLAG_START_SCROLL_BOTTOM) != 0;
		}

		public WearableExtender setContentIntentAvailableOffline(
				boolean contentIntentAvailableOffline) {
			setFlag(FLAG_CONTENT_INTENT_AVAILABLE_OFFLINE, contentIntentAvailableOffline);
			return this;
		}

		public boolean getContentIntentAvailableOffline() {
			return (mFlags & FLAG_CONTENT_INTENT_AVAILABLE_OFFLINE) != 0;
		}

		@Deprecated
		public WearableExtender setHintHideIcon(boolean hintHideIcon) {
			setFlag(FLAG_HINT_HIDE_ICON, hintHideIcon);
			return this;
		}

		@Deprecated
		public boolean getHintHideIcon() {
			return (mFlags & FLAG_HINT_HIDE_ICON) != 0;
		}

		@Deprecated
		public WearableExtender setHintShowBackgroundOnly(boolean hintShowBackgroundOnly) {
			setFlag(FLAG_HINT_SHOW_BACKGROUND_ONLY, hintShowBackgroundOnly);
			return this;
		}

		@Deprecated
		public boolean getHintShowBackgroundOnly() {
			return (mFlags & FLAG_HINT_SHOW_BACKGROUND_ONLY) != 0;
		}

		@Deprecated
		public WearableExtender setHintAvoidBackgroundClipping(
				boolean hintAvoidBackgroundClipping) {
			setFlag(FLAG_HINT_AVOID_BACKGROUND_CLIPPING, hintAvoidBackgroundClipping);
			return this;
		}

		@Deprecated
		public boolean getHintAvoidBackgroundClipping() {
			return (mFlags & FLAG_HINT_AVOID_BACKGROUND_CLIPPING) != 0;
		}

		@Deprecated
		public WearableExtender setHintScreenTimeout(int timeout) {
			mHintScreenTimeout = timeout;
			return this;
		}

		@Deprecated
		public int getHintScreenTimeout() {
			return mHintScreenTimeout;
		}

		@Deprecated
		public WearableExtender setHintAmbientBigPicture(boolean hintAmbientBigPicture) {
			setFlag(FLAG_BIG_PICTURE_AMBIENT, hintAmbientBigPicture);
			return this;
		}

		@Deprecated
		public boolean getHintAmbientBigPicture() {
			return (mFlags & FLAG_BIG_PICTURE_AMBIENT) != 0;
		}

		public WearableExtender setHintContentIntentLaunchesActivity(
				boolean hintContentIntentLaunchesActivity) {
			setFlag(FLAG_HINT_CONTENT_INTENT_LAUNCHES_ACTIVITY, hintContentIntentLaunchesActivity);
			return this;
		}

		public boolean getHintContentIntentLaunchesActivity() {
			return (mFlags & FLAG_HINT_CONTENT_INTENT_LAUNCHES_ACTIVITY) != 0;
		}

		public WearableExtender setDismissalId(String dismissalId) {
			mDismissalId = dismissalId;
			return this;
		}

		public String getDismissalId() {
			return mDismissalId;
		}

		public WearableExtender setBridgeTag(String bridgeTag) {
			mBridgeTag = bridgeTag;
			return this;
		}

		public String getBridgeTag() {
			return mBridgeTag;
		}

		private void setFlag(int mask, boolean value) {
			if (value) {
				mFlags |= mask;
			} else {
				mFlags &= ~mask;
			}
		}
	}

	public static final class CarExtender implements Extender {
		private static final String TAG = "CarExtender";

		private static final String EXTRA_CAR_EXTENDER = "android.car.EXTENSIONS";
		private static final String EXTRA_LARGE_ICON = "large_icon";
		private static final String EXTRA_CONVERSATION = "car_conversation";
		private static final String EXTRA_COLOR = "app_color";

		private Bitmap mLargeIcon;
		private UnreadConversation mUnreadConversation;
		private int mColor = Notification.COLOR_DEFAULT;

		public CarExtender() {
		}

		public CarExtender(Notification notif) {
			Bundle carBundle = notif.extras == null ?
					null : notif.extras.getBundle(EXTRA_CAR_EXTENDER);
			if (carBundle != null) {
				mLargeIcon = carBundle.getParcelable(EXTRA_LARGE_ICON);
				mColor = carBundle.getInt(EXTRA_COLOR, Notification.COLOR_DEFAULT);

				Bundle b = carBundle.getBundle(EXTRA_CONVERSATION);
				mUnreadConversation = UnreadConversation.getUnreadConversationFromBundle(b);
			}
		}

		@Override
		public Notification.Builder extend(Notification.Builder builder) {
			Bundle carExtensions = new Bundle();

			if (mLargeIcon != null) {
				carExtensions.putParcelable(EXTRA_LARGE_ICON, mLargeIcon);
			}
			if (mColor != Notification.COLOR_DEFAULT) {
				carExtensions.putInt(EXTRA_COLOR, mColor);
			}

			if (mUnreadConversation != null) {
				Bundle b = mUnreadConversation.getBundleForUnreadConversation();
				carExtensions.putBundle(EXTRA_CONVERSATION, b);
			}

			builder.getExtras().putBundle(EXTRA_CAR_EXTENDER, carExtensions);
			return builder;
		}

		public CarExtender setColor(@ColorInt int color) {
			mColor = color;
			return this;
		}

		@ColorInt
		public int getColor() {
			return mColor;
		}

		public CarExtender setLargeIcon(Bitmap largeIcon) {
			mLargeIcon = largeIcon;
			return this;
		}

		public Bitmap getLargeIcon() {
			return mLargeIcon;
		}

		public CarExtender setUnreadConversation(UnreadConversation unreadConversation) {
			mUnreadConversation = unreadConversation;
			return this;
		}

		public UnreadConversation getUnreadConversation() {
			return mUnreadConversation;
		}

		public static class UnreadConversation {
			private static final String KEY_AUTHOR = "author";
			private static final String KEY_TEXT = "text";
			private static final String KEY_MESSAGES = "messages";
			private static final String KEY_REMOTE_INPUT = "remote_input";
			private static final String KEY_ON_REPLY = "on_reply";
			private static final String KEY_ON_READ = "on_read";
			private static final String KEY_PARTICIPANTS = "participants";
			private static final String KEY_TIMESTAMP = "timestamp";

			private final String[] mMessages;
			private final RemoteInput mRemoteInput;
			private final PendingIntent mReplyPendingIntent;
			private final PendingIntent mReadPendingIntent;
			private final String[] mParticipants;
			private final long mLatestTimestamp;

			UnreadConversation(String[] messages, RemoteInput remoteInput,
					PendingIntent replyPendingIntent, PendingIntent readPendingIntent,
					String[] participants, long latestTimestamp) {
				mMessages = messages;
				mRemoteInput = remoteInput;
				mReadPendingIntent = readPendingIntent;
				mReplyPendingIntent = replyPendingIntent;
				mParticipants = participants;
				mLatestTimestamp = latestTimestamp;
			}

			public String[] getMessages() {
				return mMessages;
			}

			public RemoteInput getRemoteInput() {
				return mRemoteInput;
			}

			public PendingIntent getReplyPendingIntent() {
				return mReplyPendingIntent;
			}

			public PendingIntent getReadPendingIntent() {
				return mReadPendingIntent;
			}

			public String[] getParticipants() {
				return mParticipants;
			}

			public String getParticipant() {
				return mParticipants.length > 0 ? mParticipants[0] : null;
			}

			public long getLatestTimestamp() {
				return mLatestTimestamp;
			}

			Bundle getBundleForUnreadConversation() {
				Bundle b = new Bundle();
				String author = null;
				if (mParticipants != null && mParticipants.length > 1) {
					author = mParticipants[0];
				}
				Parcelable[] messages = new Parcelable[mMessages.length];
				for (int i = 0; i < messages.length; i++) {
					Bundle m = new Bundle();
					m.putString(KEY_TEXT, mMessages[i]);
					m.putString(KEY_AUTHOR, author);
					messages[i] = m;
				}
				b.putParcelableArray(KEY_MESSAGES, messages);
				if (mRemoteInput != null) {
					b.putParcelable(KEY_REMOTE_INPUT, mRemoteInput);
				}
				b.putParcelable(KEY_ON_REPLY, mReplyPendingIntent);
				b.putParcelable(KEY_ON_READ, mReadPendingIntent);
				b.putStringArray(KEY_PARTICIPANTS, mParticipants);
				b.putLong(KEY_TIMESTAMP, mLatestTimestamp);
				return b;
			}

			static UnreadConversation getUnreadConversationFromBundle(Bundle b) {
				if (b == null) {
					return null;
				}
				Parcelable[] parcelableMessages = b.getParcelableArray(KEY_MESSAGES);
				String[] messages = null;
				if (parcelableMessages != null) {
					String[] tmp = new String[parcelableMessages.length];
					boolean success = true;
					for (int i = 0; i < tmp.length; i++) {
						if (!(parcelableMessages[i] instanceof Bundle)) {
							success = false;
							break;
						}
						tmp[i] = ((Bundle) parcelableMessages[i]).getString(KEY_TEXT);
						if (tmp[i] == null) {
							success = false;
							break;
						}
					}
					if (success) {
						messages = tmp;
					} else {
						return null;
					}
				}

				PendingIntent onRead = b.getParcelable(KEY_ON_READ);
				PendingIntent onReply = b.getParcelable(KEY_ON_REPLY);

				RemoteInput remoteInput = b.getParcelable(KEY_REMOTE_INPUT);

				String[] participants = b.getStringArray(KEY_PARTICIPANTS);
				if (participants == null || participants.length != 1) {
					return null;
				}

				return new UnreadConversation(messages,
						remoteInput,
						onReply,
						onRead,
						participants, b.getLong(KEY_TIMESTAMP));
			}
		};

		public static class Builder {
			private final List<String> mMessages = new ArrayList<String>();
			private final String mParticipant;
			private RemoteInput mRemoteInput;
			private PendingIntent mReadPendingIntent;
			private PendingIntent mReplyPendingIntent;
			private long mLatestTimestamp;

			public Builder(String name) {
				mParticipant = name;
			}

			public Builder addMessage(String message) {
				mMessages.add(message);
				return this;
			}

			public Builder setReplyAction(
					PendingIntent pendingIntent, RemoteInput remoteInput) {
				mRemoteInput = remoteInput;
				mReplyPendingIntent = pendingIntent;

				return this;
			}

			public Builder setReadPendingIntent(PendingIntent pendingIntent) {
				mReadPendingIntent = pendingIntent;
				return this;
			}

			public Builder setLatestTimestamp(long timestamp) {
				mLatestTimestamp = timestamp;
				return this;
			}

			public UnreadConversation build() {
				String[] messages = mMessages.toArray(new String[mMessages.size()]);
				String[] participants = { mParticipant };
				return new UnreadConversation(messages, mRemoteInput, mReplyPendingIntent,
						mReadPendingIntent, participants, mLatestTimestamp);
			}
		}
	}

	public boolean hasImage() {
		if (isStyle(MessagingStyle.class) && extras != null) {
			final Parcelable[] messages = extras.getParcelableArray(EXTRA_MESSAGES);
			if (!ArrayUtils.isEmpty(messages)) {
				for (MessagingStyle.Message m : MessagingStyle.Message
						.getMessagesFromBundleArray(messages)) {
					if (m.getDataUri() != null
							&& m.getDataMimeType() != null
							&& m.getDataMimeType().startsWith("image/")) {
						return true;
					}
				}
			}
		} else if (hasLargeIcon()) {
			return true;
		} else if (extras.containsKey(EXTRA_BACKGROUND_IMAGE_URI)) {
			return true;
		}
		return false;
	}

	public interface Extender {
		public Builder extend(Builder builder);
	}
}
