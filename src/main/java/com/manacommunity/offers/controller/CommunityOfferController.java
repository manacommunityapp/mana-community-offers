package com.manacommunity.offers.controller;

import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import com.manacommunity.offers.security.Resident;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.service.CommunityOfferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/offers/deals", "/api/offers"})
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CommunityOfferController {

    private final CommunityOfferService offerService;
    private final CommerceAccess access;

    @GetMapping
    public ResponseEntity<List<OfferResponseDto>> getOffers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String search) {

        Long target = TenantAccessGuard.resolveCommunityId(principal, communityId);
        if (search != null && !search.isBlank()) {
            return ResponseEntity.ok(publicViews(offerService.searchOffers(target, search.trim())));
        }
        if (categoryId != null && !categoryId.isBlank()) {
            return ResponseEntity.ok(publicViews(offerService.getOffersByCategory(target, categoryId)));
        }
        return ResponseEntity.ok(publicViews(offerService.getOffersForCommunity(target)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OfferResponseDto> getOfferById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        boolean runs = access.runsBusiness(principal, access.visibleOffer(principal, id).getBusinessId());
        OfferResponseDto offer = offerService.getOfferById(id);
        return ResponseEntity.ok(runs ? offer : publicView(offer));
    }

    @PostMapping
    public ResponseEntity<OfferResponseDto> createOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateOfferRequest req) {
        access.assertTrades(principal, req.getBusinessId());
        if (!TenantAccessGuard.isSuperAdmin(principal)) {
            // The platform sets its own commission and picks what is featured.
            req.setCommissionRateOverridePct(null);
            req.setFeatured(false);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(offerService.createOffer(
                access.targetCommunities(principal, req.getBusinessId(), req.getTargetCommunityIds()), req));
    }

    @PostMapping("/claim")
    public ResponseEntity<ClaimResponseDto> claimOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ClaimOfferRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(offerService.claimOffer(Resident.of(principal), req));
    }

    @PostMapping("/{offerId}/claim")
    public ResponseEntity<ClaimResponseDto> claimOfferByPath(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String offerId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(offerService.claimOffer(Resident.of(principal), ClaimOfferRequest.builder().offerId(offerId).build()));
    }

    @PostMapping("/redeem")
    public ResponseEntity<ClaimResponseDto> redeemOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody RedeemOfferRequest req) {
        assertMayRedeem(principal, offerService.redemptionCodeOf(req));
        return ResponseEntity.ok(offerService.redeemOffer(req));
    }

    @PostMapping("/claims/{claimId}/redeem")
    public ResponseEntity<ClaimResponseDto> redeemOfferByClaimId(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String claimId,
            @RequestBody(required = false) RedeemOfferRequest req) {
        assertMayRedeem(principal, offerService.findRedemptionCodeByClaimId(claimId));
        return ResponseEntity.ok(offerService.redeemOfferByClaimId(claimId, req));
    }

    @PostMapping("/qr/verify")
    public ResponseEntity<QrVerificationResponse> verifyQr(@AuthenticationPrincipal UserPrincipal principal,
                                                          @RequestParam(required = false) String code,
                                                          @RequestBody(required = false) RedeemOfferRequest req) {
        String token = code;
        if ((token == null || token.isBlank()) && req != null) {
            token = req.getQrPayload() != null && !req.getQrPayload().isBlank() ? req.getQrPayload() : req.getRedemptionCode();
        }
        assertMayRedeem(principal, offerService.extractRedemptionCode(token));
        return ResponseEntity.ok(offerService.verifyQr(token));
    }

    @GetMapping("/{id}/analytics")
    public ResponseEntity<CampaignAnalyticsDto> getDealAnalytics(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        access.assertRunsBusiness(principal, access.visibleOffer(principal, id).getBusinessId());
        return ResponseEntity.ok(offerService.getCampaignAnalytics(id));
    }

    @GetMapping("/my-claims")
    public ResponseEntity<List<ClaimResponseDto>> getMyClaims(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(offerService.getResidentClaims(TenantAccessGuard.userId(principal)));
    }

    /** Vouchers are checked and redeemed at the merchant's till, not by the resident holding one. */
    private void assertMayRedeem(UserPrincipal principal, String redemptionCode) {
        if (!access.mayRedeem(principal, redemptionCode)) {
            throw new UnauthorizedActionException("Access denied: this is not a voucher of your business");
        }
    }

    private static List<OfferResponseDto> publicViews(List<OfferResponseDto> offers) {
        return offers.stream().map(CommunityOfferController::publicView).toList();
    }

    /** Without the commission agreed between merchant and platform. */
    private static OfferResponseDto publicView(OfferResponseDto offer) {
        offer.setCommissionRateOverridePct(null);
        return offer;
    }
}
