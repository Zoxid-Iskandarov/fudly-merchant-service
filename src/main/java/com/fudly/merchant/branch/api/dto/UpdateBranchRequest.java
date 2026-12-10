package com.fudly.merchant.branch.api.dto;

import com.fudly.merchant.branch.domain.model.OpeningHours;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateBranchRequest(
        @NotBlank
        @Size(max = 255)
        String address,

        @NotNull
        @DecimalMin("-90.0")
        @DecimalMax("90.0")
        Double latitude,

        @NotNull
        @DecimalMin("-180.0")
        @DecimalMax("180.0")
        Double longitude,

        @NotBlank
        @Size(max = 50)
        String timezone,

        @Valid
        @Size(max = 7)
        List<OpeningHours> openingHours) {
}
