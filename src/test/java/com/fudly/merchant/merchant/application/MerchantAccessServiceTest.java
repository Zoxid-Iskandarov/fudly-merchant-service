package com.fudly.merchant.merchant.application;

import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class MerchantAccessServiceTest {

    @InjectMocks
    private MerchantAccessService merchantAccessService;

    @Test
    void assertOwner_whenOwnerMatches_shouldNotThrow() {
        // Arrange
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), ownerId);

        // Act & Assert
        assertThatCode(() -> merchantAccessService.assertOwner(merchant, ownerId))
                .doesNotThrowAnyException();
    }

    @Test
    void assertOwner_whenOwnerDiffers_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID());

        // Act & Assert
        assertThatThrownBy(() -> merchantAccessService.assertOwner(merchant, UUID.randomUUID()))
                .isInstanceOf(MerchantAccessDeniedException.class)
                .hasMessageContaining(merchantId.toString());
    }

    @Test
    void assertOwner_whenMerchantOwnerIsNull_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, null);

        // Act & Assert
        assertThatThrownBy(() -> merchantAccessService.assertOwner(merchant, UUID.randomUUID()))
                .isInstanceOf(MerchantAccessDeniedException.class)
                .hasMessageContaining(merchantId.toString());
    }

    private Merchant merchant(UUID merchantId, UUID ownerId) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setOwnerId(ownerId);
        return merchant;
    }
}
