package android.media;

/** ContextImpl makes the managers, so this class only gives the services. */
public class MediaFrameworkPlatformInitializer {
	private MediaFrameworkPlatformInitializer() {}

	public static MediaServiceManager getMediaServiceManager() {
		return new MediaServiceManager();
	}
}
