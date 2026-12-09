package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.ForbiddenException;

import java.util.UUID;

public class BranchAccessDeniedException extends ForbiddenException {

    public BranchAccessDeniedException(UUID branchId) {
        super("Access to branch denied %s".formatted(branchId));
    }
}
