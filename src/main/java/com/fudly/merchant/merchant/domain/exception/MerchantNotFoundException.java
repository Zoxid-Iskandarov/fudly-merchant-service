package com.fudly.merchant.merchant.domain.exception;

import com.fudly.merchant.shared.exception.NotFoundException;

import java.util.UUID;

public class MerchantNotFoundException extends NotFoundException {

    public MerchantNotFoundException(UUID merchantId) {
        super("Merchant not found %s".formatted(merchantId));
    }
}
