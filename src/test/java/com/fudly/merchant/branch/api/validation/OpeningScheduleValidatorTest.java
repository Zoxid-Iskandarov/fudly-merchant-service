package com.fudly.merchant.branch.api.validation;

import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OpeningScheduleValidatorTest {

    private static final Validator BEAN_VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private final OpeningScheduleValidator validator = new OpeningScheduleValidator();

    @Test
    void isValid_whenScheduleIsNull_shouldReturnTrue() {
        // Act & Assert
        assertValid(null);
    }

    @Test
    void isValid_whenScheduleIsEmpty_shouldReturnTrue() {
        // Act & Assert
        assertValid(List.of());
    }

    @Test
    void isValid_whenSplitShiftProvided_shouldReturnTrue() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.FRIDAY, 8, 0, 11, 0),
                hours(DayOfWeek.FRIDAY, 14, 0, 18, 0),
                hours(DayOfWeek.SATURDAY, 10, 0, 16, 0));

        // Act & Assert
        assertValid(openingHours);
    }

    @Test
    void isValid_whenIntervalsOnlyTouch_shouldReturnTrue() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.FRIDAY, 8, 0, 11, 0),
                hours(DayOfWeek.FRIDAY, 11, 0, 18, 0));

        // Act & Assert
        assertValid(openingHours);
    }

    @Test
    void isValid_whenIntervalsAcrossMidnightOnlyTouch_shouldReturnTrue() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.SUNDAY, 22, 0, 2, 0),
                hours(DayOfWeek.MONDAY, 2, 0, 6, 0));

        // Act & Assert
        assertValid(openingHours);
    }

    @Test
    void isValid_whenSameTimesOnDifferentDays_shouldReturnTrue() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.MONDAY, 8, 0, 18, 0),
                hours(DayOfWeek.TUESDAY, 8, 0, 18, 0));

        // Act & Assert
        assertValid(openingHours);
    }

    @Test
    void isValid_whenDayHasMaximumAllowedIntervals_shouldReturnTrue() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.MONDAY, 1, 0, 2, 0),
                hours(DayOfWeek.MONDAY, 3, 0, 4, 0),
                hours(DayOfWeek.MONDAY, 5, 0, 6, 0));

        // Act & Assert
        assertValid(openingHours);
    }

    @Test
    void isValid_whenIntervalIsIncomplete_shouldIgnoreIt() {
        // Arrange
        OpeningHours incomplete = new OpeningHours(DayOfWeek.MONDAY, null, LocalTime.of(18, 0));

        // Act & Assert
        assertValid(List.of(incomplete));
    }

    @Test
    void isValid_whenIntervalsOverlap_shouldReturnFalseAndDescribeViolation() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.MONDAY, 8, 0, 11, 0),
                hours(DayOfWeek.MONDAY, 9, 0, 10, 0));

        // Act
        String message = assertInvalid(openingHours);

        // Assert
        assertThat(message)
                .contains("Intervals overlap")
                .contains("MONDAY 08:00-11:00")
                .contains("MONDAY 09:00-10:00");
    }

    @Test
    void isValid_whenIntervalsOverlapAcrossMidnight_shouldReturnFalse() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.SUNDAY, 22, 0, 2, 0),
                hours(DayOfWeek.MONDAY, 1, 0, 3, 0));

        // Act
        String message = assertInvalid(openingHours);

        // Assert
        assertThat(message).contains("Intervals overlap");
    }

    @Test
    void isValid_whenDuplicateIntervalsProvided_shouldReturnFalse() {
        // Arrange
        OpeningHours interval = hours(DayOfWeek.MONDAY, 8, 0, 18, 0);

        // Act
        String message = assertInvalid(List.of(interval, interval));

        // Assert
        assertThat(message).contains("Intervals overlap");
    }

    @Test
    void isValid_whenDayHasMoreThanMaximumIntervals_shouldReturnFalse() {
        // Arrange
        List<OpeningHours> openingHours = List.of(
                hours(DayOfWeek.MONDAY, 1, 0, 2, 0),
                hours(DayOfWeek.MONDAY, 3, 0, 4, 0),
                hours(DayOfWeek.MONDAY, 5, 0, 6, 0),
                hours(DayOfWeek.MONDAY, 7, 0, 8, 0));

        // Act
        String message = assertInvalid(openingHours);

        // Assert
        assertThat(message)
                .contains("MONDAY has 4 intervals")
                .contains("at most 3 are allowed");
    }

    @Test
    void validate_whenCreateRequestHasValidSchedule_shouldReturnNoViolations() {
        // Arrange
        CreateBranchRequest request = createRequest(false, List.of(
                hours(DayOfWeek.FRIDAY, 8, 0, 11, 0),
                hours(DayOfWeek.FRIDAY, 11, 0, 18, 0)));

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).isEmpty();
    }

    @Test
    void validate_whenCreateRequestHasOverlappingSchedule_shouldReturnOpeningHoursViolation() {
        // Arrange
        CreateBranchRequest request = createRequest(false, List.of(
                hours(DayOfWeek.MONDAY, 8, 0, 11, 0),
                hours(DayOfWeek.MONDAY, 9, 0, 10, 0)));

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).hasSize(1);
        ConstraintViolation<CreateBranchRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath()).hasToString("openingHours");
        assertThat(violation.getMessage()).contains("Intervals overlap");
    }

    @Test
    void validate_whenUpdateRequestHasOverlappingSchedule_shouldReturnOpeningHoursViolation() {
        // Arrange
        UpdateBranchRequest request = new UpdateBranchRequest(
                "Address", 41.0, 69.0, "Asia/Tashkent", false, List.of(
                hours(DayOfWeek.MONDAY, 8, 0, 11, 0),
                hours(DayOfWeek.MONDAY, 10, 0, 12, 0)));

        // Act
        Set<ConstraintViolation<UpdateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).hasSize(1);
        ConstraintViolation<UpdateBranchRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath()).hasToString("openingHours");
        assertThat(violation.getMessage()).contains("Intervals overlap");
    }

    @Test
    void validate_whenCreateRequestHasOpen24x7WithSchedule_shouldReturnScheduleConsistentViolation() {
        // Arrange
        CreateBranchRequest request = createRequest(true, List.of(
                hours(DayOfWeek.MONDAY, 8, 0, 18, 0)));

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).hasSize(1);
        ConstraintViolation<CreateBranchRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath()).hasToString("scheduleConsistent");
        assertThat(violation.getMessage()).isEqualTo("openingHours must be empty when open24x7 is true");
    }

    @Test
    void validate_whenCreateRequestHasOpen24x7WithoutSchedule_shouldReturnNoViolations() {
        // Act & Assert
        assertThat(BEAN_VALIDATOR.validate(createRequest(true, null))).isEmpty();
        assertThat(BEAN_VALIDATOR.validate(createRequest(true, List.of()))).isEmpty();
    }

    @Test
    void validate_whenCreateRequestHasNullInterval_shouldReturnOpeningHoursViolation() {
        // Arrange
        CreateBranchRequest request = createRequest(false, Collections.singletonList(null));

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).isNotEmpty();
        assertThat(violations)
                .anySatisfy(violation -> {
                    assertThat(violation.getPropertyPath().toString()).contains("openingHours");
                    assertThat(violation.getMessage()).contains("null");
                });
    }

    @Test
    void validate_whenCreateRequestExceedsTotalIntervals_shouldReturnTotalSizeViolation() {
        // Arrange
        List<OpeningHours> openingHours = new ArrayList<>();
        for (DayOfWeek dayOfWeek : DayOfWeek.values()) {
            openingHours.add(hours(dayOfWeek, 1, 0, 2, 0));
            openingHours.add(hours(dayOfWeek, 3, 0, 4, 0));
            openingHours.add(hours(dayOfWeek, 5, 0, 6, 0));
        }
        openingHours.add(hours(DayOfWeek.MONDAY, 7, 0, 8, 0));
        CreateBranchRequest request = createRequest(false, openingHours);

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations)
                .anySatisfy(violation -> assertThat(
                        violation.getConstraintDescriptor().getAnnotation().annotationType())
                        .isEqualTo(Size.class));
    }

    private void assertValid(List<OpeningHours> openingHours) {
        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

        boolean result = validator.isValid(openingHours, context);

        assertThat(result).isTrue();
        verifyNoInteractions(context);
    }

    private String assertInvalid(List<OpeningHours> openingHours) {
        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);
        ConstraintValidatorContext.ConstraintViolationBuilder builder =
                mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);
        doReturn(builder).when(context).buildConstraintViolationWithTemplate(anyString());

        boolean result = validator.isValid(openingHours, context);

        assertThat(result).isFalse();
        verify(context).disableDefaultConstraintViolation();
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(context).buildConstraintViolationWithTemplate(message.capture());
        verify(builder).addConstraintViolation();
        return message.getValue();
    }

    private static CreateBranchRequest createRequest(
            boolean open24x7, List<OpeningHours> openingHours) {
        return new CreateBranchRequest(
                "Address", 41.0, 69.0, "Asia/Tashkent", open24x7, openingHours);
    }

    private static OpeningHours hours(
            DayOfWeek dayOfWeek, int opensAtHour, int opensAtMinute, int closesAtHour, int closesAtMinute) {
        return new OpeningHours(
                dayOfWeek,
                LocalTime.of(opensAtHour, opensAtMinute),
                LocalTime.of(closesAtHour, closesAtMinute));
    }
}
