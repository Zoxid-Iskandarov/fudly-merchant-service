package com.fudly.merchant.merchant.domain.exception;

import com.fudly.merchant.shared.exception.ForbiddenException;

import java.util.UUID;

public class MerchantAccessDeniedException extends ForbiddenException {

    public MerchantAccessDeniedException(UUID merchantId) {
        super("Access to merchant denied %s".formatted(merchantId));
    }
}
