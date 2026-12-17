package com.fudly.merchant.integration.branch.application;

import com.fudly.merchant.branch.application.BranchStateGuard;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BranchStateGuardIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Guard Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "guard@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";

    @Autowired
    private BranchStateGuard branchStateGuard;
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

    // getBranchWithMerchantOrThrow

    @Test
    void getBranchWithMerchantOrThrow_whenBranchExists_shouldReturnBranchWithInitializedMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        Branch loaded = branchStateGuard.getBranchWithMerchantOrThrow(branch.getId());

        // Assert
        assertThat(loaded.getId()).isEqualTo(branch.getId());
        assertThat(loaded.getAddress()).isEqualTo(BRANCH_ADDRESS);
        assertThat(loaded.getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(Hibernate.isInitialized(loaded.getMerchant())).isTrue();
        assertThat(loaded.getMerchant().getId()).isEqualTo(merchant.getId());
        assertThat(loaded.getMerchant().getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(loaded.getMerchant().getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getBranchWithMerchantOrThrow_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.getBranchWithMerchantOrThrow(branchId))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getBranchWithMerchantOrThrow_whenBranchIsClosed_shouldReturnItRegardlessOfStatus() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        Branch loaded = branchStateGuard.getBranchWithMerchantOrThrow(branch.getId());

        // Assert
        assertThat(loaded.getId()).isEqualTo(branch.getId());
        assertThat(loaded.getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(loaded.getMerchant().getStatus()).isEqualTo(MerchantStatus.SUSPENDED);
        assertThat(outboxEvents()).isEmpty();
    }

    // getMerchantWithLockOrThrow(UUID)

    @Test
    void getMerchantWithLockOrThrow_whenMerchantExists_shouldReturnMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act
        Merchant locked = Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStateGuard.getMerchantWithLockOrThrow(merchant.getId())));

        // Assert
        assertThat(locked.getId()).isEqualTo(merchant.getId());
        assertThat(locked.getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(locked.getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(locked.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getMerchantWithLockOrThrow_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx ->
                branchStateGuard.getMerchantWithLockOrThrow(merchantId)))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());
        assertThat(outboxEvents()).isEmpty();
    }

    // getMerchantWithLockOrThrow(Branch)

    @Test
    void getMerchantWithLockOrThrow_whenBranchProvided_shouldLockAndReturnItsMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        Merchant locked = Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch stored = branchRepository.findById(branch.getId()).orElseThrow();
            return branchStateGuard.getMerchantWithLockOrThrow(stored);
        }));

        // Assert
        assertThat(locked.getId()).isEqualTo(merchant.getId());
        assertThat(locked.getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(locked.getStatus()).isEqualTo(MerchantStatus.SUSPENDED);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getMerchantWithLockOrThrow_whenBranchMerchantDoesNotExist_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant missingMerchant = new Merchant();
        missingMerchant.setId(merchantId);
        Branch branch = new Branch();
        branch.setId(UUID.randomUUID());
        branch.setMerchant(missingMerchant);

        // Act & Assert
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx ->
                branchStateGuard.getMerchantWithLockOrThrow(branch)))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());
    }

    // assertMerchantActive

    @Test
    void assertMerchantActive_whenMerchantIsActive_shouldNotThrow() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        assertThatCode(() -> branchStateGuard.assertMerchantActive(merchant))
                .doesNotThrowAnyException();
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void assertMerchantActive_whenMerchantIsNotActive_shouldThrowMerchantNotActiveException(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.assertMerchantActive(merchant))
                .isInstanceOf(MerchantNotActiveException.class)
                .hasMessageContaining(merchant.getId().toString())
                .hasMessageContaining(status.name());
        assertThat(outboxEvents()).isEmpty();
    }

    // assertBranchEditable

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void assertBranchEditable_whenBranchIsEditable_shouldNotThrow(BranchStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, status);

        // Act & Assert
        assertThatCode(() -> branchStateGuard.assertBranchEditable(branch))
                .doesNotThrowAnyException();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void assertBranchEditable_whenBranchIsClosed_shouldThrowBranchNotEditableException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.assertBranchEditable(branch))
                .isInstanceOf(BranchNotEditableException.class)
                .hasMessageContaining(branch.getId().toString())
                .hasMessageContaining(BranchStatus.CLOSED.name());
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
