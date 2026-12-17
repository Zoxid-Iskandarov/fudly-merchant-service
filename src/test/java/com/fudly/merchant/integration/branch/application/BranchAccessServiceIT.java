package com.fudly.merchant.integration.branch.application;

import com.fudly.merchant.branch.application.BranchAccessService;
import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BranchAccessServiceIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_OWNER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_STAFF_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Access Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "access@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";

    @Autowired
    private BranchAccessService branchAccessService;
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

    // assertOwnerOf

    @Test
    void assertOwnerOf_whenCallerIsMerchantOwner_shouldNotThrow() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOf(loaded, OWNER_ID))
                .doesNotThrowAnyException();
        assertThat(outboxEvents()).isEmpty();
        assertThat(staffCount()).isZero();
    }

    @Test
    void assertOwnerOf_whenBranchIsClosedOrMerchantIsSuspended_shouldStillAllowOwner() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOf(loaded, OWNER_ID))
                .doesNotThrowAnyException();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOf_whenCallerIsAssignedStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOf(loaded, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOf_whenCallerIsNotOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOf(loaded, OTHER_OWNER_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(outboxEvents()).isEmpty();
    }

    // assertOwnerOrStaffOf

    @Test
    void assertOwnerOrStaffOf_whenCallerIsMerchantOwner_shouldNotThrow() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOrStaffOf(loaded, OWNER_ID))
                .doesNotThrowAnyException();
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOrStaffOf_whenCallerIsAssignedToBranch_shouldNotThrow() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .doesNotThrowAnyException();
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOrStaffOf_whenCallerIsAssignedToAnotherBranch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch targetBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch otherBranch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(otherBranch, STAFF_ID);
        Branch loaded = branchWithMerchant(targetBranch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(targetBranch.getId().toString());
        assertThat(staffCount()).isEqualTo(1);
    }

    @Test
    void assertOwnerOrStaffOf_whenCallerBelongsToAnotherMerchant_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_OWNER_ID);
        Branch otherBranch = givenBranch(otherMerchant, BranchStatus.OPEN);
        givenStaff(otherBranch, STAFF_ID);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(staffCount()).isEqualTo(1);
    }

    @Test
    void assertOwnerOrStaffOf_whenCallerIsNotAssigned_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch loaded = branchWithMerchant(branch.getId());
        UUID randomUser = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, randomUser))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOrStaffOf_whenOwnerOfAnotherMerchant_shouldThrowBranchAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, OTHER_OWNER_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
    }

    @Test
    void assertOwnerOrStaffOf_whenStaffAssignmentRemoved_shouldDenyAccess() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff staff = givenStaff(branch, STAFF_ID);
        Branch loaded = branchWithMerchant(branch.getId());
        assertThatCode(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .doesNotThrowAnyException();

        transactionTemplate.executeWithoutResult(tx -> {
            branchStaffRepository.delete(branchStaffRepository.findById(staff.getId()).orElseThrow());
            branchStaffRepository.flush();
        });

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertOwnerOrStaffOf_whenOtherUserIsAssignedToBranch_shouldDenyUnassignedUser() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, OTHER_STAFF_ID);
        Branch loaded = branchWithMerchant(branch.getId());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(loaded, STAFF_ID))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branch.getId().toString());
        assertThat(staffCount()).isEqualTo(1);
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

    private Branch branchWithMerchant(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = branchRepository.findWithMerchantById(branchId).orElseThrow();
            assertThat(Hibernate.isInitialized(branch.getMerchant())).isTrue();
            return branch;
        }));
    }

    private long staffCount() {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStaffRepository.count()));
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
