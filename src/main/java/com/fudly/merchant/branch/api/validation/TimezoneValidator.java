package com.fudly.merchant.branch.api.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.time.ZoneId;
import java.util.Set;

public class TimezoneValidator implements ConstraintValidator<ValidTimezone, String> {
    private static final Set<String> ZONE_IDS = Set.copyOf(ZoneId.getAvailableZoneIds());

    @Override
    public boolean isValid(String timezone, ConstraintValidatorContext context) {
        if (timezone == null || ZONE_IDS.contains(timezone)) {
            return true;
        }

        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate("Unknown timezone: %s".formatted(timezone))
                .addConstraintViolation();
        return false;
    }
}
