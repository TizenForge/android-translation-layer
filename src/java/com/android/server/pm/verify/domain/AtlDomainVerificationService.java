package com.android.server.pm.verify.domain;

import android.content.pm.verify.domain.DomainOwner;
import android.content.pm.verify.domain.DomainSet;
import android.content.pm.verify.domain.DomainVerificationInfo;
import android.content.pm.verify.domain.DomainVerificationManager;
import android.content.pm.verify.domain.DomainVerificationUserState;
import android.content.pm.verify.domain.IDomainVerificationManager;
import android.os.UserHandle;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/* ATL verifies no app links, so no app owns a web domain. Apps then open their links as unverified links. */
public final class AtlDomainVerificationService extends IDomainVerificationManager.Stub {
	@Override
	public List<String> queryValidVerificationPackageNames() {
		return Collections.emptyList();
	}

	@Override
	public DomainVerificationInfo getDomainVerificationInfo(String packageName) {
		return null;
	}

	@Override
	public DomainVerificationUserState getDomainVerificationUserState(String packageName, int userId) {
		UUID identifier = UUID.nameUUIDFromBytes(packageName.getBytes(StandardCharsets.UTF_8));
		return new DomainVerificationUserState(identifier, packageName, UserHandle.of(userId), true, Collections.emptyMap());
	}

	@Override
	public List<DomainOwner> getOwnersForDomain(String domain, int userId) {
		return Collections.emptyList();
	}

	@Override
	public int setDomainVerificationStatus(String domainSetId, DomainSet domains, int state) {
		return DomainVerificationManager.ERROR_DOMAIN_SET_ID_INVALID;
	}

	@Override
	public void setDomainVerificationLinkHandlingAllowed(String packageName, boolean allowed, int userId) {
	}

	@Override
	public int setDomainVerificationUserSelection(String domainSetId, DomainSet domains, boolean enabled, int userId) {
		return DomainVerificationManager.ERROR_DOMAIN_SET_ID_INVALID;
	}
}
