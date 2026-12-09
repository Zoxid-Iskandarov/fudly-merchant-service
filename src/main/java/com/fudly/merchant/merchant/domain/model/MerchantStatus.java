package com.fudly.merchant.merchant.domain.model;

public enum MerchantStatus {
    PENDING_VERIFICATION,
    ACTIVE,
    SUSPENDED,
    REJECTED,
    CLOSED;

    public boolean canTransitionTo(MerchantStatus targetStatus) {
        if (targetStatus == null || targetStatus == this) {
            return false;
        }

        return switch (this) {
            case PENDING_VERIFICATION -> targetStatus == ACTIVE || targetStatus == REJECTED || targetStatus == CLOSED;
            case ACTIVE -> targetStatus == SUSPENDED || targetStatus == CLOSED;
            case SUSPENDED -> targetStatus == ACTIVE || targetStatus == CLOSED;
            case REJECTED, CLOSED -> false;
        };
    }

    public boolean isEditable() {
        return switch (this) {
            case PENDING_VERIFICATION, ACTIVE, SUSPENDED -> true;
            case REJECTED, CLOSED -> false;
        };
    }

    public boolean isActive() {
        return switch (this) {
            case ACTIVE -> true;
            case PENDING_VERIFICATION, SUSPENDED, REJECTED, CLOSED -> false;
        };
    }

    public boolean isTerminal() {
        return switch (this) {
            case REJECTED, CLOSED -> true;
            case PENDING_VERIFICATION, ACTIVE, SUSPENDED -> false;
        };
    }

    public boolean isPubliclyVisible() {
        return switch (this) {
            case ACTIVE, CLOSED -> true;
            case PENDING_VERIFICATION, SUSPENDED, REJECTED -> false;
        };
    }

    public boolean canBeClosedByOwner() {
        return switch (this) {
            case PENDING_VERIFICATION, ACTIVE, SUSPENDED -> true;
            case REJECTED, CLOSED -> false;
        };
    }
}
