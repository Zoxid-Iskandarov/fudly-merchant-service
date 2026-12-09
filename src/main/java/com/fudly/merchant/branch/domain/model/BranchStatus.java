package com.fudly.merchant.branch.domain.model;

public enum BranchStatus {
    OPEN,
    TEMPORARILY_CLOSED,
    CLOSED;

    public boolean canTransitionTo(BranchStatus targetStatus) {
        if (targetStatus == null || targetStatus == this) {
            return false;
        }

        return switch (this) {
            case OPEN -> targetStatus == TEMPORARILY_CLOSED || targetStatus == CLOSED;
            case TEMPORARILY_CLOSED -> targetStatus == OPEN || targetStatus == CLOSED;
            case CLOSED -> false;
        };
    }

    public boolean isEditable() {
        return switch (this) {
            case OPEN, TEMPORARILY_CLOSED -> true;
            case CLOSED -> false;
        };
    }

    public boolean canBeClosedByOwner() {
        return switch (this) {
            case OPEN, TEMPORARILY_CLOSED -> true;
            case CLOSED -> false;
        };
    }

    public boolean canBeSetByStatusUpdate() {
        return switch (this) {
            case OPEN, TEMPORARILY_CLOSED -> true;
            case CLOSED -> false;
        };
    }
}
