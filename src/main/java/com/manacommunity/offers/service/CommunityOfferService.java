package com.manacommunity.offers.service;

import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.offers.security.CommerceAccess;
import com.manacommunity.offers.security.Resident;
import com.manacommunity.offers.domain.enums.ClaimStatus;
import com.manacommunity.offers.domain.enums.OfferStatus;
import com.manacommunity.offers.dto.*;
import com.manacommunity.offers.entity.BusinessCategoryEntity;
import com.manacommunity.offers.entity.BusinessEntity;
import com.manacommunity.offers.entity.CommunityOfferEntity;
import com.manacommunity.offers.entity.OfferClaimEntity;
import com.manacommunity.offers.repository.BusinessCategoryRepository;
import com.manacommunity.offers.repository.BusinessRepository;
import com.manacommunity.offers.repository.CommunityOfferRepository;
import com.manacommunity.offers.repository.OfferClaimRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class CommunityOfferService {

    private final CommunityOfferRepository offerRepository;
    private final OfferClaimRepository claimRepository;
    private final BusinessRepository businessRepository;
    private final BusinessCategoryRepository categoryRepository;
    private final CommissionSettlementService commissionSettlementService;
    private final CouponService couponService;

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();

    @Transactional(readOnly = true)
    public List<OfferResponseDto> getOffersForCommunity(Long communityId) {
        LocalDate today = LocalDate.now();
        return offerRepository.findActiveOffersForCommunity(String.valueOf(communityId), today).stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<OfferResponseDto> searchOffers(Long communityId, String query) {
        LocalDate today = LocalDate.now();
        return offerRepository.searchOffersForCommunity(String.valueOf(communityId), today, query).stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<OfferResponseDto> getOffersByCategory(Long communityId, String categoryId) {
        return offerRepository.findByCategoryIdAndStatus(categoryId, OfferStatus.PUBLISHED).stream()
                .filter(o -> CommerceAccess.reaches(o, communityId))
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public OfferResponseDto getOfferById(String id) {
        CommunityOfferEntity entity = offerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + id));
        offerRepository.addView(id);
        return mapToDto(entity);
    }

    @Transactional
    public OfferResponseDto createOffer(List<Long> targetCommunityIds, CreateOfferRequest req) {
        BusinessEntity business = businessRepository.findById(req.getBusinessId())
                .orElseThrow(() -> new IllegalArgumentException("Business not found: " + req.getBusinessId()));

        String catName = categoryRepository.findById(req.getCategoryId())
                .map(BusinessCategoryEntity::getName)
                .orElse("General");

        String targetCommIds = targetCommunityIds == null ? null
                : targetCommunityIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        String targetCommNames = req.getTargetCommunityNames() != null
                ? String.join(", ", req.getTargetCommunityNames())
                : "";

        Double regular = req.getRegularPrice();
        Double community = req.getCommunityPrice();
        Double discountPct = req.getDiscountPercentage();

        if (regular != null && community != null && regular > 0) {
            discountPct = Math.round(((regular - community) / regular) * 100.0 * 10.0) / 10.0;
        }

        String savings = req.getSavingsSummary();
        if ((savings == null || savings.isBlank()) && regular != null && community != null && regular > community) {
            savings = String.format("Save ₹%.0f (%s%% OFF)", (regular - community), discountPct != null ? discountPct.intValue() : 0);
        }

        CommunityOfferEntity entity = CommunityOfferEntity.builder()
                .businessId(business.getId())
                .businessName(business.getName())
                .businessLogoUrl(business.getLogoUrl())
                .categoryId(req.getCategoryId())
                .categoryName(catName)
                .title(req.getTitle())
                .tagline(req.getTagline())
                .description(req.getDescription())
                .coverImageUrl(req.getCoverImageUrl())
                .dealType(req.getDealType())
                .regularPrice(regular)
                .communityPrice(community)
                .discountPercentage(discountPct)
                .savingsSummary(savings)
                .termsAndConditions(req.getTermsAndConditions())
                .eligibilityNote(req.getEligibilityNote())
                .targetCommunityIds(targetCommIds)
                .targetCommunityNames(targetCommNames)
                .estimatedAudience(req.getEstimatedAudience() != null ? req.getEstimatedAudience() : 1500)
                .validFrom(req.getValidFrom() != null ? req.getValidFrom() : LocalDate.now())
                .validUntil(req.getValidUntil() != null ? req.getValidUntil() : LocalDate.now().plusDays(30))
                .maxClaims(req.getMaxClaims() != null ? req.getMaxClaims() : 100)
                .maxClaimsPerUser(req.getMaxClaimsPerUser() != null ? req.getMaxClaimsPerUser() : 1)
                .minOrderAmount(req.getMinOrderAmount())
                .commissionRateOverridePct(req.getCommissionRateOverridePct())
                .claimedCount(0)
                .redeemedCount(0)
                .status(OfferStatus.PUBLISHED)
                .featured(Boolean.TRUE.equals(req.getFeatured()))
                .viewCount(0)
                .build();

        CommunityOfferEntity saved = offerRepository.save(entity);

        // Update active deals count on business
        business.setActiveDealsCount((business.getActiveDealsCount() != null ? business.getActiveDealsCount() : 0) + 1);
        businessRepository.save(business);

        log.info("Created community offer: {} for business {}", saved.getTitle(), business.getName());
        return mapToDto(saved);
    }

    @Transactional
    public ClaimResponseDto claimOffer(Resident resident, ClaimOfferRequest req) {
        // Concurrency-safe pessimistic lock
        CommunityOfferEntity offer = offerRepository.findByIdWithPessimisticLock(req.getOfferId())
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + req.getOfferId()));

        if (!CommerceAccess.reaches(offer, resident.communityId())) {
            throw new UnauthorizedActionException("Access denied: this offer is not available in your community");
        }
        if (offer.getStatus() != OfferStatus.PUBLISHED) {
            throw new IllegalStateException("Offer is not currently active for claiming");
        }

        if (offer.getValidUntil() != null && offer.getValidUntil().isBefore(LocalDate.now())) {
            throw new IllegalStateException("Offer has expired");
        }

        if (offer.getMaxClaims() != null && offer.getClaimedCount() >= offer.getMaxClaims()) {
            throw new IllegalStateException("Offer claim limit has been reached");
        }

        // Usage limit: Check per-user limit
        int userLimit = offer.getMaxClaimsPerUser() != null ? offer.getMaxClaimsPerUser() : 1;
        long currentClaims = claimRepository.countByOfferIdAndResidentUserId(offer.getId(), resident.userId());
        if (currentClaims >= userLimit) {
            throw new IllegalStateException("You have reached the maximum allowed claims (" + userLimit + ") for this offer");
        }

        // Check if resident already has an active voucher for this offer
        if (claimRepository.existsByOfferIdAndResidentUserIdAndStatus(offer.getId(), resident.userId(), ClaimStatus.ACTIVE)) {
            throw new IllegalStateException("You already have an active voucher for this offer");
        }

        // Generate unique code & 4-digit backup PIN
        String redemptionCode = generateRedemptionCode();
        String counterPin = String.format("%04d", random.nextInt(10000));
        String qrPayload = String.format("MANADEAL:%s:%s:%s:%s", offer.getId(), resident.userId(), redemptionCode, counterPin);

        BusinessEntity business = businessRepository.findById(offer.getBusinessId()).orElse(null);

        OfferClaimEntity claim = OfferClaimEntity.builder()
                .offerId(offer.getId())
                .businessId(offer.getBusinessId())
                .communityId(resident.communityId())
                .residentUserId(resident.userId())
                .residentName(resident.name())
                .unitNumber(resident.unitNumber())
                .redemptionCode(redemptionCode)
                .counterPin(counterPin)
                .qrPayload(qrPayload)
                .status(ClaimStatus.ACTIVE)
                .validUntil(offer.getValidUntil())
                .build();

        OfferClaimEntity savedClaim = claimRepository.save(claim);

        // Increment claim count
        offer.setClaimedCount((offer.getClaimedCount() != null ? offer.getClaimedCount() : 0) + 1);
        offerRepository.save(offer);

        log.info("Resident {} claimed offer {} with code {}", resident.userId(), offer.getTitle(), redemptionCode);

        return ClaimResponseDto.builder()
                .id(savedClaim.getId())
                .offerId(offer.getId())
                .offerTitle(offer.getTitle())
                .dealType(offer.getDealType())
                .regularPrice(offer.getRegularPrice())
                .communityPrice(offer.getCommunityPrice())
                .savingsSummary(offer.getSavingsSummary())
                .businessId(offer.getBusinessId())
                .businessName(offer.getBusinessName())
                .businessLogoUrl(offer.getBusinessLogoUrl())
                .businessAddress(business != null ? business.getAddress() : "")
                .businessPhone(business != null ? business.getPhone() : "")
                .communityId(resident.communityId())
                .residentUserId(resident.userId())
                .residentName(resident.name())
                .unitNumber(resident.unitNumber())
                .redemptionCode(savedClaim.getRedemptionCode())
                .counterPin(savedClaim.getCounterPin())
                .qrPayload(savedClaim.getQrPayload())
                .status(savedClaim.getStatus())
                .validUntil(savedClaim.getValidUntil())
                .claimedAt(savedClaim.getClaimedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public QrVerificationResponse verifyQr(String codeOrQr) {
        String code = extractRedemptionCode(codeOrQr);
        OfferClaimEntity claim = claimRepository.findByRedemptionCode(code)
                .orElse(null);

        if (claim == null) {
            return QrVerificationResponse.builder()
                    .valid(false)
                    .redemptionCode(code)
                    .message("Invalid voucher code or QR payload")
                    .build();
        }

        CommunityOfferEntity offer = offerRepository.findById(claim.getOfferId()).orElse(null);
        BusinessEntity business = businessRepository.findById(claim.getBusinessId()).orElse(null);

        boolean expired = claim.getStatus() == ClaimStatus.EXPIRED ||
                (claim.getValidUntil() != null && claim.getValidUntil().isBefore(LocalDate.now()));
        boolean redeemed = claim.getStatus() == ClaimStatus.REDEEMED;

        String msg = "Voucher is valid and ready to redeem";
        if (redeemed) {
            msg = "Voucher was already redeemed on " + claim.getRedeemedAt();
        } else if (expired) {
            msg = "Voucher has expired on " + claim.getValidUntil();
        }

        return QrVerificationResponse.builder()
                .valid(!redeemed && !expired && claim.getStatus() == ClaimStatus.ACTIVE)
                .claimId(claim.getId())
                .redemptionCode(claim.getRedemptionCode())
                .counterPin(claim.getCounterPin())
                .status(claim.getStatus())
                .offerId(claim.getOfferId())
                .offerTitle(offer != null ? offer.getTitle() : "Community Offer")
                .businessId(claim.getBusinessId())
                .businessName(business != null ? business.getName() : "")
                .residentUserId(claim.getResidentUserId())
                .residentName(claim.getResidentName())
                .unitNumber(claim.getUnitNumber())
                .dealType(offer != null ? offer.getDealType() : null)
                .regularPrice(offer != null ? offer.getRegularPrice() : null)
                .communityPrice(offer != null ? offer.getCommunityPrice() : null)
                .savingsSummary(offer != null ? offer.getSavingsSummary() : "")
                .validUntil(claim.getValidUntil())
                .alreadyRedeemed(redeemed)
                .isExpired(expired)
                .message(msg)
                .build();
    }

    @Transactional
    public ClaimResponseDto redeemOffer(RedeemOfferRequest req) {
        final String cleanCode = redemptionCodeOf(req);
        OfferClaimEntity claim = claimRepository.findByRedemptionCodeForUpdate(cleanCode)
                .orElseThrow(() -> new IllegalArgumentException("Invalid redemption voucher code: " + cleanCode));

        if (claim.getStatus() == ClaimStatus.REDEEMED) {
            throw new IllegalStateException("Voucher has already been redeemed on " + claim.getRedeemedAt());
        }

        if (claim.getStatus() == ClaimStatus.EXPIRED || (claim.getValidUntil() != null && claim.getValidUntil().isBefore(LocalDate.now()))) {
            claim.setStatus(ClaimStatus.EXPIRED);
            claimRepository.save(claim);
            throw new IllegalStateException("Voucher has expired");
        }

        if (claim.getStatus() != ClaimStatus.ACTIVE) {
            throw new IllegalStateException("Voucher is not in active state");
        }

        // Verify counter PIN if provided
        if (req.getCounterPin() != null && !req.getCounterPin().isBlank()) {
            if (claim.getCounterPin() != null && !claim.getCounterPin().equals(req.getCounterPin().trim())) {
                throw new IllegalArgumentException("Invalid counter verification PIN");
            }
        }

        claim.setStatus(ClaimStatus.REDEEMED);
        claim.setRedeemedAt(LocalDateTime.now());
        claim.setRedeemedByStaff(req.getStaffName() != null ? req.getStaffName() : "Store Staff");
        claim.setRedemptionNotes(req.getNotes());

        // Commission calculation and record creation
        commissionSettlementService.recordRedemptionCommission(claim, req.getBillAmount());

        OfferClaimEntity savedClaim = claimRepository.save(claim);

        // Update counts on offer & business
        offerRepository.findById(claim.getOfferId()).ifPresent(o -> {
            o.setRedeemedCount((o.getRedeemedCount() != null ? o.getRedeemedCount() : 0) + 1);
            offerRepository.save(o);
        });

        businessRepository.findById(claim.getBusinessId()).ifPresent(b -> {
            b.setTotalRedemptions((b.getTotalRedemptions() != null ? b.getTotalRedemptions() : 0) + 1);
            businessRepository.save(b);
        });

        CommunityOfferEntity offer = offerRepository.findById(claim.getOfferId()).orElse(null);
        BusinessEntity business = businessRepository.findById(claim.getBusinessId()).orElse(null);

        log.info("Redeemed voucher {} by business staff {}, recorded commission ₹{}",
                claim.getRedemptionCode(), req.getStaffName(), claim.getCommissionAmount());

        return ClaimResponseDto.builder()
                .id(savedClaim.getId())
                .offerId(claim.getOfferId())
                .offerTitle(offer != null ? offer.getTitle() : "")
                .dealType(offer != null ? offer.getDealType() : null)
                .regularPrice(offer != null ? offer.getRegularPrice() : null)
                .communityPrice(offer != null ? offer.getCommunityPrice() : null)
                .savingsSummary(offer != null ? offer.getSavingsSummary() : "")
                .businessId(claim.getBusinessId())
                .businessName(business != null ? business.getName() : "")
                .businessLogoUrl(business != null ? business.getLogoUrl() : "")
                .businessAddress(business != null ? business.getAddress() : "")
                .businessPhone(business != null ? business.getPhone() : "")
                .communityId(claim.getCommunityId())
                .residentUserId(claim.getResidentUserId())
                .residentName(claim.getResidentName())
                .unitNumber(claim.getUnitNumber())
                .redemptionCode(savedClaim.getRedemptionCode())
                .counterPin(savedClaim.getCounterPin())
                .qrPayload(savedClaim.getQrPayload())
                .status(savedClaim.getStatus())
                .validUntil(savedClaim.getValidUntil())
                .claimedAt(savedClaim.getClaimedAt())
                .redeemedAt(savedClaim.getRedeemedAt())
                .billAmount(savedClaim.getBillAmount())
                .discountAmount(savedClaim.getDiscountAmount())
                .commissionAmount(savedClaim.getCommissionAmount())
                .build();
    }

    @Transactional(readOnly = true)
    public String findRedemptionCodeByClaimId(String claimId) {
        return claimRepository.findById(claimId)
                .map(OfferClaimEntity::getRedemptionCode)
                .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));
    }

    @Transactional
    public ClaimResponseDto redeemOfferByClaimId(String claimId, RedeemOfferRequest req) {
        String code = (req != null && req.getRedemptionCode() != null && !req.getRedemptionCode().isBlank())
                ? req.getRedemptionCode()
                : findRedemptionCodeByClaimId(claimId);
        RedeemOfferRequest effective = RedeemOfferRequest.builder()
                .redemptionCode(code)
                .qrPayload(req != null ? req.getQrPayload() : null)
                .counterPin(req != null ? req.getCounterPin() : null)
                .businessId(req != null ? req.getBusinessId() : null)
                .billAmount(req != null ? req.getBillAmount() : null)
                .staffName(req != null ? req.getStaffName() : null)
                .notes(req != null ? req.getNotes() : null)
                .build();
        return redeemOffer(effective);
    }

    @Transactional(readOnly = true)
    public List<ClaimResponseDto> getResidentClaims(Long residentUserId) {
        return claimRepository.findByResidentUserIdOrderByClaimedAtDesc(residentUserId).stream()
                .map(c -> {
                    CommunityOfferEntity offer = offerRepository.findById(c.getOfferId()).orElse(null);
                    BusinessEntity business = businessRepository.findById(c.getBusinessId()).orElse(null);
                    return ClaimResponseDto.builder()
                            .id(c.getId())
                            .offerId(c.getOfferId())
                            .offerTitle(offer != null ? offer.getTitle() : "Community Offer")
                            .dealType(offer != null ? offer.getDealType() : null)
                            .regularPrice(offer != null ? offer.getRegularPrice() : null)
                            .communityPrice(offer != null ? offer.getCommunityPrice() : null)
                            .savingsSummary(offer != null ? offer.getSavingsSummary() : "")
                            .businessId(c.getBusinessId())
                            .businessName(business != null ? business.getName() : "")
                            .businessLogoUrl(business != null ? business.getLogoUrl() : "")
                            .businessAddress(business != null ? business.getAddress() : "")
                            .businessPhone(business != null ? business.getPhone() : "")
                            .communityId(c.getCommunityId())
                            .residentUserId(c.getResidentUserId())
                            .residentName(c.getResidentName())
                            .unitNumber(c.getUnitNumber())
                            .redemptionCode(c.getRedemptionCode())
                            .counterPin(c.getCounterPin())
                            .qrPayload(c.getQrPayload())
                            .status(c.getStatus())
                            .validUntil(c.getValidUntil())
                            .claimedAt(c.getClaimedAt())
                            .redeemedAt(c.getRedeemedAt())
                            .billAmount(c.getBillAmount())
                            .discountAmount(c.getDiscountAmount())
                            .commissionAmount(c.getCommissionAmount())
                            .build();
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public CampaignAnalyticsDto getCampaignAnalytics(String offerId) {
        CommunityOfferEntity offer = offerRepository.findById(offerId)
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + offerId));

        int views = offer.getViewCount() != null ? offer.getViewCount() : 0;
        int claimed = offer.getClaimedCount() != null ? offer.getClaimedCount() : 0;
        int redeemed = offer.getRedeemedCount() != null ? offer.getRedeemedCount() : 0;
        int max = offer.getMaxClaims() != null ? offer.getMaxClaims() : 100;
        int available = Math.max(0, max - claimed);

        double claimRate = views > 0 ? (double) claimed / views * 100.0 : 0.0;
        double redemptionRate = claimed > 0 ? (double) redeemed / claimed * 100.0 : 0.0;

        double unitDiscount = 0.0;
        double unitPrice = offer.getCommunityPrice() != null ? offer.getCommunityPrice() : 0.0;
        if (offer.getRegularPrice() != null && offer.getCommunityPrice() != null) {
            unitDiscount = Math.max(0.0, offer.getRegularPrice() - offer.getCommunityPrice());
        }

        double totalDiscount = unitDiscount * redeemed;
        double totalSales = unitPrice * redeemed;

        double commissionRate = offer.getCommissionRateOverridePct() != null ? offer.getCommissionRateOverridePct() : 5.0;
        double commEarned = totalSales * (commissionRate / 100.0);

        return CampaignAnalyticsDto.builder()
                .offerId(offer.getId())
                .offerTitle(offer.getTitle())
                .businessId(offer.getBusinessId())
                .businessName(offer.getBusinessName())
                .categoryName(offer.getCategoryName())
                .viewCount(views)
                .claimedCount(claimed)
                .redeemedCount(redeemed)
                .availableClaims(available)
                .claimRatePct(Math.round(claimRate * 10.0) / 10.0)
                .redemptionRatePct(Math.round(redemptionRate * 10.0) / 10.0)
                .totalGmvDiscounted(Math.round(totalDiscount * 100.0) / 100.0)
                .totalSalesGmv(Math.round(totalSales * 100.0) / 100.0)
                .platformCommissionEarned(Math.round(commEarned * 100.0) / 100.0)
                .validFrom(offer.getValidFrom())
                .validUntil(offer.getValidUntil())
                .active(offer.getStatus() == OfferStatus.PUBLISHED && (offer.getValidUntil() == null || !offer.getValidUntil().isBefore(LocalDate.now())))
                .build();
    }

    @Transactional
    public int expireOutdatedRecords() {
        LocalDate today = LocalDate.now();

        // Expire offers
        List<CommunityOfferEntity> expiredOffers = offerRepository.findByStatusAndValidUntilBefore(OfferStatus.PUBLISHED, today);
        for (CommunityOfferEntity o : expiredOffers) {
            o.setStatus(OfferStatus.EXPIRED);
        }
        offerRepository.saveAll(expiredOffers);

        // Expire active claims
        List<OfferClaimEntity> expiredClaims = claimRepository.findByStatusAndValidUntilBefore(ClaimStatus.ACTIVE, today);
        for (OfferClaimEntity c : expiredClaims) {
            c.setStatus(ClaimStatus.EXPIRED);
        }
        claimRepository.saveAll(expiredClaims);

        // Expire coupons
        int expiredCoupons = couponService.expireOutdatedCoupons();

        int totalExpired = expiredOffers.size() + expiredClaims.size() + expiredCoupons;
        log.info("Maintenance sweep: expired {} offers, {} claims, and {} coupons",
                expiredOffers.size(), expiredClaims.size(), expiredCoupons);
        return totalExpired;
    }

    @Transactional
    public OfferResponseDto updateOfferStatus(String offerId, OfferStatus status, Long adminUserId, String rejectionReason) {
        CommunityOfferEntity offer = offerRepository.findById(offerId)
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + offerId));
        offer.setStatus(status);
        offer.setApprovedByUserId(adminUserId);
        offer.setApprovedAt(LocalDateTime.now());
        offer.setRejectionReason(rejectionReason);
        CommunityOfferEntity updated = offerRepository.save(offer);
        return mapToDto(updated);
    }

    /** The voucher code of a redemption request, whether typed in or scanned. */
    public String redemptionCodeOf(RedeemOfferRequest req) {
        return extractRedemptionCode(req.getRedemptionCode() != null && !req.getRedemptionCode().isBlank()
                ? req.getRedemptionCode() : req.getQrPayload());
    }

    public String extractRedemptionCode(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Redemption code or QR payload cannot be blank");
        }
        String clean = input.trim().toUpperCase();
        if (clean.startsWith("MANADEAL:")) {
            String[] parts = clean.split(":");
            if (parts.length >= 4) {
                return parts[3]; // format: MANADEAL:offerId:userId:code:pin
            }
        }
        return clean;
    }

    private String generateRedemptionCode() {
        StringBuilder sb = new StringBuilder("MANA-");
        for (int i = 0; i < 5; i++) {
            sb.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }

    public OfferResponseDto mapToDto(CommunityOfferEntity entity) {
        List<Long> targets = CommerceAccess.targetsOf(entity);
        List<Long> commIds = targets != null ? targets : Collections.emptyList();

        List<String> commNames = entity.getTargetCommunityNames() != null && !entity.getTargetCommunityNames().isBlank()
                ? Arrays.asList(entity.getTargetCommunityNames().split(",\\s*"))
                : Collections.emptyList();

        int max = entity.getMaxClaims() != null ? entity.getMaxClaims() : 100;
        int claimed = entity.getClaimedCount() != null ? entity.getClaimedCount() : 0;
        int available = Math.max(0, max - claimed);

        return OfferResponseDto.builder()
                .id(entity.getId())
                .businessId(entity.getBusinessId())
                .businessName(entity.getBusinessName())
                .businessLogoUrl(entity.getBusinessLogoUrl())
                .categoryId(entity.getCategoryId())
                .categoryName(entity.getCategoryName())
                .title(entity.getTitle())
                .tagline(entity.getTagline())
                .description(entity.getDescription())
                .coverImageUrl(entity.getCoverImageUrl())
                .dealType(entity.getDealType())
                .regularPrice(entity.getRegularPrice())
                .communityPrice(entity.getCommunityPrice())
                .discountPercentage(entity.getDiscountPercentage())
                .savingsSummary(entity.getSavingsSummary())
                .termsAndConditions(entity.getTermsAndConditions())
                .eligibilityNote(entity.getEligibilityNote())
                .targetCommunityIds(commIds)
                .targetCommunityNames(commNames)
                .estimatedAudience(entity.getEstimatedAudience())
                .validFrom(entity.getValidFrom())
                .validUntil(entity.getValidUntil())
                .maxClaims(max)
                .maxClaimsPerUser(entity.getMaxClaimsPerUser())
                .minOrderAmount(entity.getMinOrderAmount())
                .commissionRateOverridePct(entity.getCommissionRateOverridePct())
                .claimedCount(claimed)
                .redeemedCount(entity.getRedeemedCount() != null ? entity.getRedeemedCount() : 0)
                .availableClaims(available)
                .isClaimable(available > 0 && entity.getStatus() == OfferStatus.PUBLISHED)
                .status(entity.getStatus())
                .featured(entity.getFeatured())
                .viewCount(entity.getViewCount())
                .createdAt(entity.getCreatedAt())
                .build();
    }
}
