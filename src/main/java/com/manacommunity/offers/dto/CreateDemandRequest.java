package com.manacommunity.offers.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateDemandRequest {

    /** Left empty for the caller's own community. */
    private Long communityId;

    private String communityName;

    @NotBlank(message = "Demand title is required")
    private String title;

    @NotBlank(message = "Category ID is required")
    private String categoryId;

    private String description;
    private String expectedFrequency;
    private String preferredTiming;
}
