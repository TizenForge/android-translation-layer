package test.junit;

import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.text.SpannableString;
import android.util.SizeF;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import junit.framework.TestCase;

public class OsParcelTest extends TestCase {
	public static class Item implements Parcelable {
		final int value;

		Item(int value) {
			this.value = value;
		}

		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel out, int flags) {
			out.writeInt(value);
		}

		public static final Parcelable.Creator<Item> CREATOR = new Parcelable.Creator<Item>() {
			@Override
			public Item createFromParcel(Parcel in) {
				return new Item(in.readInt());
			}

			@Override
			public Item[] newArray(int size) {
				return new Item[size];
			}
		};
	}

	private Parcel parcel;

	@Override
	protected void setUp() {
		parcel = Parcel.obtain();
	}

	@Override
	protected void tearDown() {
		parcel.recycle();
	}

	private Object roundTrip(Object value) {
		Parcel copy = Parcel.obtain();
		copy.writeValue(value);
		copy.setDataPosition(0);
		Object read = copy.readValue(getClass().getClassLoader());
		copy.recycle();
		return read;
	}

	public void testLongStringsAreNotCut() {
		for (int length : new int[] {65535, 70000}) {
			char[] chars = new char[length];
			Arrays.fill(chars, 'a');
			parcel.setDataPosition(0);
			parcel.writeString(new String(chars));
			parcel.writeInt(7);
			parcel.setDataPosition(0);
			assertEquals(length, parcel.readString().length());
			assertEquals(7, parcel.readInt());
		}
	}

	public void testNullAndUnicodeStrings() {
		parcel.writeString(null);
		parcel.writeString("\u00e4\u4e2d\ud83d\ude00");
		parcel.setDataPosition(0);
		assertNull(parcel.readString());
		assertEquals("\u00e4\u4e2d\ud83d\ude00", parcel.readString());
	}

	public void testStrongInterfaceIsReadAsItsBinder() {
		final Binder binder = new Binder();
		parcel.writeStrongInterface(new IInterface() {
			@Override
			public IBinder asBinder() {
				return binder;
			}
		});
		parcel.setDataPosition(0);
		assertSame(binder, parcel.readStrongBinder());
	}

	public void testValuesKeepTheirType() {
		Binder binder = new Binder();
		assertSame(binder, roundTrip(binder));
		assertEquals("ab", roundTrip(new SpannableString("ab")).toString());
		assertEquals("cd", roundTrip(new StringBuilder("cd")).toString());
		assertEquals(Integer[].class, roundTrip(new Integer[] {1, 2}).getClass());
		assertEquals("[a, 3]", Arrays.toString((Object[])roundTrip(new Object[] {"a", 3})));
		assertEquals(new SizeF(3f, 4.5f), roundTrip(new SizeF(3f, 4.5f)));
	}

	public void testNullLoaderFindsFrameworkClasses() {
		parcel.writeValue(Uri.parse("http://a/b?c"));
		parcel.setDataPosition(0);
		assertEquals(Uri.parse("http://a/b?c"), parcel.readValue(null));
	}

	public void testAppParcelableInBundleNeedsTheAppLoader() {
		Bundle bundle = new Bundle();
		bundle.putParcelable("p", new Item(5));
		parcel.writeBundle(bundle);
		parcel.setDataPosition(0);
		Bundle read = parcel.readBundle();
		read.setClassLoader(getClass().getClassLoader());
		assertEquals(5, ((Item)read.getParcelable("p")).value);
	}

	public void testBundleAcceptsNullKey() {
		Bundle bundle = new Bundle();
		bundle.putBoolean(null, true);
		assertTrue(bundle.getBoolean(null, false));
	}

	public void testUnmarshallCopiesTheArray() {
		parcel.writeInt(42);
		byte[] bytes = parcel.marshall();
		byte[] array = new byte[bytes.length + 4];
		System.arraycopy(bytes, 0, array, 4, bytes.length);
		byte[] copy = array.clone();
		Parcel other = Parcel.obtain();
		other.unmarshall(array, 4, bytes.length);
		assertEquals(bytes.length, other.dataSize());
		other.setDataPosition(0);
		assertEquals(42, other.readInt());
		other.setDataPosition(0);
		other.writeInt(9);
		other.writeInt(10);
		assertTrue(Arrays.equals(copy, array));
		other.recycle();
	}

	public void testAppendFromMovesTheBinders() {
		Binder first = new Binder();
		Binder second = new Binder();
		Binder own = new Binder();
		Parcel source = Parcel.obtain();
		source.writeInt(5);
		source.writeStrongBinder(first);
		source.writeStrongBinder(second);
		parcel.writeStrongBinder(own);
		parcel.appendFrom(source, 0, source.dataSize());
		parcel.setDataPosition(0);
		assertSame(own, parcel.readStrongBinder());
		assertEquals(5, parcel.readInt());
		assertSame(first, parcel.readStrongBinder());
		assertSame(second, parcel.readStrongBinder());
		Parcel part = Parcel.obtain();
		part.appendFrom(source, 4, source.dataSize() - 4);
		part.setDataPosition(0);
		assertSame(first, part.readStrongBinder());
		assertSame(second, part.readStrongBinder());
		part.recycle();
		source.recycle();
	}

	public void testDescriptorFromDatagramSocketIsACopy() throws Exception {
		FutureTask<Integer> task = new FutureTask<Integer>(new Callable<Integer>() {
			@Override
			public Integer call() throws Exception {
				InetAddress loopback = InetAddress.getByName("127.0.0.1");
				DatagramSocket socket = new DatagramSocket(0, loopback);
				socket.setSoTimeout(5000);
				ParcelFileDescriptor descriptor = ParcelFileDescriptor.fromDatagramSocket(socket);
				assertTrue(descriptor.getFd() >= 0);
				descriptor.close();
				socket.send(new DatagramPacket(new byte[] {1, 2, 3}, 3, loopback, socket.getLocalPort()));
				DatagramPacket in = new DatagramPacket(new byte[8], 8);
				socket.receive(in);
				socket.close();
				return in.getLength();
			}
		});
		new Thread(task).start();
		assertEquals(3, task.get().intValue());
	}

	public void testSizeFRefusesNaN() {
		assertEquals("1.5x2.0", new SizeF(1.5f, 2f).toString());
		assertEquals(new SizeF(1.5f, 2f).hashCode(), new SizeF(1.5f, 2f).hashCode());
		try {
			new SizeF(Float.NaN, 1f);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
