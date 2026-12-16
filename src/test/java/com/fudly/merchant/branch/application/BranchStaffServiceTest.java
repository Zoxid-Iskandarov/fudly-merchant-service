package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.branch.api.mapper.BranchStaffMapper;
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
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BranchStaffServiceTest {

    @Mock
    private BranchRepository branchRepository;

    @Mock
    private BranchStaffRepository branchStaffRepository;

    @Mock
    private BranchAccessService branchAccessService;

    @Mock
    private BranchStateGuard branchStateGuard;

    @Mock
    private BranchStaffMapper branchStaffMapper;

    @InjectMocks
    private BranchStaffService branchStaffService;

    @Test
    void getStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        doThrow(new BranchNotFoundException(branchId)).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branchId, ownerId))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchAccessService, branchStaffRepository, branchStaffMapper);
    }

    @Test
    void getStaff_whenOwnerMismatch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new BranchAccessDeniedException(branchId)).when(branchAccessService).assertOwnerOf(branch, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.getStaff(branchId, ownerId))
                .isInstanceOf(BranchAccessDeniedException.class);

        verifyNoInteractions(branchStaffRepository, branchStaffMapper);
    }

    @Test
    void getStaff_whenStaffExists_shouldReturnMappedResponses() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);
        BranchStaff firstStaff = branchStaff(branch, UUID.randomUUID());
        BranchStaff secondStaff = branchStaff(branch, UUID.randomUUID());
        BranchStaffResponse firstResponse = response(firstStaff);
        BranchStaffResponse secondResponse = response(secondStaff);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(List.of(firstStaff, secondStaff)).when(branchStaffRepository)
                .findAllByBranchIdOrderByCreatedAtAsc(branchId);
        doReturn(firstResponse).when(branchStaffMapper).toResponse(firstStaff);
        doReturn(secondResponse).when(branchStaffMapper).toResponse(secondStaff);

        // Act
        List<BranchStaffResponse> result = branchStaffService.getStaff(branchId, ownerId);

        // Assert
        assertThat(result).containsExactly(firstResponse, secondResponse);

        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStaffRepository).findAllByBranchIdOrderByCreatedAtAsc(branchId);
        verify(branchStaffMapper).toResponse(firstStaff);
        verify(branchStaffMapper).toResponse(secondStaff);
    }

    @Test
    void getStaff_whenNoStaff_shouldReturnEmptyList() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(List.of()).when(branchStaffRepository).findAllByBranchIdOrderByCreatedAtAsc(branchId);

        // Act
        List<BranchStaffResponse> result = branchStaffService.getStaff(branchId, ownerId);

        // Assert
        assertThat(result).isEmpty();

        verifyNoInteractions(branchStaffMapper);
    }

    @Test
    void addStaff_whenValidRequest_shouldCreateStaffAndReturnResponse() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);
        BranchStaff savedStaff = branchStaff(branch, userId);
        savedStaff.setId(UUID.randomUUID());
        BranchStaffResponse response = response(savedStaff);
        ArgumentCaptor<BranchStaff> staffCaptor = ArgumentCaptor.forClass(BranchStaff.class);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(false).when(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);
        doReturn(savedStaff).when(branchStaffRepository).saveAndFlush(any(BranchStaff.class));
        doReturn(response).when(branchStaffMapper).toResponse(savedStaff);

        // Act
        BranchStaffResponse result = branchStaffService.addStaff(branchId, userId, ownerId);

        // Assert
        assertThat(result).isSameAs(response);

        InOrder inOrder = inOrder(branchRepository, branchStateGuard, branchAccessService, branchStaffRepository, branchStaffMapper);
        inOrder.verify(branchRepository).findMerchantIdById(branchId);
        inOrder.verify(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        inOrder.verify(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        inOrder.verify(branchAccessService).assertOwnerOf(branch, ownerId);
        inOrder.verify(branchStateGuard).assertMerchantActive(merchant);
        inOrder.verify(branchStateGuard).assertBranchEditable(branch);
        inOrder.verify(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);
        inOrder.verify(branchStaffRepository).saveAndFlush(staffCaptor.capture());
        inOrder.verify(branchStaffMapper).toResponse(savedStaff);

        assertThat(staffCaptor.getValue().getBranch()).isSameAs(branch);
        assertThat(staffCaptor.getValue().getUserId()).isEqualTo(userId);
    }

    @Test
    void addStaff_whenBranchNotFoundByMerchantLookup_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doReturn(Optional.empty()).when(branchRepository).findMerchantIdById(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());

        verifyNoInteractions(branchStateGuard, branchAccessService, branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doThrow(new MerchantNotFoundException(merchantId)).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());

        verify(branchStateGuard, never()).getBranchWithMerchantOrThrow(any());
        verifyNoInteractions(branchAccessService, branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenBranchNotFoundAfterMerchantLock_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doThrow(new BranchNotFoundException(branchId)).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verifyNoInteractions(branchAccessService, branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenOwnerMismatch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new BranchAccessDeniedException(branchId)).when(branchAccessService).assertOwnerOf(branch, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, userId, ownerId))
                .isInstanceOf(BranchAccessDeniedException.class);

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verifyNoInteractions(branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenMerchantNotActive_shouldThrowMerchantNotActiveException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new MerchantNotActiveException(merchantId, MerchantStatus.SUSPENDED))
                .when(branchStateGuard).assertMerchantActive(merchant);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, userId, ownerId))
                .isInstanceOf(MerchantNotActiveException.class);

        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verifyNoInteractions(branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenBranchNotEditable_shouldThrowBranchNotEditableException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.CLOSED);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new BranchNotEditableException(branchId, BranchStatus.CLOSED))
                .when(branchStateGuard).assertBranchEditable(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, userId, ownerId))
                .isInstanceOf(BranchNotEditableException.class);

        verify(branchStateGuard).assertMerchantActive(merchant);
        verifyNoInteractions(branchStaffRepository, branchStaffMapper);
    }

    @Test
    void addStaff_whenStaffAlreadyExists_shouldThrowBranchStaffAlreadyExistsException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(true).when(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, userId, ownerId))
                .isInstanceOf(BranchStaffAlreadyExistsException.class)
                .hasMessageContaining(branchId.toString())
                .hasMessageContaining(userId.toString());

        verify(branchStaffRepository, never()).saveAndFlush(any());
        verifyNoInteractions(branchStaffMapper);
    }

    @Test
    void addStaff_whenSaveFailsWithDataIntegrityViolation_shouldThrowBranchStaffAlreadyExistsException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(merchantId)).when(branchRepository).findMerchantIdById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(false).when(branchStaffRepository).existsByBranchIdAndUserId(branchId, userId);
        doThrow(new DataIntegrityViolationException("duplicate staff"))
                .when(branchStaffRepository).saveAndFlush(any(BranchStaff.class));

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.addStaff(branchId, userId, ownerId))
                .isInstanceOf(BranchStaffAlreadyExistsException.class)
                .hasMessageContaining(branchId.toString())
                .hasMessageContaining(userId.toString());

        verify(branchStaffRepository).saveAndFlush(any(BranchStaff.class));
        verifyNoInteractions(branchStaffMapper);
    }

    @Test
    void removeStaff_whenValid_shouldDeleteStaff() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);
        BranchStaff staff = branchStaff(branch, userId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(Optional.of(staff)).when(branchStaffRepository).findByBranchIdAndUserId(branchId, userId);

        // Act
        branchStaffService.removeStaff(branchId, userId, ownerId);

        // Assert
        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStaffRepository).findByBranchIdAndUserId(branchId, userId);
        verify(branchStaffRepository).delete(staff);
        verify(branchStateGuard, never()).getMerchantWithLockOrThrow(any(UUID.class));
        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
    }

    @Test
    void removeStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doThrow(new BranchNotFoundException(branchId))
                .when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(
                branchId, UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchAccessService, branchStaffRepository);
    }

    @Test
    void removeStaff_whenOwnerMismatch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new BranchAccessDeniedException(branchId))
                .when(branchAccessService).assertOwnerOf(branch, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(branchId, UUID.randomUUID(), ownerId))
                .isInstanceOf(BranchAccessDeniedException.class);

        verifyNoInteractions(branchStaffRepository);
    }

    @Test
    void removeStaff_whenStaffNotFound_shouldThrowBranchStaffNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Branch branch = branch(branchId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(Optional.empty()).when(branchStaffRepository).findByBranchIdAndUserId(branchId, userId);

        // Act & Assert
        assertThatThrownBy(() -> branchStaffService.removeStaff(branchId, userId, ownerId))
                .isInstanceOf(BranchStaffNotFoundException.class)
                .hasMessageContaining(branchId.toString())
                .hasMessageContaining(userId.toString());

        verify(branchStaffRepository, never()).delete(any());
    }

    private Branch branch(UUID branchId) {
        return branch(branchId, merchant(UUID.randomUUID(), MerchantStatus.ACTIVE), BranchStatus.OPEN);
    }

    private Branch branch(UUID branchId, Merchant merchant, BranchStatus status) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant);
        branch.setStatus(status);
        return branch;
    }

    private Merchant merchant(UUID merchantId, MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setStatus(status);
        return merchant;
    }

    private BranchStaff branchStaff(Branch branch, UUID userId) {
        BranchStaff branchStaff = new BranchStaff();
        branchStaff.setId(UUID.randomUUID());
        branchStaff.setBranch(branch);
        branchStaff.setUserId(userId);
        branchStaff.setCreatedAt(Instant.parse("2026-12-16T10:00:00Z"));
        return branchStaff;
    }

    private BranchStaffResponse response(BranchStaff branchStaff) {
        return new BranchStaffResponse(
                branchStaff.getId(),
                branchStaff.getBranch().getId(),
                branchStaff.getUserId(),
                branchStaff.getCreatedAt());
    }
}
