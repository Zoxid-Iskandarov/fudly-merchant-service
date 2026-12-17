package com.fudly.merchant.integration.merchant.application;

import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.application.MerchantVisibilityService;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import com.fudly.merchant.shared.security.CurrentUser;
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

public class MerchantVisibilityServiceIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_STAFF_ID = UUID.randomUUID();

    @Autowired
    private MerchantVisibilityService merchantVisibilityService;
    @Autowired
    private MerchantRepository merchantRepository;
    @Autowired
    private BranchRepository branchRepository;
    @Autowired
    private BranchStaffRepository branchStaffRepository;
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

    // assertMerchantVisible

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void assertMerchantVisible_whenViewerIsAdmin_shouldAllowHiddenMerchant(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, true);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void assertMerchantVisible_whenMerchantIsPubliclyVisible_shouldAllowCustomer(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void assertMerchantVisible_whenViewerIsOwner_shouldAllowHiddenMerchant(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OWNER_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertMerchantVisible_whenViewerIsAssignedStaff_shouldAllowHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertMerchantVisible_whenViewerIsAssignedStaffOfClosedBranch_shouldAllowHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertMerchantVisible_whenViewerIsStaffOfAnotherMerchant_shouldThrowMerchantNotFoundException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_USER_ID);
        Branch otherBranch = givenBranch(otherMerchant, BranchStatus.OPEN);
        givenStaff(otherBranch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchant.getId().toString());
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void assertMerchantVisible_whenMerchantIsHiddenAndViewerIsCustomer_shouldThrowMerchantNotFoundException(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchant.getId().toString());
    }

    // assertBranchVisible

    @Test
    void assertBranchVisible_whenViewerIsAdmin_shouldAllowBranchOfHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, true);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void assertBranchVisible_whenMerchantIsPubliclyVisible_shouldAllowCustomer(MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertBranchVisible_whenBranchIsClosedAndMerchantIsActive_shouldAllowCustomer() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertBranchVisible_whenViewerIsOwner_shouldAllowBranchOfHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        CurrentUser viewer = new CurrentUser(OWNER_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertBranchVisible_whenViewerIsAssignedStaff_shouldAllowBranchOfHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertBranchVisible_whenViewerIsAssignedStaffOfAnotherBranchOfSameMerchant_shouldAllowBranch() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch assignedBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch viewedBranch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        givenStaff(assignedBranch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(viewedBranch, viewer))
                .doesNotThrowAnyException();
    }

    @Test
    void assertBranchVisible_whenViewerIsStaffOfAnotherMerchant_shouldThrowBranchNotFoundException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_USER_ID);
        Branch otherBranch = givenBranch(otherMerchant, BranchStatus.OPEN);
        givenStaff(otherBranch, OTHER_STAFF_ID);
        CurrentUser viewer = new CurrentUser(OTHER_STAFF_ID, false);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branch.getId().toString());
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void assertBranchVisible_whenMerchantIsHiddenAndViewerIsCustomer_shouldThrowBranchNotFoundException(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branch.getId().toString());
    }

    // canSeeClosedBranches

    @Test
    void canSeeClosedBranches_whenViewerIsAdmin_shouldReturnTrue() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, true);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void canSeeClosedBranches_whenViewerIsOwner_shouldReturnTrue() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OWNER_ID, false);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void canSeeClosedBranches_whenViewerIsCustomer_shouldReturnFalse() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        CurrentUser viewer = new CurrentUser(OTHER_USER_ID, false);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void canSeeClosedBranches_whenViewerIsStaffButNotOwner_shouldReturnFalse() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        CurrentUser viewer = new CurrentUser(STAFF_ID, false);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isFalse();
    }

    private Merchant givenMerchant(MerchantStatus status, UUID ownerId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName("Visibility merchant");
            merchant.setDescription("Visibility merchant description");
            merchant.setPhone("+998900000000");
            merchant.setEmail("visibility@fudly.test");
            merchant.setOwnerId(ownerId);
            merchant.setStatus(status);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private Branch givenBranch(Merchant merchant, BranchStatus status) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress("Amir Temur 1");
            branch.setLatitude(41.311);
            branch.setLongitude(69.24);
            branch.setTimezone(Branch.DEFAULT_TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(status);
            Branch saved = branchRepository.saveAndFlush(branch);
            return branchRepository.findWithMerchantById(saved.getId()).orElseThrow();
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

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }
}
