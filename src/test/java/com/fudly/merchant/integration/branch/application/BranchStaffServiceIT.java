package com.fudly.merchant.integration.branch.application;

import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.branch.application.BranchStaffService;
import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStaffAlreadyExistsException;
import com.fudly.merchant.branch.domain.exception.BranchStaffNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BranchStaffServiceIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_OWNER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_STAFF_ID = UUID.randomUUID();
    private static final UUID THIRD_STAFF_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Staff Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "staff@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private BranchStaffService branchStaffService;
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
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    // getStaff

    @Test
    void getStaff_whenOwnerRequestsStaff_shouldReturnMappedStaffOrderedByCreatedAtAsc() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff later = givenStaff(branch, STAFF_ID);
        BranchStaff earlier = givenStaff(branch, OTHER_STAFF_ID);
        Branch otherBranch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(otherBranch, THIRD_STAFF_ID);
        setStaffCreatedAt(later.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setStaffCreatedAt(earlier.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        Instant laterCreatedAt = staffState(later.getId()).getCreatedAt();
        Instant earlierCreatedAt = staffState(earlier.getId()).getCreatedAt();

        // Act
        List<BranchStaffResponse> responses = branchStaffService.getStaff(branch.getId(), OWNER_ID);

        // Assert
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).id()).isEqualTo(earlier.getId());
        assertThat(responses.get(0).branchId()).isEqualTo(branch.getId());
        assertThat(responses.get(0).userId()).isEqualTo(OTHER_STAFF_ID);
        assertThat(responses.get(0).createdAt()).isEqualTo(earlierCreatedAt);
        assertThat(responses.get(1).id()).isEqualTo(later.getId());
        assertThat(responses.get(1).branchId()).isEqualTo(branch.getId());
        assertThat(responses.get(1).userId()).isEqualTo(STAFF_ID);
        assertThat(responses.get(1).createdAt()).isEqualTo(laterCreatedAt);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getStaff_whenBranchHasNoStaff_shouldReturnEmptyList() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        List<BranchStaffResponse> responses = branchStaffService.getStaff(branch.getId(), OWNER_ID);

        // Assert
        assertThat(responses).isEmpty();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branchId, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getStaff_whenCallerIsNotMerchantOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        UUID randomUser = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branch.getId(), randomUser))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getStaff_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branch.getId(), STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
    }

    @Test
    void getStaff_whenCallerOwnsAnotherMerchant_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branch.getId(), OTHER_OWNER_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void getStaff_whenMerchantIsNotActiveAndBranchIsClosed_shouldStillReturnStaff(MerchantStatus merchantStatus) {
        // Arrange
        Merchant merchant = givenMerchant(merchantStatus, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act
        List<BranchStaffResponse> responses = branchStaffService.getStaff(branch.getId(), OWNER_ID);

        // Assert
        assertThat(responses).hasSize(1);
        assertThat(responses.getFirst().userId()).isEqualTo(STAFF_ID);
        assertThat(outboxEvents()).isEmpty();
    }

    // addStaff

    @Test
    void addStaff_whenOwnerAddsStaffToActiveBranch_shouldPersistAssignmentAndReturnResponse() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch before = branchState(branch.getId());

        // Act
        BranchStaffResponse response = branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);

        // Assert
        assertThat(response.id()).isNotNull();
        assertThat(response.branchId()).isEqualTo(branch.getId());
        assertThat(response.userId()).isEqualTo(STAFF_ID);
        assertThat(response.createdAt()).isNotNull();

        BranchStaff stored = staffState(response.id());
        assertThat(stored.getId()).isEqualTo(response.id());
        assertThat(stored.getUserId()).isEqualTo(STAFF_ID);
        assertThat(stored.getCreatedAt()).isEqualTo(response.createdAt());
        assertThat(staffBranchId(response.id())).isEqualTo(branch.getId());
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();

        Branch after = branchState(branch.getId());
        assertThat(after.getStatus()).isEqualTo(before.getStatus());
        assertThat(after.getAddress()).isEqualTo(before.getAddress());
        assertThat(after.getVersion()).isEqualTo(before.getVersion());
    }

    @Test
    void addStaff_whenBranchIsTemporarilyClosed_shouldPersistAssignment() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act
        BranchStaffResponse response = branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);

        // Assert
        assertThat(response.branchId()).isEqualTo(branch.getId());
        assertThat(response.userId()).isEqualTo(STAFF_ID);
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenUserAlreadyAssignedToAnotherBranch_shouldPersistNewAssignment() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch firstBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch secondBranch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(firstBranch, STAFF_ID);

        // Act
        BranchStaffResponse response = branchStaffService.addStaff(
                secondBranch.getId(), STAFF_ID, OWNER_ID);

        // Assert
        assertThat(response.branchId()).isEqualTo(secondBranch.getId());
        assertThat(response.userId()).isEqualTo(STAFF_ID);
        assertThat(staffRowCount()).isEqualTo(2);
        assertThat(staffBranchId(response.id())).isEqualTo(secondBranch.getId());
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenAnotherUserAssignedToSameBranch_shouldPersistSecondAssignment() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act
        BranchStaffResponse response = branchStaffService.addStaff(
                branch.getId(), OTHER_STAFF_ID, OWNER_ID);

        // Assert
        assertThat(response.userId()).isEqualTo(OTHER_STAFF_ID);
        assertThat(staffRowCount()).isEqualTo(2);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
        assertThat(staffRowCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenCallerIsNotMerchantOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        UUID randomUser = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branch.getId(), STAFF_ID, randomUser))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(
                branch.getId(), OTHER_STAFF_ID, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenCallerOwnsAnotherMerchant_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(
                branch.getId(), STAFF_ID, OTHER_OWNER_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void addStaff_whenMerchantIsNotActive_shouldThrowMerchantNotActiveException(MerchantStatus merchantStatus) {
        // Arrange
        Merchant merchant = givenMerchant(merchantStatus, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(
                branch.getId(), STAFF_ID, OWNER_ID))
                .isInstanceOf(MerchantNotActiveException.class);
        assertThat(staffRowCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenBranchIsClosed_shouldThrowBranchNotEditableException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(
                branch.getId(), STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchNotEditableException.class);
        assertThat(staffRowCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenUserAlreadyAssignedToBranch_shouldThrowBranchStaffAlreadyExistsException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(
                branch.getId(), STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchStaffAlreadyExistsException.class)
                .hasMessageContaining(branch.getId().toString())
                .hasMessageContaining(STAFF_ID.toString());
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    // removeStaff

    @Test
    void removeStaff_whenOwnerRemovesAssignedStaff_shouldDeleteOnlyThatAssignment() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff toRemove = givenStaff(branch, STAFF_ID);
        BranchStaff remaining = givenStaff(branch, OTHER_STAFF_ID);

        // Act
        branchStaffService.removeStaff(branch.getId(), STAFF_ID, OWNER_ID);

        // Assert
        assertThat(branchStaffRepository.findById(toRemove.getId())).isEmpty();
        assertThat(branchStaffRepository.findById(remaining.getId())).isPresent();
        assertThat(branchRepository.findById(branch.getId())).isPresent();
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenStaffRemovedTwice_shouldThrowBranchStaffNotFoundExceptionOnSecondCall() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        branchStaffService.removeStaff(branch.getId(), STAFF_ID, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branch.getId(), STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchStaffNotFoundException.class)
                .hasMessageContaining(branch.getId().toString())
                .hasMessageContaining(STAFF_ID.toString());
        assertThat(staffRowCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(branchId, STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenCallerIsNotMerchantOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        UUID randomUser = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branch.getId(), STAFF_ID, randomUser))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        givenStaff(branch, OTHER_STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branch.getId(), OTHER_STAFF_ID, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isEqualTo(2);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenCallerOwnsAnotherMerchant_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branch.getId(), STAFF_ID, OTHER_OWNER_ID))
                .isInstanceOf(BranchAccessDeniedException.class);
        assertThat(staffRowCount()).isEqualTo(1);
    }

    @Test
    void removeStaff_whenStaffNotFound_shouldThrowBranchStaffNotFoundException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff otherStaff = givenStaff(branch, OTHER_STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branch.getId(), STAFF_ID, OWNER_ID))
                .isInstanceOf(BranchStaffNotFoundException.class)
                .hasMessageContaining(branch.getId().toString())
                .hasMessageContaining(STAFF_ID.toString());
        assertThat(branchStaffRepository.findById(otherStaff.getId())).isPresent();
        assertThat(staffRowCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void removeStaff_whenMerchantIsNotActiveAndBranchIsClosed_shouldStillRemoveStaff(
            MerchantStatus merchantStatus) {
        // Arrange
        Merchant merchant = givenMerchant(merchantStatus, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act
        branchStaffService.removeStaff(branch.getId(), STAFF_ID, OWNER_ID);

        // Assert
        assertThat(staffRowCount()).isZero();
        assertThat(branchRepository.findById(branch.getId())).isPresent();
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
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(BRANCH_ADDRESS);
            branch.setLatitude(41.311);
            branch.setLongitude(69.24);
            branch.setTimezone(Branch.DEFAULT_TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(status);
            return branchRepository.saveAndFlush(branch);
        }));
    }

    private BranchStaff givenStaff(Branch branch, UUID userId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            BranchStaff staff = new BranchStaff();
            staff.setBranch(branchRepository.findById(branch.getId()).orElseThrow());
            staff.setUserId(userId);
            return branchStaffRepository.saveAndFlush(staff);
        }));
    }

    private void setStaffCreatedAt(UUID staffId, Instant createdAt) {
        jdbcTemplate.update(
                "update branch_staff set created_at = ? where id = ?",
                Timestamp.from(createdAt),
                staffId);
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            entityManager.clear();
            return branchRepository.findById(branchId).orElseThrow();
        }));
    }

    private BranchStaff staffState(UUID staffId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            entityManager.clear();
            return branchStaffRepository.findById(staffId).orElseThrow();
        }));
    }

    private UUID staffBranchId(UUID staffId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStaffRepository.findById(staffId).orElseThrow().getBranch().getId()));
    }

    private int staffRowCount() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from branch_staff", Integer.class);
        return Objects.requireNonNull(count);
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }
}
