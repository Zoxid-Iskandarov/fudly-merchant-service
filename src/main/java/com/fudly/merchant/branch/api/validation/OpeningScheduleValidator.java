package com.fudly.merchant.branch.api.validation;

import com.fudly.merchant.branch.domain.model.OpeningHours;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.time.DayOfWeek;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class OpeningScheduleValidator implements ConstraintValidator<ValidOpeningSchedule, List<OpeningHours>> {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    @Override
    public boolean isValid(List<OpeningHours> openingHours, ConstraintValidatorContext context) {
        if (openingHours == null || openingHours.isEmpty()) {
            return true;
        }

        List<OpeningHours> complete = openingHours.stream()
                .filter(Objects::nonNull)
                .filter(OpeningScheduleValidator::isComplete)
                .toList();

        return hasAllowedIntervalsPerDay(complete, context) && hasNoOverlaps(complete, context);
    }

    private static boolean isComplete(OpeningHours hours) {
        return hours.dayOfWeek() != null && hours.opensAt() != null && hours.closesAt() != null;
    }

    private boolean hasAllowedIntervalsPerDay(List<OpeningHours> openingHours, ConstraintValidatorContext context) {
        Map<DayOfWeek, Long> intervalsPerDay = new EnumMap<>(DayOfWeek.class);
        for (OpeningHours hours : openingHours) {
            intervalsPerDay.merge(hours.dayOfWeek(), 1L, Long::sum);
        }

        for (Map.Entry<DayOfWeek, Long> entry : intervalsPerDay.entrySet()) {
            if (entry.getValue() > OpeningHours.MAX_INTERVALS_PER_DAY) {
                return fail(context, "%s has %d intervals, at most %d are allowed"
                        .formatted(entry.getKey(), entry.getValue(), OpeningHours.MAX_INTERVALS_PER_DAY));
            }
        }

        return true;
    }

    private boolean hasNoOverlaps(List<OpeningHours> openingHours, ConstraintValidatorContext context) {
        for (int i = 0; i < openingHours.size(); i++) {
            OpeningHours first = openingHours.get(i);
            for (int j = i + 1; j < openingHours.size(); j++) {
                OpeningHours second = openingHours.get(j);
                if (first.overlaps(second)) {
                    return fail(context, "Intervals overlap: %s".formatted(describe(first, second)));
                }
            }
        }

        return true;
    }

    private String describe(OpeningHours first, OpeningHours second) {
        return "%s %s-%s and %s %s-%s".formatted(
                first.dayOfWeek(), TIME_FORMAT.format(first.opensAt()), TIME_FORMAT.format(first.closesAt()),
                second.dayOfWeek(), TIME_FORMAT.format(second.opensAt()), TIME_FORMAT.format(second.closesAt()));
    }

    private boolean fail(ConstraintValidatorContext context, String message) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(message).addConstraintViolation();
        return false;
    }
}
