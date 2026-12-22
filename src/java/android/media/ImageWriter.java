package android.media;

import android.view.Surface;

/* No app of the TV gives images to a surface, so only the name is here for ImageUtils. */
public class ImageWriter {
	public static ImageWriter newInstance(Surface surface, int maxImages) {
		throw new UnsupportedOperationException("ImageWriter");
	}
}
