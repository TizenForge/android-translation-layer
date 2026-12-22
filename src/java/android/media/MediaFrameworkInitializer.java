package android.media;

/** ContextImpl makes the managers, so this class only gives the services. */
public class MediaFrameworkInitializer {
	private MediaFrameworkInitializer() {}

	public static MediaServiceManager getMediaServiceManager() {
		return new MediaServiceManager();
	}
}
