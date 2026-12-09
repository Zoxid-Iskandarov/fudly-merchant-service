package com.fudly.merchant.merchant.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;

import java.util.UUID;

public class MerchantNotActiveException extends ConflictException {

    public MerchantNotActiveException(UUID merchantId, MerchantStatus status) {
        super("Merchant is not active in status %s: %s".formatted(status, merchantId));
    }
}
