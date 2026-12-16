package com.fudly.merchant.merchant.application;

import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class MerchantVisibilityServiceTest {

    @Mock
    private BranchStaffRepository branchStaffRepository;

    @InjectMocks
    private MerchantVisibilityService merchantVisibilityService;

    @Test
    void assertMerchantVisible_whenViewerIsAdmin_shouldNotThrow() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.SUSPENDED);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), true);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void assertMerchantVisible_whenMerchantPubliclyVisible_shouldNotThrow(MerchantStatus status) {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), status);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertMerchantVisible_whenViewerIsOwnerOfHiddenMerchant_shouldNotThrow() {
        // Arrange
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), viewerId, MerchantStatus.SUSPENDED);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertMerchantVisible_whenViewerIsAssignedStaffOfHiddenMerchant_shouldNotThrow() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.SUSPENDED);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        doReturn(true).when(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchantId, viewerId);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .doesNotThrowAnyException();
        verify(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchantId, viewerId);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void assertMerchantVisible_whenHiddenMerchantNotVisibleToViewer_shouldThrowMerchantNotFoundException(
            MerchantStatus status) {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), status);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        doReturn(false).when(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchantId, viewerId);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertMerchantVisible(merchant, viewer))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());
        verify(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchantId, viewerId);
    }

    @Test
    void assertBranchVisible_whenBranchMerchantVisibleViaAdmin_shouldNotThrow() {
        // Arrange
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(UUID.randomUUID(), merchant);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), true);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void assertBranchVisible_whenBranchMerchantPubliclyVisible_shouldNotThrow(MerchantStatus status) {
        // Arrange
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), status);
        Branch branch = branch(UUID.randomUUID(), merchant);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertBranchVisible_whenViewerIsOwnerOfBranchMerchant_shouldNotThrow() {
        // Arrange
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), viewerId, MerchantStatus.SUSPENDED);
        Branch branch = branch(UUID.randomUUID(), merchant);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertBranchVisible_whenViewerIsStaffOfBranchMerchant_shouldNotThrow() {
        // Arrange
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(UUID.randomUUID(), merchant);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        doReturn(true).when(branchStaffRepository)
                .existsByBranchMerchantIdAndUserId(merchant.getId(), viewerId);

        // Act & Assert
        assertThatCode(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .doesNotThrowAnyException();
        verify(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchant.getId(), viewerId);
    }

    @Test
    void assertBranchVisible_whenBranchMerchantHiddenFromViewer_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        doReturn(false).when(branchStaffRepository)
                .existsByBranchMerchantIdAndUserId(merchant.getId(), viewerId);

        // Act & Assert
        assertThatThrownBy(() -> merchantVisibilityService.assertBranchVisible(branch, viewer))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
        verify(branchStaffRepository).existsByBranchMerchantIdAndUserId(merchant.getId(), viewerId);
    }

    @Test
    void canSeeClosedBranches_whenViewerIsAdmin_shouldReturnTrue() {
        // Arrange
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.SUSPENDED);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), true);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isTrue();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void canSeeClosedBranches_whenViewerIsOwner_shouldReturnTrue() {
        // Arrange
        UUID viewerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), viewerId, MerchantStatus.SUSPENDED);
        CurrentUser viewer = new CurrentUser(viewerId, false);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isTrue();
        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void canSeeClosedBranches_whenViewerIsNeitherAdminNorOwner_shouldReturnFalse() {
        // Arrange
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.ACTIVE);
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        // Act
        boolean result = merchantVisibilityService.canSeeClosedBranches(merchant, viewer);

        // Assert
        assertThat(result).isFalse();
        verifyNoInteractions(branchStaffRepository);
    }

    private Merchant merchant(UUID merchantId, UUID ownerId, MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setOwnerId(ownerId);
        merchant.setStatus(status);
        return merchant;
    }

    private Branch branch(UUID branchId, Merchant merchant) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant);
        return branch;
    }
}
