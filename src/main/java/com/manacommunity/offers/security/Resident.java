package com.manacommunity.offers.security;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;

/** The signed-in person acting as a member of their community, as stated by their token. */
public record Resident(Long userId, Long communityId, String name, String unitNumber) {

    public static Resident of(UserPrincipal principal) {
        Long userId = TenantAccessGuard.userId(principal);
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        String name = principal.getUser() != null ? principal.getUser().getFullName() : null;
        String unit = principal.getUser() != null ? principal.getUser().getFlatNo() : null;
        return new Resident(userId, communityId, name == null || name.isBlank() ? "Resident " + userId : name, unit);
    }
}
