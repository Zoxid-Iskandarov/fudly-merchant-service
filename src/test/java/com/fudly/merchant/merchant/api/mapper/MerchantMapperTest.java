package com.fudly.merchant.merchant.api.mapper;

import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MerchantMapperTest {
    private static final String NAME = "Fudly Coffee";
    private static final String DESCRIPTION = "Coffee and bakery";
    private static final String PHONE = "+998900000000";
    private static final String EMAIL = "merchant@fudly.test";

    private final MerchantMapper mapper = Mappers.getMapper(MerchantMapper.class);

    @Test
    void toEntity_whenValidRequest_shouldMapOnlyBusinessFields() {
        // Arrange
        CreateMerchantRequest request = new CreateMerchantRequest(NAME, DESCRIPTION, PHONE, EMAIL);

        // Act
        Merchant merchant = mapper.toEntity(request);

        // Assert
        assertThat(merchant.getName()).isEqualTo(NAME);
        assertThat(merchant.getDescription()).isEqualTo(DESCRIPTION);
        assertThat(merchant.getPhone()).isEqualTo(PHONE);
        assertThat(merchant.getEmail()).isEqualTo(EMAIL);
        assertThat(merchant.getId()).isNull();
        assertThat(merchant.getOwnerId()).isNull();
        assertThat(merchant.getStatus()).isNull();
        assertThat(merchant.getVersion()).isNull();
        assertThat(merchant.getCreatedAt()).isNull();
        assertThat(merchant.getUpdatedAt()).isNull();
    }

    @Test
    void toEntity_whenDescriptionIsNull_shouldMapNullDescription() {
        // Arrange
        CreateMerchantRequest request = new CreateMerchantRequest(NAME, null, PHONE, EMAIL);

        // Act
        Merchant merchant = mapper.toEntity(request);

        // Assert
        assertThat(merchant.getDescription()).isNull();
    }

    @Test
    void updateEntity_whenValidRequest_shouldMapEditableFieldsAndPreserveServerManagedFields() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant updatedAt = Instant.parse("2026-12-02T10:00:00Z");
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setOwnerId(ownerId);
        merchant.setStatus(MerchantStatus.ACTIVE);
        merchant.setVersion(7L);
        merchant.setCreatedAt(createdAt);
        merchant.setUpdatedAt(updatedAt);
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated name", "Updated description", "+998911111111", "updated@fudly.test");

        // Act
        mapper.updateEntity(request, merchant);

        // Assert
        assertThat(merchant.getName()).isEqualTo("Updated name");
        assertThat(merchant.getDescription()).isEqualTo("Updated description");
        assertThat(merchant.getPhone()).isEqualTo("+998911111111");
        assertThat(merchant.getEmail()).isEqualTo("updated@fudly.test");
        assertThat(merchant.getId()).isEqualTo(merchantId);
        assertThat(merchant.getOwnerId()).isEqualTo(ownerId);
        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(merchant.getVersion()).isEqualTo(7L);
        assertThat(merchant.getCreatedAt()).isEqualTo(createdAt);
        assertThat(merchant.getUpdatedAt()).isEqualTo(updatedAt);
    }

    @Test
    void updateEntity_whenDescriptionIsNull_shouldClearDescription() {
        // Arrange
        Merchant merchant = new Merchant();
        merchant.setName(NAME);
        merchant.setDescription(DESCRIPTION);
        UpdateMerchantRequest request = new UpdateMerchantRequest(NAME, null, PHONE, EMAIL);

        // Act
        mapper.updateEntity(request, merchant);

        // Assert
        assertThat(merchant.getDescription()).isNull();
    }

    @Test
    void toResponse_whenMerchantProvided_shouldMapAllFields() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setName(NAME);
        merchant.setDescription(DESCRIPTION);
        merchant.setPhone(PHONE);
        merchant.setEmail(EMAIL);
        merchant.setStatus(MerchantStatus.SUSPENDED);

        // Act
        MerchantResponse response = mapper.toResponse(merchant);

        // Assert
        assertThat(response.id()).isEqualTo(merchantId);
        assertThat(response.name()).isEqualTo(NAME);
        assertThat(response.description()).isEqualTo(DESCRIPTION);
        assertThat(response.phone()).isEqualTo(PHONE);
        assertThat(response.email()).isEqualTo(EMAIL);
        assertThat(response.status()).isEqualTo(MerchantStatus.SUSPENDED);
    }
}
