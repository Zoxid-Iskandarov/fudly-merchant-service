package com.fudly.merchant.merchant.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateMerchantRequest(
        @NotBlank
        @Size(max = 100)
        String name,

        String description,

        @NotBlank
        @Size(max = 100)
        String phone,

        @NotBlank
        @Email
        @Size(max = 100)
        String email) {
}
