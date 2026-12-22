/* Copyright (C) 2018 The Android Open Source Project */
package com.android.server.notification;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/** The channels of PreferencesHelper for this app. They live in this process only, and the app makes them again at each start. */
final class AtlNotificationChannels {
	private final LinkedHashMap<String, NotificationChannel> channels = new LinkedHashMap<>();
	private final LinkedHashMap<String, NotificationChannelGroup> groups = new LinkedHashMap<>();

	/** On Android each object goes through a parcel, so the app and the service never share one. */
	private static <T extends Parcelable> T copy(T value, Parcelable.Creator<T> creator) {
		if (value == null)
			return null;
		Parcel parcel = Parcel.obtain();
		try {
			value.writeToParcel(parcel, 0);
			parcel.setDataPosition(0);
			return creator.createFromParcel(parcel);
		} finally {
			parcel.recycle();
		}
	}

	static NotificationChannel copy(NotificationChannel channel) {
		return copy(channel, NotificationChannel.CREATOR);
	}

	synchronized void createGroup(NotificationChannelGroup group) {
		Objects.requireNonNull(group);
		if (TextUtils.isEmpty(group.getId()) || TextUtils.isEmpty(group.getName()))
			throw new IllegalArgumentException("group id or name can't be empty");
		NotificationChannelGroup added = copy(group, NotificationChannelGroup.CREATOR);
		NotificationChannelGroup old = groups.get(group.getId());
		if (old != null)
			added.setBlocked(old.isBlocked());
		groups.put(added.getId(), added);
	}

	synchronized void create(NotificationChannel channel) {
		Objects.requireNonNull(channel);
		Objects.requireNonNull(channel.getId());
		if (TextUtils.isEmpty(channel.getName()))
			throw new IllegalArgumentException();
		if (channel.getGroup() != null && !groups.containsKey(channel.getGroup()))
			throw new IllegalArgumentException("NotificationChannelGroup doesn't exist");
		if (NotificationChannel.DEFAULT_CHANNEL_ID.equals(channel.getId()))
			throw new IllegalArgumentException("Reserved id");
		NotificationChannel existing = channels.get(channel.getId());
		if (existing != null) {
			existing.setDeleted(false);
			existing.setDeletedTimeMs(-1);
			existing.setName(channel.getName().toString());
			existing.setDescription(channel.getDescription());
			existing.setBlockable(channel.isBlockable());
			if (channel.getGroup() != null && existing.getGroup() == null)
				existing.setGroup(channel.getGroup());
			if (channel.getImportance() < existing.getImportance())
				existing.setImportance(channel.getImportance());
			existing.setBypassDnd(channel.canBypassDnd());
			return;
		}
		if (channel.getImportance() < NotificationManager.IMPORTANCE_NONE || channel.getImportance() > NotificationManager.IMPORTANCE_MAX)
			throw new IllegalArgumentException("Invalid importance level");
		if (channel.getParentChannelId() != null && !channels.containsKey(channel.getParentChannelId()))
			throw new IllegalArgumentException("Tried to create a conversation channel without a preexisting parent");
		NotificationChannel added = copy(channel);
		added.setLockscreenVisibility(NotificationManager.VISIBILITY_NO_OVERRIDE);
		added.setAllowBubbles(NotificationChannel.DEFAULT_ALLOW_BUBBLE);
		added.setOriginalImportance(added.getImportance());
		channels.put(added.getId(), added);
	}

	synchronized void update(NotificationChannel channel) {
		if (channels.containsKey(channel.getId()))
			channels.put(channel.getId(), copy(channel));
	}

	synchronized void updateGroup(NotificationChannelGroup group) {
		if (groups.containsKey(group.getId()))
			groups.put(group.getId(), copy(group, NotificationChannelGroup.CREATOR));
	}

	synchronized NotificationChannel get(String id, boolean includeDeleted) {
		NotificationChannel channel = channels.get(id);
		return channel == null || channel.isDeleted() && !includeDeleted ? null : copy(channel);
	}

	synchronized NotificationChannel conversation(String id, String conversationId, boolean orParent) {
		for (NotificationChannel channel : channels.values()) {
			if (!channel.isDeleted() && conversationId != null && conversationId.equals(channel.getConversationId()) && id.equals(channel.getParentChannelId()))
				return copy(channel);
		}
		return orParent ? get(id, false) : null;
	}

	synchronized List<NotificationChannel> list(boolean includeDeleted) {
		ArrayList<NotificationChannel> list = new ArrayList<>();
		for (NotificationChannel channel : channels.values()) {
			if (includeDeleted || !channel.isDeleted())
				list.add(copy(channel));
		}
		return list;
	}

	synchronized NotificationChannelGroup group(String id) {
		NotificationChannelGroup group = groups.get(id);
		if (group == null)
			return null;
		NotificationChannelGroup result = copy(group, NotificationChannelGroup.CREATOR);
		ArrayList<NotificationChannel> members = new ArrayList<>();
		for (NotificationChannel channel : list(false)) {
			if (id.equals(channel.getGroup()))
				members.add(channel);
		}
		result.setChannels(members);
		return result;
	}

	synchronized List<NotificationChannelGroup> groups() {
		ArrayList<NotificationChannelGroup> list = new ArrayList<>();
		for (String id : groups.keySet())
			list.add(group(id));
		return list;
	}

	synchronized void delete(String id) {
		NotificationChannel channel = channels.get(id);
		if (channel == null || channel.isDeleted())
			return;
		channel.setDeleted(true);
		channel.setDeletedTimeMs(System.currentTimeMillis());
	}

	/** Gives the channels that go away with the group. */
	synchronized List<NotificationChannel> deleteGroup(String id) {
		ArrayList<NotificationChannel> deleted = new ArrayList<>();
		if (groups.remove(id) == null)
			return deleted;
		for (NotificationChannel channel : channels.values()) {
			if (id.equals(channel.getGroup()) && !channel.isDeleted()) {
				delete(channel.getId());
				deleted.add(channel);
			}
		}
		return deleted;
	}

	/** Only an app for a release before Android 8 has the default channel. */
	boolean accepts(Notification notification, int targetSdk) {
		String id = notification.getChannelId();
		if (id == null || id.equals(NotificationChannel.DEFAULT_CHANNEL_ID))
			return targetSdk < Build.VERSION_CODES.O;
		return get(id, false) != null;
	}

	/** Gives the default channel when the notification has none, or when its channel is gone. */
	synchronized NotificationChannel of(Notification notification) {
		NotificationChannel channel = get(notification.getChannelId(), false);
		if (channel != null)
			return channel;
		int importance = notification.priority >= Notification.PRIORITY_DEFAULT ? NotificationManager.IMPORTANCE_DEFAULT : NotificationManager.IMPORTANCE_LOW;
		return new NotificationChannel(NotificationChannel.DEFAULT_CHANNEL_ID, "", importance);
	}
}
