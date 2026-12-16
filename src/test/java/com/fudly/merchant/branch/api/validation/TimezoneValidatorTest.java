package com.fudly.merchant.branch.api.validation;

import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class TimezoneValidatorTest {

    private static final Validator BEAN_VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private final TimezoneValidator validator = new TimezoneValidator();

    @Test
    void isValid_whenTimezoneIsNull_shouldReturnTrue() {
        // Arrange
        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

        // Act
        boolean result = validator.isValid(null, context);

        // Assert
        assertThat(result).isTrue();
        verifyNoInteractions(context);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Asia/Tashkent", "Europe/Berlin", "America/New_York", "UTC"})
    void isValid_whenTimezoneIsKnown_shouldReturnTrue(String timezone) {
        // Arrange
        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

        // Act
        boolean result = validator.isValid(timezone, context);

        // Assert
        assertThat(result).isTrue();
        verifyNoInteractions(context);
    }

    @Test
    void isValid_whenTimezoneIsUnknown_shouldReturnFalseAndAddViolation() {
        // Arrange
        String timezone = "Mars/Olympus";

        // Act
        String message = assertInvalid(timezone);

        // Assert
        assertThat(message).isEqualTo("Unknown timezone: " + timezone);
    }

    @Test
    void isValid_whenTimezoneIsFixedOffset_shouldReturnFalseAndAddViolation() {
        // Arrange
        String timezone = "+05:00";

        // Act
        String message = assertInvalid(timezone);

        // Assert
        assertThat(message).isEqualTo("Unknown timezone: " + timezone);
    }

    @Test
    void isValid_whenTimezoneIsBlank_shouldReturnFalse() {
        // Arrange
        String timezone = "";

        // Act
        String message = assertInvalid(timezone);

        // Assert
        assertThat(message).contains("Unknown timezone");
    }

    @Test
    void validate_whenCreateRequestHasKnownTimezone_shouldReturnNoViolations() {
        // Arrange
        CreateBranchRequest request = createRequest("Asia/Tashkent");

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).isEmpty();
    }

    @Test
    void validate_whenCreateRequestHasNullTimezone_shouldReturnNoViolations() {
        // Arrange
        CreateBranchRequest request = createRequest(null);

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).isEmpty();
    }

    @Test
    void validate_whenCreateRequestHasUnknownTimezone_shouldReturnTimezoneViolation() {
        // Arrange
        CreateBranchRequest request = createRequest("Mars/Olympus");

        // Act
        Set<ConstraintViolation<CreateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).hasSize(1);
        ConstraintViolation<CreateBranchRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath()).hasToString("timezone");
        assertThat(violation.getMessage()).isEqualTo("Unknown timezone: Mars/Olympus");
    }

    @Test
    void validate_whenUpdateRequestHasUnknownTimezone_shouldReturnTimezoneViolation() {
        // Arrange
        UpdateBranchRequest request = new UpdateBranchRequest(
                "Address", 41.0, 69.0, "Mars/Olympus", false, List.of());

        // Act
        Set<ConstraintViolation<UpdateBranchRequest>> violations = BEAN_VALIDATOR.validate(request);

        // Assert
        assertThat(violations).hasSize(1);
        ConstraintViolation<UpdateBranchRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath()).hasToString("timezone");
        assertThat(violation.getMessage()).isEqualTo("Unknown timezone: Mars/Olympus");
    }

    private String assertInvalid(String timezone) {
        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);
        ConstraintValidatorContext.ConstraintViolationBuilder builder =
                mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);
        doReturn(builder).when(context).buildConstraintViolationWithTemplate(anyString());

        boolean result = validator.isValid(timezone, context);

        assertThat(result).isFalse();
        verify(context).disableDefaultConstraintViolation();
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(context).buildConstraintViolationWithTemplate(message.capture());
        verify(builder).addConstraintViolation();
        return message.getValue();
    }

    private static CreateBranchRequest createRequest(String timezone) {
        return new CreateBranchRequest(
                "Address", 41.0, 69.0, timezone, false, List.of());
    }
}
