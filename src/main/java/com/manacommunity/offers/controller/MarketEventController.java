package com.manacommunity.offers.controller;

import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.offers.security.CommerceAccess;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.entity.MarketVendorApplicationEntity;
import com.manacommunity.offers.service.MarketEventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/offers/market-events")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class MarketEventController {

    private final MarketEventService marketEventService;
    private final CommerceAccess access;

    @GetMapping
    public ResponseEntity<List<MarketEventResponseDto>> getMarketEvents(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(marketEventService.getUpcomingEvents(
                TenantAccessGuard.resolveCommunityId(principal, communityId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<MarketEventResponseDto> getMarketEventById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        access.event(principal, id);
        return ResponseEntity.ok(marketEventService.getEventById(id));
    }

    @PostMapping
    public ResponseEntity<MarketEventResponseDto> createMarketEvent(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateMarketEventRequest req) {
        Long target = TenantAccessGuard.resolveCommunityId(principal, req.getCommunityId());
        TenantAccessGuard.assertManagerOf(principal, target);
        return ResponseEntity.status(HttpStatus.CREATED).body(marketEventService.createMarketEvent(target, req));
    }

    @GetMapping("/{id}/booths")
    public ResponseEntity<List<MarketBoothResponseDto>> getBooths(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        access.event(principal, id);
        return ResponseEntity.ok(marketEventService.getBoothsForEvent(id));
    }

    @PostMapping("/apply-booth")
    public ResponseEntity<MarketVendorApplicationEntity> applyForBooth(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ApplyMarketBoothRequest req) {
        access.assertMayExhibit(principal, req.getBusinessId(), req.getMarketEventId());
        return ResponseEntity.status(HttpStatus.CREATED).body(marketEventService.applyForBooth(req));
    }

    @PostMapping("/assign-booth")
    public ResponseEntity<MarketBoothResponseDto> assignBooth(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam String boothId,
            @RequestParam String businessId,
            @RequestParam(required = false) String todaysSpecialOffer) {
        access.assertManagesBooth(principal, boothId);
        return ResponseEntity.ok(marketEventService.assignBooth(boothId, businessId, todaysSpecialOffer));
    }
}
