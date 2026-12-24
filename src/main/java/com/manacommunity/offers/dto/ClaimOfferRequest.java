package com.manacommunity.offers.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ClaimOfferRequest {

    @NotBlank(message = "Offer ID is required")
    private String offerId;
}
