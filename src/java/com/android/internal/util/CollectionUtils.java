/* Copyright (C) 2017 The Android Open Source Project */
package com.android.internal.util;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class CollectionUtils {
	private CollectionUtils() {}

	public static boolean isEmpty(Collection<?> cur) {
		return size(cur) == 0;
	}

	public static int size(Collection<?> cur) {
		return cur != null ? cur.size() : 0;
	}

	public static <T> List<T> emptyIfNull(List<T> cur) {
		return cur == null ? Collections.emptyList() : cur;
	}
}
