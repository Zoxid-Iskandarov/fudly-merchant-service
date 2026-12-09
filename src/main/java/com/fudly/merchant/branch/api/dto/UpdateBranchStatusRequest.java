package com.fudly.merchant.branch.api.dto;

import com.fudly.merchant.branch.domain.model.BranchStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateBranchStatusRequest(
        @NotNull
        BranchStatus status) {
}
