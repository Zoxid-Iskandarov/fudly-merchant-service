package com.fudly.merchant.branch.api.dto;

import java.time.Instant;
import java.util.UUID;

public record BranchStaffResponse(
        UUID id,
        UUID branchId,
        UUID userId,
        Instant createdAt) {
}
