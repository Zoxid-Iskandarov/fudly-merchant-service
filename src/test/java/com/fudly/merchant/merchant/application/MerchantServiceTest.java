package com.fudly.merchant.merchant.application;

import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.common.merchant.MerchantUpsertedEvent;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantFilter;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.merchant.api.mapper.MerchantMapper;
import com.fudly.merchant.merchant.domain.exception.InvalidMerchantStatusTransitionException;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotEditableException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.api.PageResponse;
import com.fudly.merchant.shared.outbox.BranchEventMapper;
import com.fudly.merchant.shared.outbox.MerchantEventMapper;
import com.fudly.merchant.shared.outbox.OutboxEventPublisher;
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class MerchantServiceTest {
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";

    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private BranchRepository branchRepository;

    @Mock
    private MerchantAccessService merchantAccessService;

    @Mock
    private MerchantVisibilityService merchantVisibilityService;

    @Mock
    private MerchantMapper merchantMapper;

    @Mock
    private OutboxEventPublisher outboxEventPublisher;

    @Mock
    private MerchantEventMapper merchantEventMapper;

    @Mock
    private BranchEventMapper branchEventMapper;

    @InjectMocks
    private MerchantService merchantService;

    @Test
    void getMerchantById_whenMerchantExistsAndVisible_shouldReturnMerchantResponse() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), true);
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        MerchantResponse response = response(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        MerchantResponse result = merchantService.getMerchantById(merchantId, viewer);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantVisibilityService).assertMerchantVisible(merchant, viewer);
        verify(merchantMapper).toResponse(merchant);
    }

    @Test
    void getMerchantById_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        doReturn(Optional.empty()).when(merchantRepository).findById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.getMerchantById(merchantId, viewer))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantVisibilityService, merchantMapper);
    }

    @Test
    void getMerchantById_whenMerchantHidden_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);
        Merchant merchant = merchant(merchantId, MerchantStatus.SUSPENDED);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doThrow(new MerchantNotFoundException(merchantId))
                .when(merchantVisibilityService).assertMerchantVisible(merchant, viewer);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.getMerchantById(merchantId, viewer))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantMapper);
    }

    @Test
    void getMerchantsByOwnerId_whenMerchantsExist_shouldReturnListOfMerchantResponses() {
        // Arrange
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), MerchantStatus.ACTIVE);
        MerchantResponse response = response(merchant.getId(), MerchantStatus.ACTIVE);

        doReturn(List.of(merchant)).when(merchantRepository).findAllByOwnerIdOrderByCreatedAtDesc(ownerId);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        List<MerchantResponse> results = merchantService.getMerchantsByOwnerId(ownerId);

        // Assert
        assertThat(results).containsExactly(response);

        verify(merchantRepository).findAllByOwnerIdOrderByCreatedAtDesc(ownerId);
        verify(merchantMapper).toResponse(merchant);
    }

    @Test
    void getMerchantsByOwnerId_whenNoMerchantsExist_shouldReturnEmptyList() {
        // Arrange
        UUID ownerId = UUID.randomUUID();

        doReturn(List.of()).when(merchantRepository).findAllByOwnerIdOrderByCreatedAtDesc(ownerId);

        // Act
        List<MerchantResponse> results = merchantService.getMerchantsByOwnerId(ownerId);

        // Assert
        assertThat(results).isEmpty();

        verify(merchantRepository).findAllByOwnerIdOrderByCreatedAtDesc(ownerId);
        verifyNoInteractions(merchantMapper);
    }

    @Test
    void getMerchants_whenFilterProvided_shouldReturnPagedResponses() {
        // Arrange
        MerchantFilter filter = new MerchantFilter();
        filter.setStatus(MerchantStatus.ACTIVE);
        Pageable pageable = PageRequest.of(0, 10);
        Merchant merchant = merchant(UUID.randomUUID(), MerchantStatus.ACTIVE);
        Page<Merchant> page = new PageImpl<>(List.of(merchant), pageable, 1);
        MerchantResponse response = response(merchant.getId(), MerchantStatus.ACTIVE);

        doReturn(page).when(merchantRepository)
                .findAll(ArgumentMatchers.<Specification<Merchant>>any(), eq(pageable));
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        PageResponse<MerchantResponse> results = merchantService.getMerchants(filter, pageable);

        // Assert
        assertThat(results.content()).containsExactly(response);
        assertThat(results.page()).isZero();
        assertThat(results.size()).isEqualTo(10);
        assertThat(results.totalElements()).isEqualTo(1);
        assertThat(results.totalPages()).isEqualTo(1);

        verify(merchantRepository).findAll(ArgumentMatchers.<Specification<Merchant>>any(), eq(pageable));
        verify(merchantMapper).toResponse(merchant);
    }

    @Test
    void createMerchant_whenValidRequest_shouldSaveAndReturnMerchantResponseWithPendingStatus() {
        // Arrange
        CreateMerchantRequest request = new CreateMerchantRequest(
                MERCHANT_NAME, MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
        UUID ownerId = UUID.randomUUID();
        Merchant mappedMerchant = new Merchant();
        Merchant savedMerchant = merchant(UUID.randomUUID(), MerchantStatus.PENDING_VERIFICATION);
        MerchantResponse response = response(savedMerchant.getId(), MerchantStatus.PENDING_VERIFICATION);

        doReturn(mappedMerchant).when(merchantMapper).toEntity(request);
        doReturn(savedMerchant).when(merchantRepository).save(mappedMerchant);
        doReturn(response).when(merchantMapper).toResponse(savedMerchant);

        // Act
        MerchantResponse result = merchantService.createMerchant(request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(mappedMerchant.getOwnerId()).isEqualTo(ownerId);
        assertThat(mappedMerchant.getStatus()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);

        verify(merchantMapper).toEntity(request);
        verify(merchantRepository).save(mappedMerchant);
        verify(merchantMapper).toResponse(savedMerchant);
        verifyNoInteractions(outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    @Test
    void updateMerchant_whenValidAndEditable_shouldUpdateAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        merchant.setOwnerId(ownerId);
        MerchantResponse response = new MerchantResponse(
                merchantId, "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL, MerchantStatus.ACTIVE);
        MerchantUpsertedEvent event = merchantEvent(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);
        doReturn(event).when(merchantEventMapper).toEvent(merchant);

        // Act
        MerchantResponse result = merchantService.updateMerchant(merchantId, request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(merchantMapper).updateEntity(request, merchant);
        verify(merchantRepository).save(merchant);
        verify(merchantEventMapper).toEvent(merchant);
        verify(outboxEventPublisher).publish(event);
    }

    @Test
    void updateMerchant_whenPendingMerchant_shouldUpdateWithoutPublishingEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
        Merchant merchant = merchant(merchantId, MerchantStatus.PENDING_VERIFICATION);
        merchant.setOwnerId(ownerId);
        MerchantResponse response = response(merchantId, MerchantStatus.PENDING_VERIFICATION);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        MerchantResponse result = merchantService.updateMerchant(merchantId, request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(merchantMapper).updateEntity(request, merchant);
        verify(merchantRepository).save(merchant);
        verifyNoInteractions(outboxEventPublisher, merchantEventMapper);
    }

    @Test
    void updateMerchant_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);

        doReturn(Optional.empty()).when(merchantRepository).findById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(merchantId, request, ownerId))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantAccessService, merchantMapper, outboxEventPublisher);
    }

    @Test
    void updateMerchant_whenOwnerMismatch_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doThrow(new MerchantAccessDeniedException(merchantId))
                .when(merchantAccessService).assertOwner(merchant, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(merchantId, request, ownerId))
                .isInstanceOf(MerchantAccessDeniedException.class);

        verify(merchantMapper, never()).updateEntity(any(), any());
        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(outboxEventPublisher, merchantEventMapper);
    }

    @Test
    void updateMerchant_whenNotEditable_shouldThrowMerchantNotEditableException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UpdateMerchantRequest request = new UpdateMerchantRequest(
                "Updated", MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
        Merchant merchant = merchant(merchantId, MerchantStatus.CLOSED);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(merchantId, request, ownerId))
                .isInstanceOf(MerchantNotEditableException.class);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(merchantMapper, never()).updateEntity(any(), any());
        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(outboxEventPublisher, merchantEventMapper);
    }

    @Test
    void updateMerchantStatusAsAdmin_whenValidTransition_shouldUpdateStatusAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.PENDING_VERIFICATION);
        MerchantResponse response = response(merchantId, MerchantStatus.ACTIVE);
        MerchantUpsertedEvent event = merchantEvent(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);
        doReturn(event).when(merchantEventMapper).toEvent(merchant);

        // Act
        MerchantResponse result = merchantService.updateMerchantStatusAsAdmin(merchantId, MerchantStatus.ACTIVE);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.ACTIVE);

        verify(merchantRepository).save(merchant);
        verify(merchantEventMapper).toEvent(merchant);
        verify(outboxEventPublisher).publish(event);
        verifyNoInteractions(branchRepository, branchEventMapper);
    }

    @Test
    void updateMerchantStatusAsAdmin_whenSameStatus_shouldReturnResponseWithoutChanges() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        MerchantResponse response = response(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        MerchantResponse result = merchantService.updateMerchantStatusAsAdmin(merchantId, MerchantStatus.ACTIVE);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(branchRepository, outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    @Test
    void updateMerchantStatusAsAdmin_whenInvalidTransition_shouldThrowInvalidMerchantStatusTransitionException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.CLOSED);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);

        // Act & Assert
        assertThatThrownBy(
                () -> merchantService.updateMerchantStatusAsAdmin(merchantId, MerchantStatus.ACTIVE))
                .isInstanceOf(InvalidMerchantStatusTransitionException.class);

        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.CLOSED);

        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(branchRepository, outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    @Test
    void updateMerchantStatusAsAdmin_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        doReturn(Optional.empty()).when(merchantRepository).findWithLockById(merchantId);

        // Act & Assert
        assertThatThrownBy(
                () -> merchantService.updateMerchantStatusAsAdmin(merchantId, MerchantStatus.ACTIVE))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantMapper, branchRepository, outboxEventPublisher);
    }

    @Test
    void updateMerchantStatusAsAdmin_whenTerminalStatus_shouldCloseBranchesAndPublishEvents() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch openBranch = branch(UUID.randomUUID(), BranchStatus.OPEN);
        Branch temporarilyClosedBranch = branch(UUID.randomUUID(), BranchStatus.TEMPORARILY_CLOSED);
        MerchantResponse response = response(merchantId, MerchantStatus.CLOSED);
        MerchantUpsertedEvent merchantEvent = merchantEvent(merchantId, MerchantStatus.CLOSED);
        BranchUpsertedEvent openBranchEvent = branchEvent(openBranch.getId(), merchantId);
        BranchUpsertedEvent temporarilyClosedBranchEvent = branchEvent(temporarilyClosedBranch.getId(), merchantId);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(List.of(openBranch, temporarilyClosedBranch)).when(branchRepository)
                .findAllByMerchantIdAndStatusIn(merchantId, List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);
        doReturn(merchantEvent).when(merchantEventMapper).toEvent(merchant);
        doReturn(openBranchEvent).when(branchEventMapper).toEvent(openBranch);
        doReturn(temporarilyClosedBranchEvent).when(branchEventMapper).toEvent(temporarilyClosedBranch);

        // Act
        MerchantResponse result = merchantService.updateMerchantStatusAsAdmin(merchantId, MerchantStatus.CLOSED);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(openBranch.getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(temporarilyClosedBranch.getStatus()).isEqualTo(BranchStatus.CLOSED);

        verify(branchRepository)
                .findAllByMerchantIdAndStatusIn(merchantId, List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        verify(branchEventMapper).toEvent(openBranch);
        verify(branchEventMapper).toEvent(temporarilyClosedBranch);
        verify(outboxEventPublisher).publish(openBranchEvent);
        verify(outboxEventPublisher).publish(temporarilyClosedBranchEvent);
        verify(merchantEventMapper).toEvent(merchant);
        verify(outboxEventPublisher).publish(merchantEvent);
        verify(merchantRepository).save(merchant);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void updateMerchantStatusAsAdmin_whenPendingToTerminal_shouldNotPublishMerchantEvent(
            MerchantStatus targetStatus) {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.PENDING_VERIFICATION);
        MerchantResponse response = response(merchantId, targetStatus);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(List.of()).when(branchRepository)
                .findAllByMerchantIdAndStatusIn(merchantId, List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        MerchantResponse result = merchantService.updateMerchantStatusAsAdmin(merchantId, targetStatus);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(merchant.getStatus()).isEqualTo(targetStatus);

        verify(branchRepository)
                .findAllByMerchantIdAndStatusIn(merchantId, List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        verify(merchantRepository).save(merchant);
        verifyNoInteractions(outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    @Test
    void closeMerchantAsOwner_whenValidOwner_shouldCloseMerchantAndBranchesAndPublishEvents() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        merchant.setOwnerId(ownerId);
        Branch openBranch = branch(UUID.randomUUID(), BranchStatus.OPEN);
        MerchantResponse response = response(merchantId, MerchantStatus.CLOSED);
        MerchantUpsertedEvent merchantEvent = merchantEvent(merchantId, MerchantStatus.CLOSED);
        BranchUpsertedEvent branchEvent = branchEvent(openBranch.getId(), merchantId);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(List.of(openBranch)).when(branchRepository)
                .findAllByMerchantIdAndStatusIn(
                        merchantId,
                        List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        doReturn(merchant).when(merchantRepository).save(merchant);
        doReturn(response).when(merchantMapper).toResponse(merchant);
        doReturn(merchantEvent).when(merchantEventMapper).toEvent(merchant);
        doReturn(branchEvent).when(branchEventMapper).toEvent(openBranch);

        // Act
        MerchantResponse result = merchantService.closeMerchantAsOwner(merchantId, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(openBranch.getStatus()).isEqualTo(BranchStatus.CLOSED);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(branchRepository)
                .findAllByMerchantIdAndStatusIn(merchantId, List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));
        verify(merchantRepository).save(merchant);
        verify(branchEventMapper).toEvent(openBranch);
        verify(outboxEventPublisher).publish(branchEvent);
        verify(merchantEventMapper).toEvent(merchant);
        verify(outboxEventPublisher).publish(merchantEvent);
    }

    @Test
    void closeMerchantAsOwner_whenMerchantAlreadyClosed_shouldReturnResponseWithoutChanges() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.CLOSED);
        MerchantResponse response = response(merchantId, MerchantStatus.CLOSED);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doReturn(response).when(merchantMapper).toResponse(merchant);

        // Act
        MerchantResponse result = merchantService.closeMerchantAsOwner(merchantId, ownerId);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(branchRepository, outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    @Test
    void closeMerchantAsOwner_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        doReturn(Optional.empty()).when(merchantRepository).findWithLockById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.closeMerchantAsOwner(merchantId, ownerId))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantAccessService, branchRepository, outboxEventPublisher);
    }

    @Test
    void closeMerchantAsOwner_whenOwnerMismatch_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);
        doThrow(new MerchantAccessDeniedException(merchantId))
                .when(merchantAccessService).assertOwner(merchant, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.closeMerchantAsOwner(merchantId, ownerId))
                .isInstanceOf(MerchantAccessDeniedException.class);

        assertThat(merchant.getStatus()).isEqualTo(MerchantStatus.ACTIVE);

        verify(merchantRepository, never()).save(any());
        verifyNoInteractions(branchRepository, outboxEventPublisher, merchantEventMapper, branchEventMapper);
    }

    private Merchant merchant(UUID merchantId, MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setName(MERCHANT_NAME);
        merchant.setDescription(MERCHANT_DESCRIPTION);
        merchant.setPhone(MERCHANT_PHONE);
        merchant.setEmail(MERCHANT_EMAIL);
        merchant.setStatus(status);
        return merchant;
    }

    private Branch branch(UUID branchId, BranchStatus status) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setStatus(status);
        branch.setAddress("Test address");
        return branch;
    }

    private MerchantResponse response(UUID merchantId, MerchantStatus status) {
        return new MerchantResponse(
                merchantId, MERCHANT_NAME, MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL, status);
    }

    private MerchantUpsertedEvent merchantEvent(UUID merchantId, MerchantStatus status) {
        return new MerchantUpsertedEvent(
                merchantId,
                MERCHANT_NAME,
                com.fudly.common.merchant.MerchantStatus.valueOf(status.name()));
    }

    private BranchUpsertedEvent branchEvent(UUID branchId, UUID merchantId) {
        return new BranchUpsertedEvent(
                branchId,
                merchantId,
                "Test address",
                0.0,
                0.0,
                Branch.DEFAULT_TIMEZONE,
                false,
                List.of(),
                com.fudly.common.merchant.BranchStatus.CLOSED);
    }
}
