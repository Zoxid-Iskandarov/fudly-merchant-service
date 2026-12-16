package com.fudly.merchant.branch.api.mapper;

import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BranchMapperTest {
    private static final String TASHKENT = "Asia/Tashkent";
    private static final String BERLIN = "Europe/Berlin";
    private static final Instant MONDAY_NOON_TASHKENT = Instant.parse("2026-12-07T07:00:00Z");
    private static final OpeningHours MONDAY_HOURS = new OpeningHours(
            DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(18, 0));
    private static final OpeningHours TUESDAY_HOURS = new OpeningHours(
            DayOfWeek.TUESDAY, LocalTime.of(10, 0), LocalTime.of(16, 0));

    private final BranchMapper mapper = Mappers.getMapper(BranchMapper.class);

    @Test
    void toEntity_whenAllFieldsProvided_shouldMapRequestFieldsAndLeaveServerFieldsEmpty() {
        // Arrange
        CreateBranchRequest request = new CreateBranchRequest(
                "Address", 41.311, 69.24, TASHKENT, false, List.of(MONDAY_HOURS));

        // Act
        Branch branch = mapper.toEntity(request);

        // Assert
        assertThat(branch.getAddress()).isEqualTo("Address");
        assertThat(branch.getLatitude()).isEqualTo(41.311);
        assertThat(branch.getLongitude()).isEqualTo(69.24);
        assertThat(branch.getTimezone()).isEqualTo(TASHKENT);
        assertThat(branch.isOpen24x7()).isFalse();
        assertThat(branch.getOpeningHours()).containsExactly(MONDAY_HOURS);
        assertThat(branch.getId()).isNull();
        assertThat(branch.getMerchant()).isNull();
        assertThat(branch.getStatus()).isNull();
        assertThat(branch.getVersion()).isNull();
        assertThat(branch.getCreatedAt()).isNull();
        assertThat(branch.getUpdatedAt()).isNull();
    }

    @Test
    void toEntity_whenTimezoneIsNull_shouldUseDefaultTimezone() {
        // Arrange
        CreateBranchRequest request = new CreateBranchRequest(
                "Address", 41.311, 69.24, null, false, List.of());

        // Act
        Branch branch = mapper.toEntity(request);

        // Assert
        assertThat(branch.getTimezone()).isEqualTo(Branch.DEFAULT_TIMEZONE);
    }

    @Test
    void toEntity_whenOpen24x7_shouldMapOpen24x7AndOpeningHours() {
        // Arrange
        CreateBranchRequest request = new CreateBranchRequest(
                "Address", 41.311, 69.24, TASHKENT, true, List.of(MONDAY_HOURS));

        // Act
        Branch branch = mapper.toEntity(request);

        // Assert
        assertThat(branch.isOpen24x7()).isTrue();
        assertThat(branch.getOpeningHours()).containsExactly(MONDAY_HOURS);
    }

    @Test
    void updateEntity_whenRequestProvided_shouldMapEditableFieldsAndPreserveServerManagedFields() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID());
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant);
        branch.setStatus(BranchStatus.OPEN);
        branch.setVersion(3L);
        branch.setCreatedAt(Instant.parse("2026-12-01T10:00:00Z"));
        branch.setUpdatedAt(Instant.parse("2026-12-02T10:00:00Z"));
        UpdateBranchRequest request = new UpdateBranchRequest(
                "New address", 40.0, 68.0, BERLIN, true, List.of(TUESDAY_HOURS));

        // Act
        mapper.updateEntity(request, branch);

        // Assert
        assertThat(branch.getAddress()).isEqualTo("New address");
        assertThat(branch.getLatitude()).isEqualTo(40.0);
        assertThat(branch.getLongitude()).isEqualTo(68.0);
        assertThat(branch.getTimezone()).isEqualTo(BERLIN);
        assertThat(branch.isOpen24x7()).isTrue();
        assertThat(branch.getOpeningHours()).containsExactly(TUESDAY_HOURS);
        assertThat(branch.getId()).isEqualTo(branchId);
        assertThat(branch.getMerchant()).isSameAs(merchant);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(branch.getVersion()).isEqualTo(3L);
        assertThat(branch.getCreatedAt()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
        assertThat(branch.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-02T10:00:00Z"));
    }

    @Test
    void updateEntity_whenOpeningHoursAreNull_shouldClearOpeningHours() {
        // Arrange
        Branch branch = new Branch();
        branch.setOpeningHours(List.of(MONDAY_HOURS));
        UpdateBranchRequest request = new UpdateBranchRequest(
                "Address", 41.311, 69.24, TASHKENT, true, null);

        // Act
        mapper.updateEntity(request, branch);

        // Assert
        assertThat(branch.isOpen24x7()).isTrue();
        assertThat(branch.getOpeningHours()).isNull();
    }

    @Test
    void toResponse_whenBranchOpenAndWithinSchedule_shouldMapAllFieldsWithOpenNowTrue() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Branch branch = branch(branchId, merchantId, BranchStatus.OPEN, false, List.of(MONDAY_HOURS));

        // Act
        BranchResponse response = mapper.toResponse(branch, MONDAY_NOON_TASHKENT);

        // Assert
        assertThat(response.id()).isEqualTo(branchId);
        assertThat(response.merchantId()).isEqualTo(merchantId);
        assertThat(response.address()).isEqualTo("Address");
        assertThat(response.latitude()).isEqualTo(41.311);
        assertThat(response.longitude()).isEqualTo(69.24);
        assertThat(response.timezone()).isEqualTo(TASHKENT);
        assertThat(response.open24x7()).isFalse();
        assertThat(response.openNow()).isTrue();
        assertThat(response.openingHours()).containsExactly(MONDAY_HOURS);
        assertThat(response.status()).isEqualTo(BranchStatus.OPEN);
    }

    @Test
    void toResponse_whenBranchOutsideSchedule_shouldSetOpenNowFalse() {
        // Arrange
        Branch branch = branch(
                UUID.randomUUID(), UUID.randomUUID(), BranchStatus.OPEN, false, List.of(MONDAY_HOURS));

        // Act
        BranchResponse response = mapper.toResponse(
                branch, MONDAY_NOON_TASHKENT.plusSeconds(6 * 60 * 60));

        // Assert
        assertThat(response.openNow()).isFalse();
    }

    @Test
    void toResponse_whenBranchOpen24x7_shouldMapFlagAndOpenNowTrue() {
        // Arrange
        Branch branch = branch(
                UUID.randomUUID(), UUID.randomUUID(), BranchStatus.OPEN, true, List.of());

        // Act
        BranchResponse response = mapper.toResponse(branch, MONDAY_NOON_TASHKENT);

        // Assert
        assertThat(response.open24x7()).isTrue();
        assertThat(response.openNow()).isTrue();
    }

    @Test
    void toResponse_whenBranchIsTemporarilyClosed_shouldSetOpenNowFalse() {
        // Arrange
        Branch branch = branch(
                UUID.randomUUID(), UUID.randomUUID(), BranchStatus.TEMPORARILY_CLOSED, true, List.of());

        // Act
        BranchResponse response = mapper.toResponse(branch, MONDAY_NOON_TASHKENT);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(response.openNow()).isFalse();
    }

    private static Branch branch(
            UUID branchId,
            UUID merchantId,
            BranchStatus status,
            boolean open24x7,
            List<OpeningHours> openingHours) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant(merchantId));
        branch.setAddress("Address");
        branch.setLatitude(41.311);
        branch.setLongitude(69.24);
        branch.setTimezone(TASHKENT);
        branch.setStatus(status);
        branch.setOpen24x7(open24x7);
        branch.setOpeningHours(openingHours);
        return branch;
    }

    private static Merchant merchant(UUID merchantId) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        return merchant;
    }
}
