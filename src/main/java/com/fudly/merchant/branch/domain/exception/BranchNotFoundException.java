package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.NotFoundException;

import java.util.UUID;

public class BranchNotFoundException extends NotFoundException {

    public BranchNotFoundException(UUID branchId) {
        super("Branch not found %s".formatted(branchId));
    }
}
