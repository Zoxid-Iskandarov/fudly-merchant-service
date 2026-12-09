package com.fudly.merchant.merchant.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;

import java.util.UUID;

public class MerchantNotEditableException extends ConflictException {

    public MerchantNotEditableException(UUID merchantId, MerchantStatus status) {
        super("Merchant cannot be edited in status %s: %s".formatted(status, merchantId));
    }
}
