package com.fudly.merchant.branch.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class BranchStatusTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "OPEN, TEMPORARILY_CLOSED",
            "OPEN, CLOSED",
            "TEMPORARILY_CLOSED, OPEN",
            "TEMPORARILY_CLOSED, CLOSED"
    })
    void canTransitionTo_whenTransitionIsAllowed_shouldReturnTrue(
            BranchStatus currentStatus, BranchStatus targetStatus) {
        // Act
        boolean result = currentStatus.canTransitionTo(targetStatus);

        // Assert
        assertThat(result).isTrue();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "CLOSED, OPEN",
            "CLOSED, TEMPORARILY_CLOSED"
    })
    void canTransitionTo_whenTransitionIsNotAllowed_shouldReturnFalse(
            BranchStatus currentStatus, BranchStatus targetStatus) {
        // Act
        boolean result = currentStatus.canTransitionTo(targetStatus);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(BranchStatus.class)
    void canTransitionTo_whenTargetIsSameStatus_shouldReturnFalse(BranchStatus status) {
        // Act
        boolean result = status.canTransitionTo(status);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(BranchStatus.class)
    void canTransitionTo_whenTargetIsNull_shouldReturnFalse(BranchStatus status) {
        // Act
        boolean result = status.canTransitionTo(null);

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void isEditable_whenStatusIsEditable_shouldReturnTrue(BranchStatus status) {
        // Act
        boolean result = status.isEditable();

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void isEditable_whenStatusIsClosed_shouldReturnFalse() {
        // Act
        boolean result = BranchStatus.CLOSED.isEditable();

        // Assert
        assertThat(result).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void canBeSetByStatusUpdate_whenStatusIsAllowedForUpdate_shouldReturnTrue(BranchStatus status) {
        // Act
        boolean result = status.canBeSetByStatusUpdate();

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void canBeSetByStatusUpdate_whenStatusIsClosed_shouldReturnFalse() {
        // Act
        boolean result = BranchStatus.CLOSED.canBeSetByStatusUpdate();

        // Assert
        assertThat(result).isFalse();
    }
}
