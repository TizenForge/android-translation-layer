package test.junit;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.test.AndroidTestCase;
import java.nio.ByteBuffer;

public class MediaExtractorTest extends AndroidTestCase {
	private void assertOneTrack(Uri uri) throws Exception {
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(getContext(), uri, null);
			assertEquals(1, extractor.getTrackCount());
		} finally {
			extractor.release();
		}
	}

	public void testReadsAResource() throws Exception {
		assertOneTrack(MediaFiles.resource(getContext(), "aac"));
	}

	public void testReadsAContentProvider() throws Exception {
		assertOneTrack(MediaFiles.provided(getContext(), "aac"));
	}

	public void testFormatHasTheColorsOfAnHdrVideo() throws Exception {
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(MediaFiles.assetFile(getContext(), "hdr10.webm").getPath());
			MediaFormat format = extractor.getTrackFormat(0);
			assertEquals(MediaFormat.COLOR_STANDARD_BT2020, format.getInteger(MediaFormat.KEY_COLOR_STANDARD));
			assertEquals(MediaFormat.COLOR_TRANSFER_ST2084, format.getInteger(MediaFormat.KEY_COLOR_TRANSFER));
			assertEquals(MediaFormat.COLOR_RANGE_LIMITED, format.getInteger(MediaFormat.KEY_COLOR_RANGE));
			ByteBuffer info = format.getByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO);
			StringBuilder hex = new StringBuilder();
			while (info.hasRemaining())
				hex.append(String.format("%02x", info.get()));
			assertEquals("00"
			                 + "488a0839" // red 0.708, 0.292
			                 + "3421aa9b" // green 0.17, 0.797
			                 + "9619fc08" // blue 0.131, 0.046
			                 + "133d4240" // white 0.3127, 0.329
			                 + "e8033200" // 1000 and 0.005 candela per square metre
			                 + "e8039001", // the brightest pixel and the brightest average
			             hex.toString());
		} finally {
			extractor.release();
		}
	}
}
