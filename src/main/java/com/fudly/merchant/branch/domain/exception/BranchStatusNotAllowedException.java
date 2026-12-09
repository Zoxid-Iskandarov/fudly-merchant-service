package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.BadRequestException;
import com.fudly.merchant.branch.domain.model.BranchStatus;

import java.util.UUID;

public class BranchStatusNotAllowedException extends BadRequestException {

    public BranchStatusNotAllowedException(UUID branchId, BranchStatus status) {
        super("Branch status %s cannot be set by status update, use the close operation: %s"
                .formatted(status, branchId));
    }
}
