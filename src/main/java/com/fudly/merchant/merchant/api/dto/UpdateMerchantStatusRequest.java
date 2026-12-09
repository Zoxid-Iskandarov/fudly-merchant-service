package com.fudly.merchant.merchant.api.dto;

import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateMerchantStatusRequest(
        @NotNull
        MerchantStatus status) {
}
