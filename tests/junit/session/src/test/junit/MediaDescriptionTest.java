package test.junit;

import android.graphics.Bitmap;
import android.media.MediaDescription;
import android.net.Uri;
import android.os.Bundle;

import junit.framework.TestCase;

public class MediaDescriptionTest extends TestCase {
	public void testBuilderKeepsEachValue() {
		Bitmap icon = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888);
		Bundle extras = new Bundle();
		extras.putString("extra", "value");
		MediaDescription description = new MediaDescription.Builder().setMediaId("id").setTitle("title").setSubtitle("subtitle").setDescription("description")
				.setIconUri(Uri.parse("content://a/icon")).setMediaUri(Uri.parse("http://b/media")).setIconBitmap(icon).setExtras(extras).build();
		assertEquals("id", description.getMediaId());
		assertEquals("title", description.getTitle());
		assertEquals("subtitle", description.getSubtitle());
		assertEquals("description", description.getDescription());
		assertEquals(Uri.parse("content://a/icon"), description.getIconUri());
		assertEquals(Uri.parse("http://b/media"), description.getMediaUri());
		assertSame(icon, description.getIconBitmap());
		assertEquals("value", description.getExtras().getString("extra"));
	}

	public void testEmptyDescriptionHasNoValues() {
		MediaDescription description = new MediaDescription.Builder().build();
		assertNull(description.getMediaId());
		assertNull(description.getTitle());
		assertNull(description.getSubtitle());
		assertNull(description.getDescription());
		assertNull(description.getIconUri());
		assertNull(description.getMediaUri());
		assertNull(description.getIconBitmap());
		assertNull(description.getExtras());
	}
}
