package com.fudly.merchant.integration.branch.application;

import com.fudly.common.merchant.MerchantEventType;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.application.BranchService;
import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStatusNotAllowedException;
import com.fudly.merchant.branch.domain.exception.InvalidBranchStatusTransitionException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;

class BranchServiceIT extends IntegrationTestBase {
    private static final Instant FIXED_NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final String UPDATED_ADDRESS = "Updated address";
    private static final double LATITUDE = 41.311;
    private static final double LONGITUDE = 69.24;
    private static final double UPDATED_LATITUDE = 41.32;
    private static final double UPDATED_LONGITUDE = 69.25;
    private static final String MERCHANT_STREAM = "merchant";

    @MockitoBean
    private Clock clock;

    @Autowired
    private BranchService branchService;
    @Autowired
    private BranchRepository branchRepository;
    @Autowired
    private BranchStaffRepository branchStaffRepository;
    @Autowired
    private MerchantRepository merchantRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        doReturn(FIXED_NOW).when(clock).instant();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    // getBranchesByMerchantId

    @Test
    void getBranchesByMerchantId_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchesByMerchantId(
                merchantId, new CurrentUser(OTHER_USER_ID, false)))
                .isInstanceOf(MerchantNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getBranchesByMerchantId_whenMerchantIsHiddenAndViewerIsCustomer_shouldThrowMerchantNotFoundException(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false)))
                .isInstanceOf(MerchantNotFoundException.class);
    }

    @Test
    void getBranchesByMerchantId_whenMerchantIsHiddenAndViewerIsOwner_shouldReturnBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        givenBranch(merchant, BranchStatus.OPEN);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OWNER_ID, false));

        // Assert
        assertThat(responses).hasSize(1);
    }

    @Test
    void getBranchesByMerchantId_whenMerchantIsHiddenAndViewerIsAdmin_shouldReturnBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        givenBranch(merchant, BranchStatus.OPEN);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, true));

        // Assert
        assertThat(responses).hasSize(1);
    }

    @Test
    void getBranchesByMerchantId_whenMerchantIsHiddenAndViewerIsAssignedStaff_shouldReturnBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(STAFF_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id).containsExactly(branch.getId());
    }

    @Test
    void getBranchesByMerchantId_whenViewerIsCustomer_shouldExcludeClosedBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactlyInAnyOrder(open.getId(), temporarilyClosed.getId());
    }

    @Test
    void getBranchesByMerchantId_whenViewerIsOwner_shouldIncludeClosedBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch closed = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OWNER_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(open.getId(), closed.getId());
    }

    @Test
    void getBranchesByMerchantId_whenViewerIsAdmin_shouldIncludeClosedBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch closed = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, true));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(open.getId(), closed.getId());
    }

    @Test
    void getBranchesByMerchantId_whenViewerIsAssignedStaff_shouldExcludeClosedBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(open, STAFF_ID);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(STAFF_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactlyInAnyOrder(open.getId(), temporarilyClosed.getId());
    }

    @Test
    void getBranchesByMerchantId_whenBranchesHaveDifferentCreatedAt_shouldOrderByCreatedAtAscending() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch newest = givenBranch(merchant, BranchStatus.OPEN);
        Branch oldest = givenBranch(merchant, BranchStatus.OPEN);
        Branch middle = givenBranch(merchant, BranchStatus.OPEN);
        setCreatedAt(newest.getId(), Instant.parse("2026-01-03T10:00:00Z"));
        setCreatedAt(oldest.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(middle.getId(), Instant.parse("2026-01-02T10:00:00Z"));

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(oldest.getId(), middle.getId(), newest.getId());
    }

    @Test
    void getBranchesByMerchantId_whenBranchesHaveSameCreatedAt_shouldOrderByIdAscending() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch highId = givenBranch(merchant, BranchStatus.OPEN);
        Branch lowId = givenBranch(merchant, BranchStatus.OPEN);
        UUID fixedLowId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID fixedHighId = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        assignBranchId(lowId.getId(), fixedLowId);
        assignBranchId(highId.getId(), fixedHighId);
        Instant sameCreatedAt = Instant.parse("2026-01-01T10:00:00Z");
        setCreatedAt(fixedLowId, sameCreatedAt);
        setCreatedAt(fixedHighId, sameCreatedAt);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(fixedLowId, fixedHighId);
    }

    @Test
    void getBranchesByMerchantId_whenMerchantHasNoBranches_shouldReturnEmptyList() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(responses).isEmpty();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getBranchesByMerchantId_whenMerchantHasBranchesFromAnotherMerchant_shouldReturnOnlyOwnBranches() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch own = givenBranch(merchant, BranchStatus.OPEN);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_USER_ID);
        givenBranch(otherMerchant, BranchStatus.OPEN);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByMerchantId(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(responses).extracting(BranchResponse::id).containsExactly(own.getId());
    }

    // getBranchById

    @Test
    void getBranchById_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchById(
                branchId, new CurrentUser(OTHER_USER_ID, false)))
                .isInstanceOf(BranchNotFoundException.class);
    }

    @Test
    void getBranchById_whenMerchantIsHiddenAndViewerIsCustomer_shouldThrowBranchNotFoundException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false)))
                .isInstanceOf(BranchNotFoundException.class);
    }

    @Test
    void getBranchById_whenBranchIsClosedAndMerchantIsActive_shouldReturnClosedBranchToCustomer() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
        assertThat(response.status()).isEqualTo(BranchStatus.CLOSED);
        assertThat(response.openNow()).isFalse();
    }

    @Test
    void getBranchById_whenMerchantIsHiddenAndViewerIsOwner_shouldReturnBranch() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OWNER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
    }

    @Test
    void getBranchById_whenMerchantIsHiddenAndViewerIsAssignedStaff_shouldReturnBranch() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.REJECTED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(STAFF_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
    }

    @Test
    void getBranchById_whenBranchExists_shouldMapAllFields() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
        assertThat(response.merchantId()).isEqualTo(merchant.getId());
        assertThat(response.address()).isEqualTo(BRANCH_ADDRESS);
        assertThat(response.latitude()).isEqualTo(LATITUDE);
        assertThat(response.longitude()).isEqualTo(LONGITUDE);
        assertThat(response.timezone()).isEqualTo("Asia/Tashkent");
        assertThat(response.open24x7()).isTrue();
        assertThat(response.openingHours()).isEmpty();
        assertThat(response.status()).isEqualTo(BranchStatus.OPEN);
        assertThat(response.openNow()).isTrue();
    }

    @Test
    void getBranchById_whenBranchIsOpen24x7_shouldReturnOpenNowTrue() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isTrue();
    }

    @Test
    void getBranchById_whenBranchHasNoScheduleAndIsNotOpen24x7_shouldReturnOpenNowNull() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", false, List.of());

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isNull();
    }

    @Test
    void getBranchById_whenBranchScheduleCoversCurrentTime_shouldReturnOpenNowTrue() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant,
                BranchStatus.OPEN,
                BRANCH_ADDRESS,
                "Asia/Tashkent",
                false,
                List.of(openingHours(DayOfWeek.WEDNESDAY, 14, 16)));

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isTrue();
    }

    @Test
    void getBranchById_whenBranchScheduleDoesNotCoverCurrentTime_shouldReturnOpenNowFalse() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant,
                BranchStatus.OPEN,
                BRANCH_ADDRESS,
                "Asia/Tashkent",
                false,
                List.of(openingHours(DayOfWeek.WEDNESDAY, 8, 9)));

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"TEMPORARILY_CLOSED", "CLOSED"})
    void getBranchById_whenBranchIsNotOpen_shouldReturnOpenNowFalse(BranchStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, status, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isFalse();
    }

    @Test
    void getBranchById_whenBranchHasDifferentTimezone_shouldComputeOpenNowInBranchTimezone() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        // 10:00Z is 05:00 in America/New_York on Wednesday.
        Branch branch = givenBranch(
                merchant,
                BranchStatus.OPEN,
                BRANCH_ADDRESS,
                "America/New_York",
                false,
                List.of(openingHours(DayOfWeek.WEDNESDAY, 4, 6)));

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.openNow()).isTrue();
    }

    @Test
    void getBranchById_whenMerchantIsSuspendedAndBranchIsOpen24x7_shouldNotUseMerchantStatusInOpenNow() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());

        // Act
        BranchResponse response = branchService.getBranchById(
                branch.getId(), new CurrentUser(OWNER_ID, false));

        // Assert
        assertThat(response.openNow()).isTrue();
    }

    // getBranchesByStaffId

    @Test
    void getBranchesByStaffId_whenStaffHasAssignments_shouldReturnAllAssignedBranchesRegardlessOfStatuses() {
        // Arrange
        Merchant activeMerchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(activeMerchant, BranchStatus.OPEN);
        Branch closed = givenBranch(activeMerchant, BranchStatus.CLOSED);
        Merchant suspendedMerchant = givenMerchant(MerchantStatus.SUSPENDED, OTHER_USER_ID);
        Branch temporarilyClosed = givenBranch(suspendedMerchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch unassigned = givenBranch(activeMerchant, BranchStatus.OPEN);
        givenStaff(open, STAFF_ID);
        givenStaff(closed, STAFF_ID);
        givenStaff(temporarilyClosed, STAFF_ID);
        setCreatedAt(closed.getId(), Instant.parse("2026-01-03T10:00:00Z"));
        setCreatedAt(open.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(temporarilyClosed.getId(), Instant.parse("2026-01-02T10:00:00Z"));

        // Act
        List<BranchResponse> responses = branchService.getBranchesByStaffId(STAFF_ID);

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(open.getId(), temporarilyClosed.getId(), closed.getId())
                .doesNotContain(unassigned.getId());
        assertThat(responses).extracting(BranchResponse::status)
                .containsExactly(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED, BranchStatus.CLOSED);
    }

    @Test
    void getBranchesByStaffId_whenStaffHasAssignmentsForAnotherStaff_shouldExcludeThem() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch own = givenBranch(merchant, BranchStatus.OPEN);
        Branch foreign = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(own, STAFF_ID);
        givenStaff(foreign, OTHER_USER_ID);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByStaffId(STAFF_ID);

        // Assert
        assertThat(responses).extracting(BranchResponse::id)
                .containsExactly(own.getId())
                .doesNotContain(foreign.getId());
    }

    @Test
    void getBranchesByStaffId_whenStaffHasNoAssignments_shouldReturnEmptyList() {
        // Arrange
        UUID unknownStaffId = UUID.randomUUID();

        // Act
        List<BranchResponse> responses = branchService.getBranchesByStaffId(unknownStaffId);

        // Assert
        assertThat(responses).isEmpty();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getBranchesByStaffId_whenAssignedBranchBelongsToSuspendedMerchant_shouldMapOpenNowByBranchSchedule() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());
        givenStaff(branch, STAFF_ID);

        // Act
        List<BranchResponse> responses = branchService.getBranchesByStaffId(STAFF_ID);

        // Assert
        assertThat(responses).hasSize(1);
        assertThat(responses.getFirst().openNow()).isTrue();
        assertThat(responses.getFirst().merchantId()).isEqualTo(merchant.getId());
    }

    // createBranch

    @Test
    void createBranch_whenRequestIsValid_shouldPersistOpenBranchWithSortedScheduleAndPublishEvent() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        OpeningHours mondayLate = openingHours(DayOfWeek.MONDAY, 18, 20);
        OpeningHours mondayEarly = openingHours(DayOfWeek.MONDAY, 8, 10);
        OpeningHours wednesday = openingHours(DayOfWeek.WEDNESDAY, 9, 11);
        CreateBranchRequest request = createRequest(
                "Asia/Tashkent", false, List.of(wednesday, mondayLate, mondayEarly));

        // Act
        BranchResponse response = branchService.createBranch(merchant.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.id()).isNotNull();
        assertThat(response.merchantId()).isEqualTo(merchant.getId());
        assertThat(response.address()).isEqualTo(BRANCH_ADDRESS);
        assertThat(response.latitude()).isEqualTo(LATITUDE);
        assertThat(response.longitude()).isEqualTo(LONGITUDE);
        assertThat(response.timezone()).isEqualTo("Asia/Tashkent");
        assertThat(response.open24x7()).isFalse();
        assertThat(response.openingHours()).containsExactly(mondayEarly, mondayLate, wednesday);
        assertThat(response.status()).isEqualTo(BranchStatus.OPEN);

        Branch stored = branchState(response.id());
        assertThat(stored.getMerchant().getId()).isEqualTo(merchant.getId());
        assertThat(stored.getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(stored.getVersion()).isZero();
        assertThat(stored.getOpeningHours()).containsExactly(mondayEarly, mondayLate, wednesday);

        OutboxEvent event = singleBranchEvent();
        assertBranchEvent(event, response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void createBranch_whenTimezoneIsNull_shouldUseDefaultTimezone() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        CreateBranchRequest request = createRequest(null, false, List.of());

        // Act
        BranchResponse response = branchService.createBranch(merchant.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.timezone()).isEqualTo(Branch.DEFAULT_TIMEZONE);
        assertThat(branchState(response.id()).getTimezone()).isEqualTo(Branch.DEFAULT_TIMEZONE);
        assertBranchEvent(singleBranchEvent(), response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void createBranch_whenOpen24x7IsTrue_shouldClearOpeningHours() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        CreateBranchRequest request = createRequest(
                "Asia/Tashkent", true, List.of(openingHours(DayOfWeek.MONDAY, 8, 10)));

        // Act
        BranchResponse response = branchService.createBranch(merchant.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.open24x7()).isTrue();
        assertThat(response.openingHours()).isEmpty();
        assertThat(branchState(response.id()).getOpeningHours()).isEmpty();
        assertThat(response.openNow()).isTrue();
        assertBranchEvent(singleBranchEvent(), response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void createBranch_whenOpeningHoursAreNull_shouldPersistWithoutSchedule() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        CreateBranchRequest request = createRequest("Asia/Tashkent", false, null);

        // Act
        BranchResponse response = branchService.createBranch(merchant.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.openingHours()).isNull();
        assertThat(response.openNow()).isNull();
        Branch stored = branchState(response.id());
        assertThat(stored.getOpeningHours()).isNull();
        assertBranchEvent(singleBranchEvent(), response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void createBranch_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CreateBranchRequest request = createRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchantId, request, OWNER_ID))
                .isInstanceOf(MerchantNotFoundException.class);
        assertNoBranchesOrEvents();
    }

    @Test
    void createBranch_whenCallerIsNotMerchantOwner_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        CreateBranchRequest request = createRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchant.getId(), request, OTHER_USER_ID))
                .isInstanceOf(MerchantAccessDeniedException.class);
        assertNoBranchesOrEvents();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void createBranch_whenMerchantIsNotActive_shouldThrowMerchantNotActiveException(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        CreateBranchRequest request = createRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchant.getId(), request, OWNER_ID))
                .isInstanceOf(MerchantNotActiveException.class);
        assertNoBranchesOrEvents();
    }

    // updateBranch

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void updateBranch_whenBranchIsEditable_shouldUpdateFieldsAndPublishEvent(BranchStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, status);
        long initialVersion = branch.getVersion();
        OpeningHours mondayLate = openingHours(DayOfWeek.MONDAY, 18, 20);
        OpeningHours mondayEarly = openingHours(DayOfWeek.MONDAY, 8, 10);
        UpdateBranchRequest request = updateRequest(
                "Asia/Tashkent", false, List.of(mondayLate, mondayEarly));

        // Act
        BranchResponse response = branchService.updateBranch(branch.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
        assertThat(response.merchantId()).isEqualTo(merchant.getId());
        assertThat(response.address()).isEqualTo(UPDATED_ADDRESS);
        assertThat(response.latitude()).isEqualTo(UPDATED_LATITUDE);
        assertThat(response.longitude()).isEqualTo(UPDATED_LONGITUDE);
        assertThat(response.open24x7()).isFalse();
        assertThat(response.openingHours()).containsExactly(mondayEarly, mondayLate);
        assertThat(response.status()).isEqualTo(status);

        Branch stored = branchState(branch.getId());
        assertThat(stored.getAddress()).isEqualTo(UPDATED_ADDRESS);
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertThat(stored.getOpeningHours()).containsExactly(mondayEarly, mondayLate);

        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), status);
    }

    @Test
    void updateBranch_whenSwitchingToOpen24x7AndOmittingSchedule_shouldClearOpeningHours() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant,
                BranchStatus.OPEN,
                BRANCH_ADDRESS,
                "Asia/Tashkent",
                false,
                List.of(openingHours(DayOfWeek.MONDAY, 8, 10)));
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", true, null);

        // Act
        BranchResponse response = branchService.updateBranch(branch.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.open24x7()).isTrue();
        assertThat(response.openingHours()).isEmpty();
        assertThat(branchState(branch.getId()).getOpeningHours()).isEmpty();
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void updateBranch_whenOpeningHoursAreNullAndOpen24x7IsFalse_shouldClearExistingSchedule() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant,
                BranchStatus.OPEN,
                BRANCH_ADDRESS,
                "Asia/Tashkent",
                false,
                List.of(openingHours(DayOfWeek.MONDAY, 8, 10)));
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, null);

        // Act
        BranchResponse response = branchService.updateBranch(branch.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.openingHours()).isNull();
        assertThat(response.openNow()).isNull();
        assertThat(branchState(branch.getId()).getOpeningHours()).isNull();
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void updateBranch_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branchId, request, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranch_whenCallerIsNotOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branch.getId(), request, OTHER_USER_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.OPEN, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranch_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branch.getId(), request, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(branchState(branch.getId()).getAddress()).isEqualTo(BRANCH_ADDRESS);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void updateBranch_whenMerchantIsNotActive_shouldThrowMerchantNotActiveException(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branch.getId(), request, OWNER_ID))
                .isInstanceOf(MerchantNotActiveException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.OPEN, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranch_whenBranchIsClosed_shouldThrowBranchNotEditableException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        long initialVersion = branch.getVersion();
        UpdateBranchRequest request = updateRequest("Asia/Tashkent", false, List.of());

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branch.getId(), request, OWNER_ID))
                .isInstanceOf(BranchNotEditableException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    // updateBranchStatusAsOwnerOrStaff

    @ParameterizedTest
    @MethodSource("allowedStatusTransitions")
    void updateBranchStatusAsOwnerOrStaff_whenTransitionIsAllowedForOwner_shouldUpdateStatusAndPublishEvent(
            BranchStatus source,
            BranchStatus target) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, source);
        long initialVersion = branch.getVersion();

        // Act
        BranchResponse response = branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), target, OWNER_ID);

        // Assert
        assertThat(response.id()).isEqualTo(branch.getId());
        assertThat(response.status()).isEqualTo(target);
        Branch stored = branchState(branch.getId());
        assertThat(stored.getStatus()).isEqualTo(target);
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), target);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenCallerIsAssignedStaff_shouldUpdateStatus() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act
        BranchResponse response = branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, STAFF_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenStaffAssignedToAnotherBranch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch target = givenBranch(merchant, BranchStatus.OPEN);
        Branch other = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(other, STAFF_ID);
        long initialVersion = target.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                target.getId(), BranchStatus.TEMPORARILY_CLOSED, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertBranchUnchanged(
                target.getId(), BranchStatus.OPEN, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenCallerHasNoAccess_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        UUID randomUser = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, randomUser))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED", "CLOSED"})
    void updateBranchStatusAsOwnerOrStaff_whenTargetIsClosed_shouldThrowBranchStatusNotAllowedException(
            BranchStatus source) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, source);
        long initialVersion = branch.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.CLOSED, OWNER_ID))
                .isInstanceOf(BranchStatusNotAllowedException.class);
        assertBranchUnchanged(branch.getId(), source, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void updateBranchStatusAsOwnerOrStaff_whenBranchIsClosedAndMerchantIsActive_shouldThrowInvalidTransition(
            BranchStatus target) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        long initialVersion = branch.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), target, OWNER_ID))
                .isInstanceOf(InvalidBranchStatusTransitionException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenMerchantIsSuspendedAndReopening_shouldThrowMerchantNotActiveException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        long initialVersion = branch.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.OPEN, OWNER_ID))
                .isInstanceOf(MerchantNotActiveException.class);
        assertBranchUnchanged(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenMerchantIsSuspendedAndClosingTemporarily_shouldUpdateStatus() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        BranchResponse response = branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenMerchantIsSuspendedAndOpeningAlreadyOpen_shouldThrowMerchantNotActiveException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.OPEN, OWNER_ID))
                .isInstanceOf(MerchantNotActiveException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.OPEN, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenMerchantIsSuspendedAndTargetEqualsCurrentTemporaryClosed_shouldReturnNoOp() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        long initialVersion = branch.getVersion();

        // Act
        BranchResponse response = branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchUnchanged(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenTargetEqualsCurrentStatusAndMerchantIsActive_shouldReturnNoOp() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        long initialVersion = branch.getVersion();

        // Act
        BranchResponse response = branchService.updateBranchStatusAsOwnerOrStaff(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchUnchanged(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.TEMPORARILY_CLOSED, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class);
        assertThat(outboxEvents()).isEmpty();
    }

    // closeBranchAsOwner

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void closeBranchAsOwner_whenBranchIsNotClosed_shouldCloseBranchAndPublishEvent(BranchStatus source) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, source);
        long initialVersion = branch.getVersion();

        // Act
        BranchResponse response = branchService.closeBranchAsOwner(branch.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.CLOSED);
        assertThat(response.openNow()).isFalse();
        Branch stored = branchState(branch.getId());
        assertThat(stored.getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    @Test
    void closeBranchAsOwner_whenBranchIsAlreadyClosed_shouldReturnNoOpWithoutEvent() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        long initialVersion = branch.getVersion();

        // Act
        BranchResponse response = branchService.closeBranchAsOwner(branch.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.CLOSED);
        assertBranchUnchanged(branch.getId(), BranchStatus.CLOSED, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void closeBranchAsOwner_whenMerchantIsNotActive_shouldStillCloseBranch(MerchantStatus merchantStatus) {
        // Arrange
        Merchant merchant = givenMerchant(merchantStatus, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        BranchResponse response = branchService.closeBranchAsOwner(branch.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    @Test
    void closeBranchAsOwner_whenCallerIsNotOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branch.getId(), OTHER_USER_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.OPEN, BRANCH_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void closeBranchAsOwner_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branch.getId(), STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void closeBranchAsOwner_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branchId, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class);
        assertThat(outboxEvents()).isEmpty();
    }

    // Fixtures and helpers

    private Merchant givenMerchant(MerchantStatus status, UUID ownerId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(MERCHANT_NAME);
            merchant.setDescription(MERCHANT_DESCRIPTION);
            merchant.setPhone(MERCHANT_PHONE);
            merchant.setEmail(MERCHANT_EMAIL);
            merchant.setOwnerId(ownerId);
            merchant.setStatus(status);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private Branch givenBranch(Merchant merchant, BranchStatus status) {
        return givenBranch(
                merchant, status, BRANCH_ADDRESS, Branch.DEFAULT_TIMEZONE, false, List.of());
    }

    private Branch givenBranch(
            Merchant merchant,
            BranchStatus status,
            String address,
            String timezone,
            boolean open24x7,
            List<OpeningHours> openingHours) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(address);
            branch.setLatitude(LATITUDE);
            branch.setLongitude(LONGITUDE);
            branch.setTimezone(timezone);
            branch.setOpen24x7(open24x7);
            branch.setOpeningHours(openingHours);
            branch.setStatus(status);
            return branchRepository.saveAndFlush(branch);
        }));
    }

    private void givenStaff(Branch branch, UUID userId) {
        transactionTemplate.executeWithoutResult(tx -> {
            BranchStaff staff = new BranchStaff();
            staff.setBranch(branchRepository.findById(branch.getId()).orElseThrow());
            staff.setUserId(userId);
            branchStaffRepository.saveAndFlush(staff);
        });
    }

    private void assignBranchId(UUID branchId, UUID newId) {
        jdbcTemplate.update("update branch set id = ? where id = ?", newId, branchId);
    }

    private void setCreatedAt(UUID branchId, Instant createdAt) {
        jdbcTemplate.update(
                "update branch set created_at = ? where id = ?",
                Timestamp.from(createdAt),
                branchId);
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow()));
    }

    private void assertBranchUnchanged(
            UUID branchId, BranchStatus status, String address, long version) {
        Branch stored = branchState(branchId);
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getAddress()).isEqualTo(address);
        assertThat(stored.getVersion()).isEqualTo(version);
    }

    private void assertNoBranchesOrEvents() {
        Long branches = Objects.requireNonNull(transactionTemplate.execute(tx -> branchRepository.count()));
        assertThat(branches).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
    }

    private OutboxEvent singleBranchEvent() {
        List<OutboxEvent> events = outboxEvents();
        assertThat(events).hasSize(1);
        OutboxEvent event = events.getFirst();
        assertThat(event.getEventType()).isEqualTo(MerchantEventType.BRANCH_UPSERTED.value());
        return event;
    }

    private void assertBranchEvent(
            OutboxEvent event, UUID branchId, UUID merchantId, BranchStatus status) {
        Branch stored = branchState(branchId);
        assertThat(event.getAggregateType()).isEqualTo(MERCHANT_STREAM);
        assertThat(event.getAggregateId()).isEqualTo(merchantId);
        JsonNode payload = event.getPayload();
        assertThat(payload.get("branchId").asString()).isEqualTo(branchId.toString());
        assertThat(payload.get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(payload.get("status").asString()).isEqualTo(status.name());
        assertThat(payload.get("address").asString()).isEqualTo(stored.getAddress());
        assertThat(payload.get("latitude").asDouble()).isEqualTo(stored.getLatitude());
        assertThat(payload.get("longitude").asDouble()).isEqualTo(stored.getLongitude());
        assertThat(payload.get("timezone").asString()).isEqualTo(stored.getTimezone());
        assertThat(payload.get("open24x7").asBoolean()).isEqualTo(stored.isOpen24x7());
    }

    private CreateBranchRequest createRequest(
            String timezone, boolean open24x7, List<OpeningHours> openingHours) {
        return new CreateBranchRequest(
                BRANCH_ADDRESS, LATITUDE, LONGITUDE, timezone, open24x7, openingHours);
    }

    private UpdateBranchRequest updateRequest(
            String timezone, boolean open24x7, List<OpeningHours> openingHours) {
        return new UpdateBranchRequest(
                UPDATED_ADDRESS,
                UPDATED_LATITUDE,
                UPDATED_LONGITUDE,
                timezone,
                open24x7,
                openingHours);
    }

    private OpeningHours openingHours(DayOfWeek dayOfWeek, int opensAtHour, int closesAtHour) {
        return new OpeningHours(
                dayOfWeek, LocalTime.of(opensAtHour, 0), LocalTime.of(closesAtHour, 0));
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }

    private static Stream<Arguments> allowedStatusTransitions() {
        return Stream.of(
                Arguments.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED),
                Arguments.of(BranchStatus.TEMPORARILY_CLOSED, BranchStatus.OPEN));
    }
}
