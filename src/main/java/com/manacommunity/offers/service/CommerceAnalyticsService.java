package com.manacommunity.offers.service;

import java.util.Set;
import java.util.Objects;
import com.manacommunity.offers.entity.OfferClaimEntity;
import com.manacommunity.offers.domain.enums.ClaimStatus;
import com.manacommunity.offers.domain.enums.CommissionStatus;
import com.manacommunity.offers.domain.enums.SettlementStatus;
import com.manacommunity.offers.dto.CampaignAnalyticsDto;
import com.manacommunity.offers.dto.CommerceAnalyticsDto;
import com.manacommunity.offers.entity.*;
import com.manacommunity.offers.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CommerceAnalyticsService {

    private final BusinessRepository businessRepository;
    private final CommunityOfferRepository offerRepository;
    private final CommunityMarketEventRepository eventRepository;
    private final OfferClaimRepository claimRepository;
    private final CommissionRecordRepository commissionRepository;
    private final SettlementBatchRepository settlementRepository;
    private final CommunityOfferService offerService;

    @Transactional(readOnly = true)
    public CommerceAnalyticsDto getCommunityCommerceAnalytics(Long communityId) {
        long businesses = businessRepository.count();
        List<CommunityOfferEntity> activeOffers = offerRepository.findActiveOffersForCommunity(String.valueOf(communityId), LocalDate.now());
        long events = eventRepository.findByCommunityIdOrderByEventDateAsc(communityId).size();
        List<OfferClaimEntity> claims = claimRepository.findByCommunityId(communityId);
        long totalClaims = claims.size();
        long totalRedemptions = claims.stream()
                .filter(c -> c.getStatus() == ClaimStatus.REDEEMED)
                .count();

        double savings = activeOffers.stream()
                .filter(o -> o.getRegularPrice() != null && o.getCommunityPrice() != null)
                .mapToDouble(o -> (o.getRegularPrice() - o.getCommunityPrice()) * (o.getRedeemedCount() != null ? o.getRedeemedCount() : o.getClaimedCount()))
                .sum();

        // A payout can cover several communities, so count this community's share of it.
        List<CommissionRecordEntity> commissions = commissionRepository.findAllById(claims.stream()
                .map(OfferClaimEntity::getCommissionRecordId).filter(Objects::nonNull).toList());
        double totalCommissions = commissions.stream()
                .mapToDouble(CommissionRecordEntity::getCommissionAmount)
                .sum();
        Map<String, SettlementStatus> batchStatus = settlementRepository.findAllById(commissions.stream()
                        .map(CommissionRecordEntity::getSettlementBatchId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(SettlementBatchEntity::getId, SettlementBatchEntity::getStatus));
        double settledPayouts = payouts(commissions, batchStatus, Set.of(SettlementStatus.SETTLED));
        double pendingPayouts = payouts(commissions, batchStatus,
                Set.of(SettlementStatus.PENDING, SettlementStatus.PROCESSING));

        Map<String, Long> categoryDistribution = new HashMap<>();
        Map<String, Long> dealTypeDistribution = new HashMap<>();

        for (CommunityOfferEntity o : activeOffers) {
            String cat = o.getCategoryName() != null ? o.getCategoryName() : "Other";
            categoryDistribution.put(cat, categoryDistribution.getOrDefault(cat, 0L) + 1);

            String deal = o.getDealType() != null ? o.getDealType().name() : "DISCOUNT";
            dealTypeDistribution.put(deal, dealTypeDistribution.getOrDefault(deal, 0L) + 1);
        }

        double rate = totalClaims > 0 ? ((double) totalRedemptions / totalClaims) * 100.0 : 0.0;

        return CommerceAnalyticsDto.builder()
                .totalActiveBusinesses(businesses)
                .totalActiveOffers((long) activeOffers.size())
                .totalMarketEvents(events)
                .totalClaims(totalClaims)
                .totalRedemptions(totalRedemptions)
                .redemptionRate(Math.round(rate * 10.0) / 10.0)
                .totalEstimatedSavings(Math.round(savings * 100.0) / 100.0)
                .totalCommissionsEarned(Math.round(totalCommissions * 100.0) / 100.0)
                .totalSettledPayouts(Math.round(settledPayouts * 100.0) / 100.0)
                .totalPendingPayouts(Math.round(pendingPayouts * 100.0) / 100.0)
                .categoryDistribution(categoryDistribution)
                .dealTypeDistribution(dealTypeDistribution)
                .build();
    }

    @Transactional(readOnly = true)
    public List<CampaignAnalyticsDto> getAllCampaignAnalytics() {
        return offerRepository.findAll().stream()
                .map(o -> offerService.getCampaignAnalytics(o.getId()))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<CampaignAnalyticsDto> getBusinessCampaignAnalytics(String businessId) {
        return offerRepository.findByBusinessId(businessId).stream()
                .map(o -> offerService.getCampaignAnalytics(o.getId()))
                .collect(Collectors.toList());
    }

    private static double payouts(List<CommissionRecordEntity> commissions,
                                  Map<String, SettlementStatus> batchStatus, Set<SettlementStatus> wanted) {
        return commissions.stream()
                .filter(c -> c.getSettlementBatchId() != null && wanted.contains(batchStatus.get(c.getSettlementBatchId())))
                .mapToDouble(CommissionRecordEntity::getNetMerchantAmount)
                .sum();
    }
}
