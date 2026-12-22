package test.junit;

import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.test.InstrumentationTestCase;

public class ParcelTest extends InstrumentationTestCase {
	private static <T extends Parcelable> T copy(T value, Parcelable.Creator<T> creator) {
		Parcel parcel = Parcel.obtain();
		try {
			value.writeToParcel(parcel, 0);
			int size = parcel.dataPosition();
			parcel.setDataPosition(0);
			T result = creator.createFromParcel(parcel);
			assertEquals(size, parcel.dataPosition());
			return result;
		} finally {
			parcel.recycle();
		}
	}

	public void testIntentKeepsAllParts() {
		Intent intent = new Intent("test.ACTION", Uri.parse("content://test/1"));
		intent.setComponent(new ComponentName("test.pkg", "test.pkg.Main"));
		intent.addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		intent.putExtra("text", "value").putExtra("number", 7);
		intent.setSourceBounds(new Rect(1, 2, 3, 4));
		intent.setIdentifier("id");
		Intent result = copy(intent, Intent.CREATOR);
		assertTrue(intent.filterEquals(result));
		assertEquals("id", result.getIdentifier());
		assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, result.getFlags());
		assertEquals("value", result.getStringExtra("text"));
		assertEquals(7, result.getIntExtra("number", 0));
		assertEquals(new Rect(1, 2, 3, 4), result.getSourceBounds());
		assertTrue(result.hasCategory(Intent.CATEGORY_LAUNCHER));
	}

	public void testClipDataKeepsItemsAndLabel() {
		ClipData clip = new ClipData("label", new String[] {"text/plain", "text/html"}, new ClipData.Item("one", "<b>one</b>"));
		clip.addItem(new ClipData.Item(Uri.parse("content://test/2")));
		ClipData result = copy(clip, ClipData.CREATOR);
		ClipDescription description = result.getDescription();
		assertEquals("label", description.getLabel().toString());
		assertEquals(2, description.getMimeTypeCount());
		assertTrue(description.hasMimeType("text/*"));
		assertEquals(2, result.getItemCount());
		assertEquals("<b>one</b>", result.getItemAt(0).getHtmlText());
		assertEquals(Uri.parse("content://test/2"), result.getItemAt(1).getUri());
	}

	public void testIconKeepsTheBitmap() {
		Bitmap bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
		bitmap.setPixel(2, 1, 0xff336699);
		Icon icon = copy(Icon.createWithBitmap(bitmap), Icon.CREATOR);
		assertEquals(Icon.TYPE_BITMAP, icon.getType());
		Icon resource = copy(Icon.createWithResource("test.pkg", 12), Icon.CREATOR);
		assertEquals(Icon.TYPE_RESOURCE, resource.getType());
		assertEquals(12, resource.getResId());
		assertEquals("test.pkg", resource.getResPackage());
	}

	public void testSmallValues() {
		ComponentName name = new ComponentName("test.pkg", ".Main");
		assertEquals(name, copy(name, ComponentName.CREATOR));
		assertEquals(new Rect(-1, 2, -3, 4), copy(new Rect(-1, 2, -3, 4), Rect.CREATOR));
		ColorStateList colors = new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {0xffff0000, 0xff00ff00});
		ColorStateList result = copy(colors, ColorStateList.CREATOR);
		assertEquals(0xffff0000, result.getColorForState(new int[] {android.R.attr.state_focused}, 0));
		assertEquals(0xff00ff00, result.getDefaultColor());
	}

	public void testPendingIntentIsEqualAfterACopy() {
		PendingIntent pending = PendingIntent.getBroadcast(getInstrumentation().getTargetContext(), 5, new Intent("test.PENDING"), PendingIntent.FLAG_IMMUTABLE);
		assertEquals(pending, copy(pending, PendingIntent.CREATOR));
		pending.cancel();
	}

	public void testNullParcelable() {
		Parcel parcel = Parcel.obtain();
		parcel.writeParcelable(null, 0);
		parcel.writeTypedObject(new Rect(1, 1, 2, 2), 0);
		parcel.writeTypedObject((Rect)null, 0);
		parcel.setDataPosition(0);
		assertNull(parcel.readParcelable(getClass().getClassLoader()));
		assertEquals(new Rect(1, 1, 2, 2), parcel.readTypedObject(Rect.CREATOR));
		assertNull(parcel.readTypedObject(Rect.CREATOR));
		parcel.recycle();
	}
}
