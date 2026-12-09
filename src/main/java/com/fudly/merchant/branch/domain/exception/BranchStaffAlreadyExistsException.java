package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;

import java.util.UUID;

public class BranchStaffAlreadyExistsException extends ConflictException {

    public BranchStaffAlreadyExistsException(UUID branchId, UUID userId) {
        super("Staff %s already works in branch %s".formatted(userId, branchId));
    }
}
