package com.manacommunity.offers.security;

import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.domain.enums.BusinessVerificationStatus;
import com.manacommunity.offers.domain.enums.OfferStatus;
import com.manacommunity.offers.entity.BusinessEntity;
import com.manacommunity.offers.entity.CommunityMarketEventEntity;
import com.manacommunity.offers.entity.CommunityOfferEntity;
import com.manacommunity.offers.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Decides who may act on merchants, deals and market events. A merchant serves many communities,
 * so it belongs to its owner and is overseen by the platform (SUPER_ADMIN), not by the managers
 * of one community. Demands and market events belong to a community and its managers.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommerceAccess {

    private static final Set<BusinessVerificationStatus> TRADING = Set.of(
            BusinessVerificationStatus.VERIFIED, BusinessVerificationStatus.COMMUNITY_PARTNER);

    private final BusinessRepository businessRepository;
    private final CommunityBusinessRepository communityBusinessRepository;
    private final CommunityOfferRepository offerRepository;
    private final OfferClaimRepository claimRepository;
    private final CommunityMarketEventRepository eventRepository;
    private final MarketBoothRepository boothRepository;

    public boolean runsBusiness(UserPrincipal principal, String businessId) {
        return TenantAccessGuard.isSuperAdmin(principal) || businessRepository.findById(businessId)
                .filter(business -> TenantAccessGuard.userId(principal).equals(business.getOwnerUserId()))
                .isPresent();
    }

    /** The merchant's owner, or the platform. */
    public void assertRunsBusiness(UserPrincipal principal, String businessId) {
        BusinessEntity business = business(businessId);
        if (!TenantAccessGuard.isSuperAdmin(principal)
                && !TenantAccessGuard.userId(principal).equals(business.getOwnerUserId())) {
            throw new UnauthorizedActionException("Access denied: only the owner of this business can do this");
        }
    }

    /** As {@link #assertRunsBusiness}, and the merchant has passed verification. */
    public void assertTrades(UserPrincipal principal, String businessId) {
        assertRunsBusiness(principal, businessId);
        if (!TenantAccessGuard.isSuperAdmin(principal) && !TRADING.contains(business(businessId).getVerificationStatus())) {
            throw new IllegalStateException("This business has not been verified yet.");
        }
    }

    /**
     * The communities a new deal or coupon reaches. Owners reach their own community and those the
     * merchant is approved in. Null means every community, which only the platform may choose.
     */
    public List<Long> targetCommunities(UserPrincipal principal, String businessId, List<Long> requested) {
        boolean named = requested != null && !requested.isEmpty();
        if (TenantAccessGuard.isSuperAdmin(principal)) {
            return named ? requested : null;
        }
        Long own = TenantAccessGuard.ownCommunityId(principal);
        if (!named) {
            return List.of(own);
        }
        for (Long communityId : requested) {
            boolean approved = own.equals(communityId) || communityBusinessRepository
                    .findByBusinessIdAndCommunityId(businessId, communityId)
                    .filter(link -> TRADING.contains(link.getStatus())).isPresent();
            if (!approved) {
                throw new UnauthorizedActionException("Access denied: this business is not approved in community " + communityId);
            }
        }
        return requested;
    }

    /** Published deals of the caller's community; everything for whoever runs the merchant. */
    public CommunityOfferEntity visibleOffer(UserPrincipal principal, String offerId) {
        CommunityOfferEntity offer = offer(offerId);
        if (runsBusiness(principal, offer.getBusinessId())) {
            return offer;
        }
        boolean reachesCaller = reaches(offer, principal.getCommunityId());
        if (!reachesCaller || (offer.getStatus() != OfferStatus.PUBLISHED && !TenantAccessGuard.isManager(principal))) {
            throw new UnauthorizedActionException("Access denied: this offer is not available in your community");
        }
        return offer;
    }

    /** A community's managers decide on deals made for their community alone. */
    public void assertModeratesOffer(UserPrincipal principal, String offerId) {
        CommunityOfferEntity offer = offer(offerId);
        if (TenantAccessGuard.isSuperAdmin(principal)) return;
        List<Long> targets = targetsOf(offer);
        if (targets == null || targets.size() != 1) {
            throw new UnauthorizedActionException("Access denied: this offer is not limited to your community");
        }
        TenantAccessGuard.assertManagerOf(principal, targets.get(0));
    }

    public CommunityMarketEventEntity event(UserPrincipal principal, String eventId) {
        CommunityMarketEventEntity event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Market event not found: " + eventId));
        TenantAccessGuard.assertSameCommunity(principal, event.getCommunityId());
        return event;
    }

    /** A trading merchant may apply for events in its owner's community and those it is approved in. */
    public void assertMayExhibit(UserPrincipal principal, String businessId, String eventId) {
        assertTrades(principal, businessId);
        CommunityMarketEventEntity event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Market event not found: " + eventId));
        targetCommunities(principal, businessId, List.of(event.getCommunityId()));
    }

    public void assertManagesBooth(UserPrincipal principal, String boothId) {
        String eventId = boothRepository.findById(boothId)
                .orElseThrow(() -> new IllegalArgumentException("Booth not found: " + boothId)).getMarketEventId();
        TenantAccessGuard.assertManagerOf(principal, event(principal, eventId).getCommunityId());
    }

    /** False for an unknown code too, so that codes cannot be probed. */
    public boolean mayRedeem(UserPrincipal principal, String redemptionCode) {
        return TenantAccessGuard.isSuperAdmin(principal) || claimRepository.findByRedemptionCode(redemptionCode)
                .filter(claim -> runsBusiness(principal, claim.getBusinessId())).isPresent();
    }

    public static boolean reaches(CommunityOfferEntity offer, Long communityId) {
        List<Long> targets = targetsOf(offer);
        return targets == null || (communityId != null && targets.contains(communityId));
    }

    /** Null means every community; an empty list means none. */
    public static List<Long> targetsOf(CommunityOfferEntity offer) {
        if (offer.getTargetCommunityIds() == null) return null;
        return Arrays.stream(offer.getTargetCommunityIds().split(","))
                .map(String::trim).filter(id -> !id.isEmpty()).map(Long::valueOf).toList();
    }

    private BusinessEntity business(String businessId) {
        return businessRepository.findById(businessId)
                .orElseThrow(() -> new IllegalArgumentException("Business not found: " + businessId));
    }

    private CommunityOfferEntity offer(String offerId) {
        return offerRepository.findById(offerId)
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + offerId));
    }
}
