/* Copyright (C) 2015 The Android Open Source Project */
package com.android.server.notification;

import android.app.ActivityThread;
import android.app.AutomaticZenRule;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.NotificationManager.Policy;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings.Global;
import android.service.notification.Condition;
import android.service.notification.ZenModeConfig;
import android.service.notification.ZenModeConfig.ZenRule;
import android.service.notification.ZenPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The "do not disturb" state of ZenModeHelper. It applies to the notifications of this app, because the TV has no such state. */
final class AtlZenMode {
	private static final int RULE_LIMIT = 100;
	private static final int EFFECTS_OF_P = Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT | Policy.SUPPRESSED_EFFECT_LIGHTS | Policy.SUPPRESSED_EFFECT_PEEK
			| Policy.SUPPRESSED_EFFECT_STATUS_BAR | Policy.SUPPRESSED_EFFECT_BADGE | Policy.SUPPRESSED_EFFECT_AMBIENT | Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST;
	private static final int CATEGORIES_OF_P = Policy.PRIORITY_CATEGORY_ALARMS | Policy.PRIORITY_CATEGORY_MEDIA | Policy.PRIORITY_CATEGORY_SYSTEM;

	private final ZenModeConfig config = new ZenModeConfig();
	private int mode = Global.ZEN_MODE_OFF;

	private static int severity(int mode) {
		switch (mode) {
			case Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS:
				return 1;
			case Global.ZEN_MODE_ALARMS:
				return 2;
			case Global.ZEN_MODE_NO_INTERRUPTIONS:
				return 3;
			default:
				return 0;
		}
	}

	synchronized int mode() {
		return mode;
	}

	synchronized ZenModeConfig config() {
		return config.copy();
	}

	synchronized Policy policy() {
		return config.toNotificationPolicy();
	}

	/** The policy with the changes of each active rule. */
	synchronized Policy consolidatedPolicy() {
		ZenPolicy result = new ZenPolicy();
		if (config.manualRule != null)
			apply(result, config.manualRule);
		for (ZenRule rule : config.automaticRules.values()) {
			if (rule.isAutomaticActive())
				apply(result, rule);
		}
		return config.toNotificationPolicy(result);
	}

	private static void apply(ZenPolicy policy, ZenRule rule) {
		if (rule.zenMode == Global.ZEN_MODE_NO_INTERRUPTIONS)
			policy.apply(new ZenPolicy.Builder().disallowAllSounds().build());
		else if (rule.zenMode == Global.ZEN_MODE_ALARMS)
			policy.apply(new ZenPolicy.Builder().disallowAllSounds().allowAlarms(true).allowMedia(true).build());
		else
			policy.apply(rule.zenPolicy);
	}

	private void update() {
		int old = mode;
		mode = Global.ZEN_MODE_OFF;
		if (config.manualRule != null) {
			mode = config.manualRule.zenMode;
		} else {
			for (ZenRule rule : config.automaticRules.values()) {
				if (rule.isAutomaticActive() && severity(rule.zenMode) > severity(mode))
					mode = rule.zenMode;
			}
		}
		if (mode != old) {
			broadcast(new Intent(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED));
			AtlNotificationListeners.interruptionFilterChanged(NotificationManager.zenModeToInterruptionFilter(mode));
		}
	}

	private static void broadcast(Intent intent) {
		Context context = ActivityThread.currentApplication();
		if (context != null)
			context.sendBroadcast(intent.setPackage(context.getPackageName()).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY));
	}

	synchronized void setManual(int newMode, Uri conditionId, String pkg) {
		if (!Global.isValidZenMode(newMode))
			return;
		if (newMode == Global.ZEN_MODE_OFF) {
			config.manualRule = null;
			for (ZenRule rule : config.automaticRules.values()) {
				if (rule.isAutomaticActive())
					rule.snoozing = true;
			}
		} else {
			ZenRule rule = new ZenRule();
			rule.enabled = true;
			rule.zenMode = newMode;
			rule.conditionId = conditionId;
			rule.enabler = pkg;
			config.manualRule = rule;
		}
		update();
	}

	synchronized void setPolicy(Policy policy, int targetSdk) {
		Policy current = policy();
		int categories = policy.priorityCategories;
		int conversations = policy.priorityConversationSenders;
		if (targetSdk < Build.VERSION_CODES.P)
			categories = categories & ~CATEGORIES_OF_P | current.priorityCategories & CATEGORIES_OF_P;
		if (targetSdk < Build.VERSION_CODES.R) {
			categories = categories & ~Policy.PRIORITY_CATEGORY_CONVERSATIONS | current.priorityCategories & Policy.PRIORITY_CATEGORY_CONVERSATIONS;
			conversations = current.priorityConversationSenders;
		}
		config.applyNotificationPolicy(new Policy(categories, policy.priorityCallSenders, policy.priorityMessageSenders,
				effects(policy.suppressedVisualEffects, current.suppressedVisualEffects, targetSdk), conversations));
		if (!current.equals(policy()))
			broadcast(new Intent(NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED));
	}

	private static int effects(int effects, int current, int targetSdk) {
		final int screenOn = Policy.SUPPRESSED_EFFECT_SCREEN_ON;
		final int screenOff = Policy.SUPPRESSED_EFFECT_SCREEN_OFF;
		final int lights = Policy.SUPPRESSED_EFFECT_LIGHTS | Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
		if (effects == Policy.SUPPRESSED_EFFECTS_UNSET)
			return effects;
		if (targetSdk < Build.VERSION_CODES.P) {
			effects = effects & ~EFFECTS_OF_P | current & EFFECTS_OF_P;
			if ((effects & screenOff) != 0)
				effects |= lights;
			if ((effects & screenOn) != 0)
				effects |= Policy.SUPPRESSED_EFFECT_PEEK;
		} else if ((effects & ~(screenOn | screenOff)) != 0) {
			effects &= ~(screenOn | screenOff);
			if ((effects & Policy.SUPPRESSED_EFFECT_PEEK) != 0)
				effects |= screenOn;
			final int all = lights | Policy.SUPPRESSED_EFFECT_AMBIENT;
			if ((effects & all) == all)
				effects |= screenOff;
		} else {
			if ((effects & screenOff) != 0)
				effects |= lights | Policy.SUPPRESSED_EFFECT_AMBIENT;
			if ((effects & screenOn) != 0)
				effects |= Policy.SUPPRESSED_EFFECT_PEEK;
		}
		return effects;
	}

	private static void check(AutomaticZenRule rule) {
		Objects.requireNonNull(rule, "automaticZenRule is null");
		Objects.requireNonNull(rule.getName(), "Name is null");
		if (rule.getOwner() == null && rule.getConfigurationActivity() == null)
			throw new NullPointerException("Rule must have a conditionproviderservice and/or configuration activity");
		Objects.requireNonNull(rule.getConditionId(), "ConditionId is null");
		if (rule.getZenPolicy() != null && rule.getInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_PRIORITY)
			throw new IllegalArgumentException("ZenPolicy is only applicable to INTERRUPTION_FILTER_PRIORITY filters");
	}

	private static void fill(ZenRule rule, AutomaticZenRule from, String pkg) {
		if (rule.enabled != from.isEnabled())
			rule.snoozing = false;
		rule.name = from.getName();
		rule.condition = null;
		rule.conditionId = from.getConditionId();
		rule.enabled = from.isEnabled();
		rule.modified = from.isModified();
		rule.zenPolicy = from.getZenPolicy();
		rule.zenMode = NotificationManager.zenModeFromInterruptionFilter(from.getInterruptionFilter(), Global.ZEN_MODE_OFF);
		rule.component = from.getOwner();
		rule.configurationActivity = from.getConfigurationActivity();
		rule.pkg = pkg;
	}

	synchronized String add(AutomaticZenRule added, String pkg) {
		check(added);
		if (config.automaticRules.size() >= RULE_LIMIT)
			throw new IllegalArgumentException("Rule instance limit exceeded");
		ZenRule rule = new ZenRule();
		fill(rule, added, pkg);
		rule.id = ZenModeConfig.newRuleId();
		rule.creationTime = System.currentTimeMillis();
		config.automaticRules.put(rule.id, rule);
		update();
		status(rule.id, NotificationManager.AUTOMATIC_RULE_STATUS_ENABLED);
		return rule.id;
	}

	private static void status(String id, int status) {
		broadcast(new Intent(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
				.putExtra(NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_ID, id)
				.putExtra(NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_STATUS, status));
	}

	synchronized boolean change(String id, AutomaticZenRule changed, String pkg) {
		check(changed);
		Objects.requireNonNull(id, "id is null");
		ZenRule rule = config.automaticRules.get(id);
		if (rule == null)
			throw new IllegalArgumentException("Rule doesn't exist");
		boolean wasEnabled = rule.enabled;
		fill(rule, changed, pkg);
		update();
		if (wasEnabled != rule.enabled)
			status(id, rule.enabled ? NotificationManager.AUTOMATIC_RULE_STATUS_ENABLED : NotificationManager.AUTOMATIC_RULE_STATUS_DISABLED);
		return true;
	}

	synchronized AutomaticZenRule get(String id) {
		ZenRule rule = config.automaticRules.get(id);
		if (rule == null)
			return null;
		AutomaticZenRule result = new AutomaticZenRule(rule.name, rule.component, rule.configurationActivity, rule.conditionId, rule.zenPolicy,
				NotificationManager.zenModeToInterruptionFilter(rule.zenMode), rule.enabled, rule.creationTime);
		result.setPackageName(rule.pkg);
		return result;
	}

	synchronized List<ZenRule> rules() {
		return new ArrayList<>(config.automaticRules.values());
	}

	synchronized boolean remove(String id) {
		if (config.automaticRules.remove(id) == null)
			return false;
		update();
		status(id, NotificationManager.AUTOMATIC_RULE_STATUS_REMOVED);
		return true;
	}

	synchronized boolean removeAll(String pkg) {
		for (ZenRule rule : rules()) {
			if (pkg.equals(rule.pkg))
				remove(rule.id);
		}
		return true;
	}

	synchronized void setState(String id, Condition condition) {
		ZenRule rule = config.automaticRules.get(id);
		if (rule == null)
			return;
		rule.condition = condition;
		if (rule.snoozing && !rule.isTrueOrUnknown())
			rule.snoozing = false;
		update();
	}

	/** True if the current state keeps this notification silent. */
	synchronized boolean intercepts(Notification notification, NotificationChannel channel) {
		if (mode == Global.ZEN_MODE_OFF)
			return false;
		if (mode == Global.ZEN_MODE_NO_INTERRUPTIONS)
			return true;
		boolean alarm = Notification.CATEGORY_ALARM.equals(notification.category);
		if (mode == Global.ZEN_MODE_ALARMS)
			return !alarm;
		if (channel.canBypassDnd())
			return false;
		int category = 0;
		if (alarm)
			category = Policy.PRIORITY_CATEGORY_ALARMS;
		else if (Notification.CATEGORY_CALL.equals(notification.category))
			category = Policy.PRIORITY_CATEGORY_CALLS;
		else if (Notification.CATEGORY_MESSAGE.equals(notification.category))
			category = Policy.PRIORITY_CATEGORY_MESSAGES;
		else if (Notification.CATEGORY_EVENT.equals(notification.category))
			category = Policy.PRIORITY_CATEGORY_EVENTS;
		else if (Notification.CATEGORY_REMINDER.equals(notification.category))
			category = Policy.PRIORITY_CATEGORY_REMINDERS;
		return (consolidatedPolicy().priorityCategories & category) == 0;
	}
}
