package com.fudly.merchant.merchant.api.dto;

import com.fudly.merchant.merchant.domain.model.MerchantStatus;

import java.util.UUID;

public record MerchantResponse(
        UUID id,
        String name,
        String description,
        String phone,
        String email,
        MerchantStatus status) {
}
