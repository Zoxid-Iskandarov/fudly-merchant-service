package com.fudly.merchant.shared.outbox;

import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.common.merchant.OpeningHoursPayload;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mapstruct.factory.Mappers;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BranchEventMapperTest {
    private final BranchEventMapper mapper = Mappers.getMapper(BranchEventMapper.class);

    @Test
    void toEvent_whenBranchHasAllFieldsAndSchedule_shouldMapAllFieldsAndIntervals() {
        // Arrange
        Merchant merchant = merchant();
        Branch branch = branch(BranchStatus.OPEN, merchant);
        branch.setAddress("Amir Temur 1");
        branch.setLatitude(41.311);
        branch.setLongitude(69.24);
        branch.setTimezone("Asia/Tashkent");
        branch.setOpen24x7(false);
        branch.setOpeningHours(List.of(
                new OpeningHours(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(18, 0))));

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.branchId()).isEqualTo(branch.getId());
        assertThat(event.merchantId()).isEqualTo(merchant.getId());
        assertThat(event.address()).isEqualTo("Amir Temur 1");
        assertThat(event.latitude()).isEqualTo(41.311);
        assertThat(event.longitude()).isEqualTo(69.24);
        assertThat(event.timezone()).isEqualTo("Asia/Tashkent");
        assertThat(event.open24x7()).isFalse();
        assertThat(event.status()).isEqualTo(com.fudly.common.merchant.BranchStatus.OPEN);
        assertThat(event.openingHours()).containsExactly(
                new OpeningHoursPayload(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(18, 0)));
    }

    @ParameterizedTest
    @EnumSource(BranchStatus.class)
    void toEvent_whenBranchStatusIsAnyValue_shouldMapToMatchingContractStatus(BranchStatus status) {
        // Arrange
        Branch branch = branch(status, merchant());

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.status()).isEqualTo(com.fudly.common.merchant.BranchStatus.valueOf(status.name()));
    }

    @Test
    void toEvent_whenOpeningHoursIsNull_shouldReturnEmptyList() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, merchant());
        branch.setOpeningHours(null);

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.openingHours()).isEmpty();
    }

    @Test
    void toEvent_whenOpeningHoursIsEmpty_shouldReturnEmptyList() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, merchant());
        branch.setOpeningHours(List.of());

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.openingHours()).isEmpty();
    }

    @Test
    void toEvent_whenBranchIsOpen24x7_shouldMapFlagAndEmptySchedule() {
        // Arrange
        Branch branch = branch(BranchStatus.OPEN, merchant());
        branch.setOpen24x7(true);
        branch.setOpeningHours(List.of());

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.open24x7()).isTrue();
        assertThat(event.openingHours()).isEmpty();
    }

    @Test
    void toEvent_whenBranchHasMultipleDays_shouldPreserveAllIntervals() {
        // Arrange
        Branch branch = branch(BranchStatus.TEMPORARILY_CLOSED, merchant());
        List<OpeningHours> schedule = List.of(
                new OpeningHours(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(12, 0)),
                new OpeningHours(DayOfWeek.FRIDAY, LocalTime.of(14, 0), LocalTime.of(20, 0)),
                new OpeningHours(DayOfWeek.SUNDAY, LocalTime.of(22, 0), LocalTime.of(2, 0)));
        branch.setOpeningHours(schedule);

        // Act
        BranchUpsertedEvent event = mapper.toEvent(branch);

        // Assert
        assertThat(event.openingHours()).containsExactly(
                new OpeningHoursPayload(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(12, 0)),
                new OpeningHoursPayload(DayOfWeek.FRIDAY, LocalTime.of(14, 0), LocalTime.of(20, 0)),
                new OpeningHoursPayload(DayOfWeek.SUNDAY, LocalTime.of(22, 0), LocalTime.of(2, 0)));
    }

    private Branch branch(BranchStatus status, Merchant merchant) {
        Branch branch = new Branch();
        branch.setId(UUID.randomUUID());
        branch.setMerchant(merchant);
        branch.setAddress("Address");
        branch.setTimezone("Asia/Tashkent");
        branch.setStatus(status);
        return branch;
    }

    private Merchant merchant() {
        Merchant merchant = new Merchant();
        merchant.setId(UUID.randomUUID());
        return merchant;
    }
}
