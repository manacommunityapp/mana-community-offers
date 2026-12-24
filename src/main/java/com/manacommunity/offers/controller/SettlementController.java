package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.service.CommissionSettlementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/offers/settlements")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class SettlementController {

    private final CommissionSettlementService settlementService;
    private final CommerceAccess access;

    @PostMapping("/generate")
    public ResponseEntity<List<SettlementBatchDto>> generateSettlements(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) GenerateSettlementRequest req) {
        TenantAccessGuard.assertSuperAdmin(principal);
        GenerateSettlementRequest request = req != null ? req : GenerateSettlementRequest.builder().build();
        return ResponseEntity.status(HttpStatus.CREATED).body(settlementService.generateSettlements(request));
    }

    @PostMapping("/{id}/process")
    public ResponseEntity<SettlementBatchDto> processSettlement(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody ProcessSettlementRequest req) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(settlementService.processSettlement(id, TenantAccessGuard.userId(principal), req));
    }

    @GetMapping
    public ResponseEntity<List<SettlementBatchDto>> getAllSettlements(
            @AuthenticationPrincipal UserPrincipal principal) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(settlementService.getAllSettlements());
    }

    @GetMapping("/{id}")
    public ResponseEntity<SettlementBatchDto> getSettlementById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        SettlementBatchDto settlement = settlementService.getSettlementById(id);
        access.assertRunsBusiness(principal, settlement.getBusinessId());
        return ResponseEntity.ok(settlement);
    }

    @GetMapping("/business/{businessId}")
    public ResponseEntity<List<SettlementBatchDto>> getSettlementsForBusiness(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String businessId) {
        access.assertRunsBusiness(principal, businessId);
        return ResponseEntity.ok(settlementService.getSettlementsForBusiness(businessId));
    }

    @GetMapping("/commissions")
    public ResponseEntity<List<CommissionRecordDto>> getAllCommissions(
            @AuthenticationPrincipal UserPrincipal principal) {
        TenantAccessGuard.assertSuperAdmin(principal);
        return ResponseEntity.ok(settlementService.getAllCommissions());
    }

    @GetMapping("/commissions/business/{businessId}")
    public ResponseEntity<List<CommissionRecordDto>> getCommissionsForBusiness(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String businessId) {
        access.assertRunsBusiness(principal, businessId);
        return ResponseEntity.ok(settlementService.getCommissionsForBusiness(businessId));
    }
}
