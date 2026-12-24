package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.domain.enums.BusinessVerificationStatus;
import com.manacommunity.offers.domain.enums.OfferStatus;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.service.BusinessService;
import com.manacommunity.offers.service.CommerceAnalyticsService;
import com.manacommunity.offers.service.CommunityOfferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/offers/admin")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CommerceAdminController {

    private final CommerceAnalyticsService analyticsService;
    private final CommunityOfferService offerService;
    private final BusinessService businessService;
    private final CommerceAccess access;

    @GetMapping("/analytics")
    public ResponseEntity<CommerceAnalyticsDto> getAnalytics(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long target = TenantAccessGuard.resolveCommunityId(principal, communityId);
        TenantAccessGuard.assertManagerOf(principal, target);
        return ResponseEntity.ok(analyticsService.getCommunityCommerceAnalytics(target));
    }

    @GetMapping("/campaign-analytics")
    public ResponseEntity<List<CampaignAnalyticsDto>> getAllCampaignAnalytics(
            @AuthenticationPrincipal UserPrincipal principal) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(analyticsService.getAllCampaignAnalytics());
    }

    @PostMapping("/deals/{id}/status")
    public ResponseEntity<OfferResponseDto> updateDealStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam OfferStatus status,
            @RequestParam(required = false) String rejectionReason) {
        access.assertModeratesOffer(principal, id);
        return ResponseEntity.ok(offerService.updateOfferStatus(id, status, TenantAccessGuard.userId(principal), rejectionReason));
    }

    @PostMapping("/businesses/{id}/status")
    public ResponseEntity<BusinessResponseDto> updateBusinessStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam BusinessVerificationStatus status) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(businessService.updateVerificationStatus(id, status, TenantAccessGuard.userId(principal)));
    }

    @PostMapping("/businesses/{id}/verify")
    public ResponseEntity<BusinessResponseDto> verifyMerchant(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody VerifyMerchantRequest req) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(businessService.verifyMerchant(id, TenantAccessGuard.userId(principal), req));
    }

    @GetMapping("/businesses/pending-verification")
    public ResponseEntity<List<BusinessResponseDto>> getPendingVerifications(
            @AuthenticationPrincipal UserPrincipal principal) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(businessService.getPendingVerificationBusinesses());
    }

    @PostMapping("/maintenance/expire-outdated")
    public ResponseEntity<Map<String, Object>> expireOutdatedRecords(
            @AuthenticationPrincipal UserPrincipal principal) {
        TenantAccessGuard.assertSuperAdmin(principal);
        int expiredCount = offerService.expireOutdatedRecords();
        return ResponseEntity.ok(Map.of(
                "message", "Expired outdated records successfully",
                "expiredCount", expiredCount
        ));
    }
}
