package com.fudly.merchant.shared.outbox;

import com.fudly.common.merchant.MerchantUpsertedEvent;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mapstruct.factory.Mappers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MerchantEventMapperTest {
    private final MerchantEventMapper mapper = Mappers.getMapper(MerchantEventMapper.class);

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "SUSPENDED", "CLOSED"})
    void toEvent_whenMerchantIsPublishedStatus_shouldMapIdentityNameAndStatus(MerchantStatus status) {
        // Arrange
        Merchant merchant = merchant(status);
        merchant.setName("Fudly Coffee");

        // Act
        MerchantUpsertedEvent event = mapper.toEvent(merchant);

        // Assert
        assertThat(event.merchantId()).isEqualTo(merchant.getId());
        assertThat(event.name()).isEqualTo("Fudly Coffee");
        assertThat(event.status()).isEqualTo(com.fudly.common.merchant.MerchantStatus.valueOf(status.name()));
    }

    @Test
    void toEvent_whenMerchantIsPendingVerification_shouldThrowIllegalArgumentException() {
        // Arrange
        Merchant merchant = merchant(MerchantStatus.PENDING_VERIFICATION);

        // Act & Assert
        assertThatThrownBy(() -> mapper.toEvent(merchant))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void toEvent_whenMerchantIsRejected_shouldThrowIllegalArgumentException() {
        // Arrange
        Merchant merchant = merchant(MerchantStatus.REJECTED);

        // Act & Assert
        assertThatThrownBy(() -> mapper.toEvent(merchant))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "REJECTED"})
    void toContractStatus_whenStatusIsNeverPublished_shouldThrowIllegalArgumentException(MerchantStatus status) {
        // Arrange
        Merchant merchant = merchant(status);

        // Act & Assert
        assertThatThrownBy(() -> mapper.toContractStatus(merchant.getStatus()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Merchant merchant(MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(UUID.randomUUID());
        merchant.setName("Merchant");
        merchant.setStatus(status);
        return merchant;
    }
}
