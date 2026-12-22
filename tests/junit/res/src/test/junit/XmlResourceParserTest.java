package test.junit;

import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.util.TypedValue;
import java.io.FileNotFoundException;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

public class XmlResourceParserTest extends ResourceTestCase {
	private static final String ANDROID = "http://schemas.android.com/apk/res/android";
	private static final String APP = "http://example.com/app";
	private static final int[] TEXT = {android.R.attr.text};

	private interface Getter {
		Object get(XmlResourceParser parser);
	}

	private static final Getter[] ATTRIBUTE_GETTERS = {
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getLineNumber();
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeName(0);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeNamespace(0);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeValue(0);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeValue(null, "a");
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeNameResource(0);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeIntValue(0, 7);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeIntValue(null, "n", 7);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeBooleanValue(0, true);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getAttributeResourceValue(0, 7);
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getIdAttribute();
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getClassAttribute();
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getStyleAttribute();
			}
		},
		new Getter() {
			@Override
			public Object get(XmlResourceParser parser) {
				return parser.getPositionDescription();
			}
		},
	};

	private XmlResourceParser open(String name) {
		return resources().getXml(id("xml", name));
	}

	private static XmlResourceParser toRoot(XmlResourceParser parser) throws Exception {
		while (parser.next() != XmlPullParser.START_TAG)
			;
		return parser;
	}

	private String text(XmlResourceParser parser) {
		TypedArray array = context().getTheme().obtainStyledAttributes(parser, TEXT, 0, 0);
		String text = array.getString(0);
		array.recycle();
		return text;
	}

	private static void assertHasNoAttributes(XmlResourceParser parser) {
		for (int i = 0; i < ATTRIBUTE_GETTERS.length; i++) {
			try {
				ATTRIBUTE_GETTERS[i].get(parser);
				fail("getter " + i);
			} catch (NullPointerException expected) {
			}
		}
	}

	private void assertFinished(XmlResourceParser parser) throws Exception {
		assertNull(parser.getName());
		assertNull(parser.getText());
		assertEquals("", parser.getNamespace());
		assertEquals(-1, parser.getColumnNumber());
		assertHasNoAttributes(parser);
		assertEquals(XmlPullParser.END_DOCUMENT, parser.next());
		assertNull(text(parser));
	}

	public void testParserReportsEachEvent() throws Exception {
		XmlResourceParser parser = open("doc");
		StringBuilder events = new StringBuilder();
		int event;
		do {
			event = parser.next();
			events.append(event).append(' ');
		} while (event != XmlPullParser.END_DOCUMENT);
		assertEquals("0 2 2 3 3 1 ", events.toString());
	}

	public void testParserReadsTheAttributesOfAnElement() throws Exception {
		XmlResourceParser parser = toRoot(open("doc"));
		assertEquals("root", parser.getName());
		assertEquals(5, parser.getAttributeCount());
		assertEquals("hello", parser.getAttributeValue(null, "a"));
		assertEquals("cls", parser.getClassAttribute());
		assertNull(parser.getIdAttribute());
		parser.close();
	}

	public void testParserHasNoElementAfterTheEnd() throws Exception {
		XmlResourceParser parser = open("doc");
		while (parser.next() != XmlPullParser.END_DOCUMENT)
			;
		assertEquals(0, parser.getDepth());
		assertEquals(XmlPullParser.END_DOCUMENT, parser.getEventType());
		assertEquals(-1, parser.getAttributeCount());
		assertFinished(parser);
	}

	public void testParserHasNoElementAfterClose() throws Exception {
		XmlResourceParser parser = toRoot(open("doc"));
		parser.close();
		assertEquals(1, parser.getDepth());
		assertEquals(XmlPullParser.START_TAG, parser.getEventType());
		try {
			parser.getAttributeCount();
			fail();
		} catch (NullPointerException expected) {
		}
		assertFinished(parser);
		parser.close();
	}

	public void testNamespacesAndText() throws Exception {
		XmlResourceParser parser = toRoot(open("text"));
		assertEquals("", parser.getNamespace());
		assertEquals(ANDROID, parser.getAttributeNamespace(0));
		assertEquals("text", parser.getAttributeName(0));
		assertEquals(APP, parser.getAttributeNamespace(1));
		assertEquals("k", parser.getAttributeName(1));
		parser.require(XmlPullParser.START_TAG, "", "root");
		try {
			parser.require(XmlPullParser.START_TAG, APP, "root");
			fail();
		} catch (XmlPullParserException expected) {
		}
		parser.next();
		assertEquals("item", parser.getName());
		assertEquals(XmlPullParser.TEXT, parser.next());
		assertEquals("hello text", parser.getText());
		int[] range = new int[2];
		assertEquals("hello text", new String(parser.getTextCharacters(range)));
		assertEquals(0, range[0]);
		assertEquals(10, range[1]);
		parser.next();
		assertNull(parser.getText());
		parser.next();
		parser.require(XmlPullParser.START_TAG, APP, "el");
		assertEquals("body", parser.nextText());
		assertEquals(XmlPullParser.END_TAG, parser.getEventType());
		parser.close();
	}

	public void testStyleAttributeIsAStyleOrAnAttribute() throws Exception {
		XmlResourceParser parser = toRoot(open("styled"));
		assertEquals(0, parser.getStyleAttribute());
		parser.nextTag();
		assertEquals(0, parser.getStyleAttribute());
		parser.nextTag();
		parser.nextTag();
		assertEquals(id("style", "Plain"), parser.getStyleAttribute());
		parser.nextTag();
		parser.nextTag();
		assertEquals(android.R.attr.buttonStyle, parser.getStyleAttribute());
		parser.close();
	}

	public void testTypedArrayKeepsItsStringAfterTheParserCloses() throws Exception {
		XmlResourceParser parser = toRoot(open("doc"));
		TypedArray array = context().getTheme().obtainStyledAttributes(parser, TEXT, 0, 0);
		parser.close();
		assertEquals("pooled", array.getString(0));
		assertEquals("pooled", array.getText(0).toString());
		assertEquals("pooled", array.peekValue(0).string.toString());
		TypedValue value = new TypedValue();
		assertTrue(array.getValue(0, value));
		assertEquals("pooled", value.string.toString());
		array.recycle();

		parser = toRoot(open("doc"));
		array = resources().obtainAttributes(parser, TEXT);
		parser.close();
		assertEquals("pooled", array.getString(0));
		array.recycle();
	}

	public void testTypedArrayOfAnAssetParserKeepsOnlyAReadString() throws Exception {
		XmlResourceParser parser = toRoot(context().getAssets().openXmlResourceParser("res/xml/doc.xml"));
		TypedArray array = context().getTheme().obtainStyledAttributes(parser, TEXT, 0, 0);
		assertEquals("pooled", array.getString(0));
		parser.close();
		assertEquals("pooled", array.getString(0));
		array.recycle();

		parser = toRoot(context().getAssets().openXmlResourceParser("res/xml/doc.xml"));
		array = context().getTheme().obtainStyledAttributes(parser, TEXT, 0, 0);
		parser.close();
		try {
			array.getString(0);
			fail();
		} catch (IndexOutOfBoundsException expected) {
		}
		array.recycle();
	}

	public void testAssetParserRefusesAMissingFileAndATextFile() throws Exception {
		String[] paths = {"res/xml/missing.xml", "res/raw/text.txt"};
		for (String path : paths) {
			try {
				context().getAssets().openXmlResourceParser(path);
				fail(path);
			} catch (FileNotFoundException expected) {
			}
		}
	}
}
