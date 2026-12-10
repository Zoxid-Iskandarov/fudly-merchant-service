package com.fudly.merchant.branch.api.dto;

import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.OpeningHours;

import java.util.List;
import java.util.UUID;

public record BranchResponse(
        UUID id,
        UUID merchantId,
        String address,
        Double latitude,
        Double longitude,
        String timezone,
        boolean open24x7,
        Boolean openNow,
        List<OpeningHours> openingHours,
        BranchStatus status) {
}
