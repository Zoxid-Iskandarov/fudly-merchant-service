package com.fudly.merchant.merchant.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;

import java.util.UUID;

public class InvalidMerchantStatusTransitionException extends ConflictException {

    public InvalidMerchantStatusTransitionException(
            UUID merchantId,
            MerchantStatus currentStatus,
            MerchantStatus targetStatus) {
        super("Cannot change merchant status from %s to %s: %s".formatted(currentStatus, targetStatus, merchantId));
    }
}
