package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.BusinessResponseDto;
import com.manacommunity.offers.dto.RegisterBusinessRequest;
import com.manacommunity.offers.service.BusinessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/offers/businesses")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class BusinessController {

    private final BusinessService businessService;
    private final com.manacommunity.offers.service.CommerceAnalyticsService analyticsService;
    private final CommerceAccess access;

    @GetMapping
    public ResponseEntity<List<BusinessResponseDto>> getAllBusinesses(
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String search) {
        if (search != null && !search.isBlank()) {
            return ResponseEntity.ok(publicViews(businessService.searchBusinesses(search.trim())));
        }
        if (categoryId != null && !categoryId.isBlank()) {
            return ResponseEntity.ok(publicViews(businessService.getBusinessesByCategory(categoryId)));
        }
        return ResponseEntity.ok(publicViews(businessService.getAllBusinesses()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BusinessResponseDto> getBusinessById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        BusinessResponseDto business = businessService.getBusinessById(id);
        return ResponseEntity.ok(access.runsBusiness(principal, id) ? business : BusinessService.publicView(business));
    }

    @PostMapping
    public ResponseEntity<BusinessResponseDto> registerBusiness(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody RegisterBusinessRequest req) {
        // You register your own business; only the platform may register one for somebody else.
        Long owner = req.getOwnerUserId() != null && TenantAccessGuard.isSuperAdmin(principal)
                ? req.getOwnerUserId() : TenantAccessGuard.userId(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(businessService.registerBusiness(owner, req));
    }

    @PostMapping("/{id}/kyc")
    public ResponseEntity<BusinessResponseDto> submitKyc(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody com.manacommunity.offers.dto.MerchantKycRequest req) {
        access.assertRunsBusiness(principal, id);
        return ResponseEntity.ok(businessService.submitKyc(id, req));
    }

    @GetMapping("/{id}/campaign-analytics")
    public ResponseEntity<List<com.manacommunity.offers.dto.CampaignAnalyticsDto>> getBusinessCampaignAnalytics(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        access.assertRunsBusiness(principal, id);
        return ResponseEntity.ok(analyticsService.getBusinessCampaignAnalytics(id));
    }

    private static List<BusinessResponseDto> publicViews(List<BusinessResponseDto> businesses) {
        return businesses.stream().map(BusinessService::publicView).toList();
    }
}
