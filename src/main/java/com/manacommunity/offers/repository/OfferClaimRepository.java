package com.manacommunity.offers.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.manacommunity.offers.domain.enums.ClaimStatus;
import com.manacommunity.offers.entity.OfferClaimEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OfferClaimRepository extends JpaRepository<OfferClaimEntity, String> {

    List<OfferClaimEntity> findByResidentUserIdOrderByClaimedAtDesc(Long residentUserId);

    List<OfferClaimEntity> findByResidentUserIdAndStatus(Long residentUserId, ClaimStatus status);

    List<OfferClaimEntity> findByOfferId(String offerId);

    List<OfferClaimEntity> findByBusinessIdOrderByClaimedAtDesc(String businessId);

    Optional<OfferClaimEntity> findByRedemptionCode(String redemptionCode);

    boolean existsByOfferIdAndResidentUserIdAndStatus(String offerId, Long residentUserId, ClaimStatus status);

    long countByOfferIdAndStatus(String offerId, ClaimStatus status);

    long countByBusinessIdAndStatus(String businessId, ClaimStatus status);

    long countByOfferIdAndResidentUserId(String offerId, Long residentUserId);

    List<OfferClaimEntity> findByStatusAndValidUntilBefore(ClaimStatus status, java.time.LocalDate date);

    List<OfferClaimEntity> findByCommunityId(Long communityId);

    /** Two tills scanning the same voucher at once must not both redeem it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM OfferClaimEntity c WHERE c.redemptionCode = :code")
    Optional<OfferClaimEntity> findByRedemptionCodeForUpdate(@Param("code") String code);
}
