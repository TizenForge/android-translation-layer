package android.atl;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IContentProvider;

// All providers are in this process, so a provider has no reference count and cannot die.
public final class AtlContentResolver extends ContentResolver {
	public AtlContentResolver(Context context) {
		super(context);
	}

	@Override
	protected IContentProvider acquireProvider(Context context, String authority) {
		ContentProvider provider = AtlContentProviders.get(ContentProvider.getAuthorityWithoutUserId(authority));
		return provider != null ? provider.getIContentProvider() : null;
	}

	@Override
	protected IContentProvider acquireUnstableProvider(Context context, String authority) {
		return acquireProvider(context, authority);
	}

	@Override
	public boolean releaseProvider(IContentProvider provider) {
		return true;
	}

	@Override
	public boolean releaseUnstableProvider(IContentProvider provider) {
		return true;
	}

	@Override
	public void unstableProviderDied(IContentProvider provider) {}
}
