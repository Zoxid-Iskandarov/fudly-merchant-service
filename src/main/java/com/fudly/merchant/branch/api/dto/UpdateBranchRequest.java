package com.fudly.merchant.branch.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fudly.merchant.branch.api.validation.ValidOpeningSchedule;
import com.fudly.merchant.branch.api.validation.ValidTimezone;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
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
        @ValidTimezone
        String timezone,

        boolean open24x7,

        @Valid
        @ValidOpeningSchedule
        @Size(max = OpeningHours.MAX_INTERVALS_TOTAL)
        List<@NotNull OpeningHours> openingHours) {

    @JsonIgnore
    @AssertTrue(message = "openingHours must be empty when open24x7 is true")
    public boolean isScheduleConsistent() {
        return !open24x7 || openingHours == null || openingHours.isEmpty();
    }
}
