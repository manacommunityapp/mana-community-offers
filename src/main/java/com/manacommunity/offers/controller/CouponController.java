package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.service.CouponService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/offers/coupons")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CouponController {

    private final CouponService couponService;
    private final CommerceAccess access;

    @PostMapping
    public ResponseEntity<CouponDto> createCoupon(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateCouponRequest req) {
        Long communityId;
        if (req.getBusinessId() != null && !req.getBusinessId().isBlank()) {
            access.assertTrades(principal, req.getBusinessId());
            List<Long> targets = access.targetCommunities(principal, req.getBusinessId(),
                    req.getCommunityId() == null ? null : List.of(req.getCommunityId()));
            communityId = targets == null ? null : targets.get(0);
        } else {
            communityId = TenantAccessGuard.resolveCommunityId(principal, req.getCommunityId());
            TenantAccessGuard.assertManagerOf(principal, communityId);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(
                couponService.createCoupon(TenantAccessGuard.userId(principal), communityId, req));
    }

    @GetMapping
    public ResponseEntity<List<CouponDto>> getCoupons(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String businessId) {
        return ResponseEntity.ok(couponService.getActiveCoupons(businessId,
                TenantAccessGuard.resolveCommunityId(principal, communityId)));
    }

    @PostMapping("/validate")
    public ResponseEntity<CouponValidationResponse> validateCoupon(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ValidateCouponRequest req) {
        return ResponseEntity.ok(couponService.validateCoupon(
                TenantAccessGuard.userId(principal), TenantAccessGuard.ownCommunityId(principal), req));
    }

    @PostMapping("/apply")
    public ResponseEntity<CouponValidationResponse> applyCoupon(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ValidateCouponRequest req) {
        return ResponseEntity.ok(couponService.applyCoupon(
                TenantAccessGuard.userId(principal), TenantAccessGuard.ownCommunityId(principal), req));
    }
}
