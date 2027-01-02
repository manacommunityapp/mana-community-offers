package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.Resident;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.CreateDemandRequest;
import com.manacommunity.offers.dto.DemandResponseDto;
import com.manacommunity.offers.service.CommunityDemandService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/offers/demands", "/api/offers/demand"})
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CommunityDemandController {

    private final CommunityDemandService demandService;

    @GetMapping
    public ResponseEntity<List<DemandResponseDto>> getDemands(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(demandService.getDemandsForCommunity(
                TenantAccessGuard.resolveCommunityId(principal, communityId), TenantAccessGuard.userId(principal)));
    }

    @PostMapping
    public ResponseEntity<DemandResponseDto> createDemand(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateDemandRequest req) {
        Resident resident = Resident.of(principal);
        if (req.getCommunityId() != null) TenantAccessGuard.assertMember(principal, req.getCommunityId());
        return ResponseEntity.status(HttpStatus.CREATED).body(
                demandService.createDemand(resident.communityId(), resident.userId(), resident.name(), req));
    }

    @PostMapping("/{id}/interest")
    public ResponseEntity<DemandResponseDto> toggleInterest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        return ResponseEntity.ok(demandService.toggleInterest(id, Resident.of(principal)));
    }
}
