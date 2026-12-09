package com.fudly.merchant.branch.domain.model;

import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalTime;

public record OpeningHours(
        @NotNull
        DayOfWeek dayOfWeek,

        @NotNull
        LocalTime opensAt,

        @NotNull
        LocalTime closesAt) {
}
