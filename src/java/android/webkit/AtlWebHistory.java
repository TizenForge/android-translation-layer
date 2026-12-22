package android.webkit;

import android.graphics.Bitmap;
import android.os.Bundle;

/* The pages of a WebView, in the order of the engine. */
final class AtlWebHistory extends WebBackForwardList {
	private static final String KEY = "WEBVIEW_ATL_HISTORY";

	// Three strings for each page: the URL, the URL before the redirects and the title.
	private final String[] pages;
	private final int current;

	AtlWebHistory(String[] pages, int current) {
		this.pages = pages;
		this.current = current;
	}

	void save(Bundle state) {
		state.putStringArray(KEY, pages);
		state.putInt(KEY + "_CURRENT", current);
	}

	static AtlWebHistory restore(Bundle state) {
		String[] pages = state.getStringArray(KEY);
		return pages == null || pages.length == 0 ? null : new AtlWebHistory(pages, state.getInt(KEY + "_CURRENT"));
	}

	@Override
	public WebHistoryItem getCurrentItem() {
		return getItemAtIndex(current);
	}

	@Override
	public int getCurrentIndex() {
		return current;
	}

	@Override
	public WebHistoryItem getItemAtIndex(int index) {
		return index < 0 || index >= getSize() ? null : new Item(index);
	}

	@Override
	public int getSize() {
		return pages.length / 3;
	}

	// The list does not change.
	@Override
	protected WebBackForwardList clone() {
		return this;
	}

	private final class Item extends WebHistoryItem {
		private final int index;

		Item(int index) {
			this.index = index;
		}

		@Override
		public int getId() {
			return index;
		}

		@Override
		public String getUrl() {
			return pages[index * 3].replace("android-asset:///assets/", "file:///android_asset/");
		}

		@Override
		public String getOriginalUrl() {
			return pages[index * 3 + 1].replace("android-asset:///assets/", "file:///android_asset/");
		}

		@Override
		public String getTitle() {
			return pages[index * 3 + 2];
		}

		@Override
		public Bitmap getFavicon() {
			return null;
		}

		@Override
		protected WebHistoryItem clone() {
			return this;
		}
	}
}
