package android.sysprop;

import android.os.SystemProperties;
import java.util.Optional;

public final class DisplayProperties {
	private DisplayProperties() {}

	public static Optional<Boolean> debug_layout() {
		return Optional.of(SystemProperties.getBoolean("debug.layout", false));
	}

	public static Optional<Boolean> debug_force_rtl() {
		return Optional.of(SystemProperties.getBoolean("debug.force_rtl", false));
	}
}
