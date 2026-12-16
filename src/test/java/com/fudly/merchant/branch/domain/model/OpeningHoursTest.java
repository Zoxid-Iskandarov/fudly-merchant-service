package com.fudly.merchant.branch.domain.model;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpeningHoursTest {

    @Test
    void toWeekSpans_whenIntervalWithinOneDay_shouldReturnSingleSpan() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act
        List<OpeningHours.Span> spans = hours.toWeekSpans();

        // Assert
        assertThat(spans).containsExactly(new OpeningHours.Span(8 * 60, 18 * 60));
    }

    @Test
    void toWeekSpans_whenIntervalClosesNextDay_shouldReturnSingleOvernightSpan() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 22, 0, 2, 0);

        // Act
        List<OpeningHours.Span> spans = hours.toWeekSpans();

        // Assert
        assertThat(spans).containsExactly(new OpeningHours.Span(
                (int) (22 * 60),
                (int) (24 * 60 + 2 * 60)));
    }

    @Test
    void toWeekSpans_whenOpenEqualsClose_shouldReturnFullDaySpan() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 0, 0, 0, 0);

        // Act
        List<OpeningHours.Span> spans = hours.toWeekSpans();

        // Assert
        assertThat(spans).containsExactly(new OpeningHours.Span(0, OpeningHours.MINUTES_PER_DAY));
    }

    @Test
    void toWeekSpans_whenIntervalCrossesWeekBoundary_shouldSplitIntoTwoSpans() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.SUNDAY, 22, 0, 2, 0);

        // Act
        List<OpeningHours.Span> spans = hours.toWeekSpans();

        // Assert
        assertThat(spans).containsExactly(
                new OpeningHours.Span(OpeningHours.MINUTES_PER_WEEK - 2 * 60, OpeningHours.MINUTES_PER_WEEK),
                new OpeningHours.Span(0, 2 * 60));
    }

    @Test
    void toWeekSpans_whenIntervalEndsExactlyAtWeekBoundary_shouldReturnSingleSpan() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.SUNDAY, 22, 0, 0, 0);

        // Act
        List<OpeningHours.Span> spans = hours.toWeekSpans();

        // Assert
        assertThat(spans).containsExactly(new OpeningHours.Span(
                OpeningHours.MINUTES_PER_WEEK - 2 * 60,
                OpeningHours.MINUTES_PER_WEEK));
    }

    @Test
    void covers_whenTimeIsWithinSameDayInterval_shouldReturnTrue() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 12, 0))).isTrue();
    }

    @Test
    void covers_whenTimeIsAtIntervalBoundary_shouldRespectOpenAndClose() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 7, 59))).isFalse();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 8, 0))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 17, 59))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 18, 0))).isFalse();
    }

    @Test
    void covers_whenIntervalClosesNextDay_shouldCoverNextDayUntilClosingTime() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.SUNDAY, 22, 0, 2, 0);

        // Act & Assert
        assertThat(hours.covers(minuteOf(DayOfWeek.SUNDAY, 23, 0))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 0, 0))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 1, 59))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 2, 0))).isFalse();
    }

    @Test
    void covers_whenOpenEqualsClose_shouldCoverOnlyThatDay() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 0, 0, 0, 0);

        // Act & Assert
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 0, 0))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.MONDAY, 23, 59))).isTrue();
        assertThat(hours.covers(minuteOf(DayOfWeek.TUESDAY, 0, 0))).isFalse();
    }

    @Test
    void covers_whenTimeIsOnDifferentDayAtSameTime_shouldReturnFalse() {
        // Arrange
        OpeningHours hours = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(hours.covers(minuteOf(DayOfWeek.TUESDAY, 12, 0))).isFalse();
    }

    @Test
    void overlaps_whenIntervalsOverlapOnSameDay_shouldReturnTrue() {
        // Arrange
        OpeningHours first = hours(DayOfWeek.MONDAY, 8, 0, 11, 0);
        OpeningHours second = hours(DayOfWeek.MONDAY, 9, 0, 10, 0);

        // Act & Assert
        assertThat(first.overlaps(second)).isTrue();
        assertThat(second.overlaps(first)).isTrue();
    }

    @Test
    void overlaps_whenIntervalsAreDuplicates_shouldReturnTrue() {
        // Arrange
        OpeningHours interval = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(interval.overlaps(interval)).isTrue();
    }

    @Test
    void overlaps_whenIntervalsOnlyTouch_shouldReturnFalse() {
        // Arrange
        OpeningHours morning = hours(DayOfWeek.FRIDAY, 8, 0, 11, 0);
        OpeningHours evening = hours(DayOfWeek.FRIDAY, 11, 0, 18, 0);

        // Act & Assert
        assertThat(morning.overlaps(evening)).isFalse();
        assertThat(evening.overlaps(morning)).isFalse();
    }

    @Test
    void overlaps_whenIntervalsAreDisjointOnSameDay_shouldReturnFalse() {
        // Arrange
        OpeningHours morning = hours(DayOfWeek.FRIDAY, 8, 0, 11, 0);
        OpeningHours evening = hours(DayOfWeek.FRIDAY, 14, 0, 18, 0);

        // Act & Assert
        assertThat(morning.overlaps(evening)).isFalse();
    }

    @Test
    void overlaps_whenSameTimesOnDifferentDays_shouldReturnFalse() {
        // Arrange
        OpeningHours monday = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);
        OpeningHours tuesday = hours(DayOfWeek.TUESDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(monday.overlaps(tuesday)).isFalse();
    }

    @Test
    void overlaps_whenOvernightIntervalOverlapsNextDayMorning_shouldReturnTrue() {
        // Arrange
        OpeningHours overnight = hours(DayOfWeek.SUNDAY, 22, 0, 2, 0);
        OpeningHours earlyMorning = hours(DayOfWeek.MONDAY, 1, 0, 3, 0);

        // Act & Assert
        assertThat(overnight.overlaps(earlyMorning)).isTrue();
        assertThat(earlyMorning.overlaps(overnight)).isTrue();
    }

    @Test
    void overlaps_whenOvernightIntervalTouchesNextDayMorning_shouldReturnFalse() {
        // Arrange
        OpeningHours overnight = hours(DayOfWeek.SUNDAY, 22, 0, 2, 0);
        OpeningHours afterOvernight = hours(DayOfWeek.MONDAY, 2, 0, 3, 0);

        // Act & Assert
        assertThat(overnight.overlaps(afterOvernight)).isFalse();
    }

    @Test
    void overlaps_whenFullDayIntervalAndAnotherIntervalSameDay_shouldReturnTrue() {
        // Arrange
        OpeningHours fullDay = hours(DayOfWeek.MONDAY, 0, 0, 0, 0);
        OpeningHours interval = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act & Assert
        assertThat(fullDay.overlaps(interval)).isTrue();
    }

    @Test
    void spanContains_whenMinuteIsAtBoundaries_shouldRespectHalfOpenRange() {
        // Arrange
        OpeningHours.Span span = new OpeningHours.Span(100, 200);

        // Act & Assert
        assertThat(span.contains(99)).isFalse();
        assertThat(span.contains(100)).isTrue();
        assertThat(span.contains(199)).isTrue();
        assertThat(span.contains(200)).isFalse();
    }

    @Test
    void spanOverlaps_whenSpansOnlyTouch_shouldReturnFalse() {
        // Arrange
        OpeningHours.Span first = new OpeningHours.Span(100, 200);
        OpeningHours.Span second = new OpeningHours.Span(200, 300);

        // Act & Assert
        assertThat(first.overlaps(second)).isFalse();
        assertThat(second.overlaps(first)).isFalse();
    }

    @Test
    void spanOverlaps_whenSpansIntersect_shouldReturnTrue() {
        // Arrange
        OpeningHours.Span first = new OpeningHours.Span(100, 200);
        OpeningHours.Span second = new OpeningHours.Span(150, 250);

        // Act & Assert
        assertThat(first.overlaps(second)).isTrue();
        assertThat(second.overlaps(first)).isTrue();
    }

    @Test
    void spanOverlaps_whenOneSpanContainsAnother_shouldReturnTrue() {
        // Arrange
        OpeningHours.Span outer = new OpeningHours.Span(100, 300);
        OpeningHours.Span inner = new OpeningHours.Span(150, 200);

        // Act & Assert
        assertThat(outer.overlaps(inner)).isTrue();
        assertThat(inner.overlaps(outer)).isTrue();
    }

    private static OpeningHours hours(
            DayOfWeek dayOfWeek, int opensAtHour, int opensAtMinute, int closesAtHour, int closesAtMinute) {
        return new OpeningHours(
                dayOfWeek,
                LocalTime.of(opensAtHour, opensAtMinute),
                LocalTime.of(closesAtHour, closesAtMinute));
    }

    private static int minuteOf(DayOfWeek dayOfWeek, int hour, int minute) {
        return (dayOfWeek.getValue() - 1) * OpeningHours.MINUTES_PER_DAY
                + hour * 60
                + minute;
    }
}
