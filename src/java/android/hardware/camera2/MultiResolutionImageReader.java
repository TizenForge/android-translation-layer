package android.hardware.camera2;

import android.media.ImageReader;

/* There is no camera, so no ImageReader has such a parent. */
public class MultiResolutionImageReader {
	public void flushOther(ImageReader reader) {}
}
