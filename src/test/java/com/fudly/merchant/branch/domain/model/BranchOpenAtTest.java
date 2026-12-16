package com.fudly.merchant.branch.domain.model;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BranchOpenAtTest {

    private static final ZoneId TASHKENT = ZoneId.of("Asia/Tashkent");
    private static final String UTC = "UTC";

    @Test
    void openAt_whenScheduleCoversNow_shouldReturnTrue() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false,
                List.of(hours(DayOfWeek.MONDAY, 8, 0, 18, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(12, 0))).isTrue();
    }

    @Test
    void openAt_whenScheduleDoesNotCoverNow_shouldReturnFalse() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false,
                List.of(hours(DayOfWeek.MONDAY, 8, 0, 18, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(7, 59))).isFalse();
        assertThat(branch.openAt(mondayAt(18, 0))).isFalse();
    }

    @Test
    void openAt_whenOvernightScheduleCoversNow_shouldReturnTrue() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false,
                List.of(hours(DayOfWeek.SUNDAY, 22, 0, 2, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(sundayAt(23, 0))).isTrue();
        assertThat(branch.openAt(mondayAt(1, 59))).isTrue();
    }

    @Test
    void openAt_whenOvernightScheduleHasEnded_shouldReturnFalse() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false,
                List.of(hours(DayOfWeek.SUNDAY, 22, 0, 2, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(2, 0))).isFalse();
        assertThat(branch.openAt(mondayAt(3, 0))).isFalse();
    }

    @Test
    void openAt_whenOpen24x7_shouldReturnTrueRegardlessOfSchedule() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, true,
                List.of(hours(DayOfWeek.MONDAY, 8, 0, 18, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(3, 0))).isTrue();
    }

    @Test
    void openAt_whenScheduleIsEmpty_shouldReturnNull() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false, List.of(), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(12, 0))).isNull();
    }

    @Test
    void openAt_whenScheduleIsNull_shouldReturnNull() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, false, null, TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(12, 0))).isNull();
    }

    @Test
    void openAt_whenStatusIsTemporarilyClosed_shouldReturnFalse() {
        // Arrange
        Branch branch = branch(BranchStatus.TEMPORARILY_CLOSED, true, List.of(), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(12, 0))).isFalse();
    }

    @Test
    void openAt_whenStatusIsClosed_shouldReturnFalse() {
        // Arrange
        Branch branch = branch(BranchStatus.CLOSED, false,
                List.of(hours(DayOfWeek.MONDAY, 8, 0, 18, 0)), TASHKENT.getId());

        // Act & Assert
        assertThat(branch.openAt(mondayAt(12, 0))).isFalse();
    }

    @Test
    void openAt_whenInstantGiven_shouldUseBranchTimezone() {
        // Arrange
        Instant mondayNoonInTashkent = Instant.parse("2026-12-07T07:00:00Z");
        List<OpeningHours> schedule = List.of(hours(DayOfWeek.MONDAY, 8, 0, 18, 0));
        Branch tashkentBranch = branch(BranchStatus.OPEN, false, schedule, TASHKENT.getId());
        Branch utcBranch = branch(BranchStatus.OPEN, false, schedule, UTC);

        // Act & Assert
        assertThat(tashkentBranch.openAt(mondayNoonInTashkent)).isTrue();
        assertThat(utcBranch.openAt(mondayNoonInTashkent)).isFalse();
    }

    @Test
    void openAt_whenInstantIsOnPreviousDayInUtc_shouldUseLocalBranchDay() {
        // Arrange
        Instant mondayEarlyInTashkent = Instant.parse("2026-12-06T20:00:00Z");
        List<OpeningHours> schedule = List.of(hours(DayOfWeek.MONDAY, 0, 0, 2, 0));
        Branch tashkentBranch = branch(BranchStatus.OPEN, false, schedule, TASHKENT.getId());
        Branch utcBranch = branch(BranchStatus.OPEN, false, schedule, UTC);

        // Act & Assert
        assertThat(tashkentBranch.openAt(mondayEarlyInTashkent)).isTrue();
        assertThat(utcBranch.openAt(mondayEarlyInTashkent)).isFalse();
    }

    private static Branch branch(
            BranchStatus status,
            boolean open24x7,
            List<OpeningHours> openingHours,
            String timezone) {
        Branch branch = new Branch();
        branch.setStatus(status);
        branch.setOpen24x7(open24x7);
        branch.setOpeningHours(openingHours);
        branch.setTimezone(timezone);
        return branch;
    }

    private static OpeningHours hours(
            DayOfWeek dayOfWeek, int opensAtHour, int opensAtMinute, int closesAtHour, int closesAtMinute) {
        return new OpeningHours(
                dayOfWeek,
                LocalTime.of(opensAtHour, opensAtMinute),
                LocalTime.of(closesAtHour, closesAtMinute));
    }

    private static ZonedDateTime mondayAt(int hour, int minute) {
        return ZonedDateTime.of(2026, 12, 7, hour, minute, 0, 0, TASHKENT);
    }

    private static ZonedDateTime sundayAt(int hour, int minute) {
        return ZonedDateTime.of(2026, 12, 6, hour, minute, 0, 0, TASHKENT);
    }
}
