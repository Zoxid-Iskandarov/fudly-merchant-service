package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.NotFoundException;

import java.util.UUID;

public class BranchStaffNotFoundException extends NotFoundException {

    public BranchStaffNotFoundException(UUID branchId, UUID userId) {
        super("Staff %s not found in branch %s".formatted(userId, branchId));
    }
}
