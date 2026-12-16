package com.fudly.merchant.merchant.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static com.fudly.merchant.merchant.domain.model.MerchantStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;

class MerchantStatusTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "PENDING_VERIFICATION, ACTIVE",
            "PENDING_VERIFICATION, REJECTED",
            "PENDING_VERIFICATION, CLOSED",
            "ACTIVE, SUSPENDED",
            "ACTIVE, CLOSED",
            "SUSPENDED, ACTIVE",
            "SUSPENDED, CLOSED"
    })
    void canTransitionTo_whenTransitionIsAllowed_shouldReturnTrue(
            MerchantStatus currentStatus, MerchantStatus targetStatus) {
        // Act
        boolean result = currentStatus.canTransitionTo(targetStatus);

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "PENDING_VERIFICATION, SUSPENDED",
            "ACTIVE, PENDING_VERIFICATION",
            "ACTIVE, REJECTED",
            "SUSPENDED, PENDING_VERIFICATION",
            "SUSPENDED, REJECTED",
            "REJECTED, PENDING_VERIFICATION",
            "REJECTED, ACTIVE",
            "REJECTED, SUSPENDED",
            "REJECTED, CLOSED",
            "CLOSED, PENDING_VERIFICATION",
            "CLOSED, ACTIVE",
            "CLOSED, SUSPENDED",
            "CLOSED, REJECTED"
    })
    void canTransitionTo_whenTransitionIsNotAllowed_shouldReturnFalse(
            MerchantStatus currentStatus, MerchantStatus targetStatus) {
        // Act
        boolean result = currentStatus.canTransitionTo(targetStatus);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(MerchantStatus.class)
    void canTransitionTo_whenTargetIsSameStatus_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.canTransitionTo(status);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(MerchantStatus.class)
    void canTransitionTo_whenTargetIsNull_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.canTransitionTo(null);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "ACTIVE", "SUSPENDED"})
    void isEditable_whenStatusIsEditable_shouldReturnTrue(MerchantStatus status) {
        // Act
        boolean result = status.isEditable();

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void isEditable_whenStatusIsNotEditable_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.isEditable();

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void isActive_whenStatusIsActive_shouldReturnTrue() {
        // Act
        boolean result = ACTIVE.isActive();

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void isActive_whenStatusIsNotActive_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.isActive();

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void isTerminal_whenStatusIsTerminal_shouldReturnTrue(MerchantStatus status) {
        // Act
        boolean result = status.isTerminal();

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "ACTIVE", "SUSPENDED"})
    void isTerminal_whenStatusIsNotTerminal_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.isTerminal();

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void isPubliclyVisible_whenStatusIsPubliclyVisible_shouldReturnTrue(MerchantStatus status) {
        // Act
        boolean result = status.isPubliclyVisible();

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void isPubliclyVisible_whenStatusIsNotPubliclyVisible_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.isPubliclyVisible();

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "SUSPENDED", "CLOSED"})
    void isPublished_whenStatusIsPublished_shouldReturnTrue(MerchantStatus status) {
        // Act
        boolean result = status.isPublished();

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "REJECTED"})
    void isPublished_whenStatusIsNotPublished_shouldReturnFalse(MerchantStatus status) {
        // Act
        boolean result = status.isPublished();

        // Assert
        assertThat(result).isFalse();
    }
}
