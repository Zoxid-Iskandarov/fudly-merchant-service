package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;
import com.fudly.merchant.branch.domain.model.BranchStatus;

import java.util.UUID;

public class InvalidBranchStatusTransitionException extends ConflictException {

    public InvalidBranchStatusTransitionException(
            UUID branchId,
            BranchStatus currentStatus,
            BranchStatus targetStatus) {
        super("Cannot change branch status from %s to %s: %s".formatted(currentStatus, targetStatus, branchId));
    }
}
