package com.fudly.merchant.branch.domain.model;

import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

public record OpeningHours(
        @NotNull
        DayOfWeek dayOfWeek,

        @NotNull
        LocalTime opensAt,

        @NotNull
        LocalTime closesAt) {

    public static final int MINUTES_PER_DAY = 24 * 60;
    public static final int MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY;
    public static final int MAX_INTERVALS_PER_DAY = 3;
    public static final int MAX_INTERVALS_TOTAL = 7 * MAX_INTERVALS_PER_DAY;

    public List<Span> toWeekSpans() {
        int opensAtMinute = opensAt.toSecondOfDay() / 60;
        int duration = closesAt.toSecondOfDay() / 60 - opensAtMinute;

        if (duration <= 0) {
            duration += MINUTES_PER_DAY;
        }

        int start = (dayOfWeek.getValue() - 1) * MINUTES_PER_DAY + opensAtMinute;
        int end = start + duration;

        if (end <= MINUTES_PER_WEEK) {
            return List.of(new Span(start, end));
        }

        return List.of(
                new Span(start, MINUTES_PER_WEEK),
                new Span(0, end - MINUTES_PER_WEEK));
    }

    public boolean covers(int minuteOfWeek) {
        return toWeekSpans().stream()
                .anyMatch(span -> span.contains(minuteOfWeek));
    }

    public boolean overlaps(OpeningHours other) {
        return toWeekSpans().stream()
                .anyMatch(span -> other.toWeekSpans()
                        .stream()
                        .anyMatch(span::overlaps));
    }

    public record Span(int start, int end) {

        public boolean contains(int minuteOfWeek) {
            return start <= minuteOfWeek && minuteOfWeek < end;
        }

        public boolean overlaps(Span other) {
            return start < other.end && other.start < end;
        }
    }
}
