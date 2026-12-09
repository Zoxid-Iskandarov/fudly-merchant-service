package com.fudly.merchant.branch.domain.exception;

import com.fudly.merchant.shared.exception.ConflictException;
import com.fudly.merchant.branch.domain.model.BranchStatus;

import java.util.UUID;

public class BranchNotEditableException extends ConflictException {

    public BranchNotEditableException(UUID branchId, BranchStatus status) {
        super("Branch cannot be edited in status %s: %s".formatted(status, branchId));
    }
}
