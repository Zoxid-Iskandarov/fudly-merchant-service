package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BranchAccessServiceTest {

    @Mock
    private BranchStaffRepository branchStaffRepository;

    @InjectMocks
    private BranchAccessService branchAccessService;

    @Test
    void assertOwnerOf_whenUserIsOwner_shouldNotThrow() {
        // Arrange
        UUID userId = UUID.randomUUID();
        Branch branch = branch(UUID.randomUUID(), userId);

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOf(branch, userId))
                .doesNotThrowAnyException();

        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertOwnerOf_whenUserIsNotOwner_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        Branch branch = branch(branchId, UUID.randomUUID());

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOf(branch, UUID.randomUUID()))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branchId.toString());

        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertOwnerOf_whenMerchantOwnerIsNull_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        Branch branch = branch(branchId, null);

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOf(branch, UUID.randomUUID()))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branchId.toString());

        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertOwnerOrStaffOf_whenUserIsOwner_shouldNotThrowWithoutCheckingStaff() {
        // Arrange
        UUID userId = UUID.randomUUID();
        Branch branch = branch(UUID.randomUUID(), userId);

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOrStaffOf(branch, userId))
                .doesNotThrowAnyException();

        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void assertOwnerOrStaffOf_whenUserIsNotOwnerButAssignedStaff_shouldNotThrow() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Branch branch = branch(branchId, UUID.randomUUID());

        doReturn(true).when(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);

        // Act & Assert
        assertThatCode(() -> branchAccessService.assertOwnerOrStaffOf(branch, userId))
                .doesNotThrowAnyException();

        verify(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);
    }

    @Test
    void assertOwnerOrStaffOf_whenUserIsNeitherOwnerNorStaff_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Branch branch = branch(branchId, UUID.randomUUID());

        doReturn(false).when(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);

        // Act & Assert
        assertThatThrownBy(() -> branchAccessService.assertOwnerOrStaffOf(branch, userId))
                .isInstanceOf(BranchAccessDeniedException.class)
                .hasMessageContaining(branchId.toString());

        verify(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);
    }

    private Branch branch(UUID branchId, UUID ownerId) {
        Merchant merchant = new Merchant();
        merchant.setId(UUID.randomUUID());
        merchant.setOwnerId(ownerId);

        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant);
        return branch;
    }
}
