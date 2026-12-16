package com.fudly.merchant.branch.application;

import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.api.mapper.BranchMapper;
import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStatusNotAllowedException;
import com.fudly.merchant.branch.domain.exception.InvalidBranchStatusTransitionException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.Branch_;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.merchant.application.MerchantAccessService;
import com.fudly.merchant.merchant.application.MerchantVisibilityService;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.BranchEventMapper;
import com.fudly.merchant.shared.outbox.OutboxEventPublisher;
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BranchServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final Sort EXPECTED_BRANCH_SORT = Sort.by(Sort.Order.asc(Branch_.CREATED_AT), Sort.Order.asc(Branch_.ID));
    private static final String ADDRESS = "Test address";
    private static final double LATITUDE = 41.311;
    private static final double LONGITUDE = 69.24;
    private static final String TIMEZONE = "Asia/Tashkent";

    @Mock
    private BranchRepository branchRepository;

    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private BranchAccessService branchAccessService;

    @Mock
    private BranchStateGuard branchStateGuard;

    @Mock
    private MerchantAccessService merchantAccessService;

    @Mock
    private MerchantVisibilityService merchantVisibilityService;

    @Mock
    private BranchMapper branchMapper;

    @Mock
    private Clock clock;

    @Mock
    private OutboxEventPublisher outboxEventPublisher;

    @Mock
    private BranchEventMapper branchEventMapper;

    @InjectMocks
    private BranchService branchService;

    @Test
    void getBranchesByMerchantId_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        doReturn(Optional.empty()).when(merchantRepository).findById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchesByMerchantId(merchantId, viewer))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantVisibilityService, branchRepository, branchMapper, clock);
    }

    @Test
    void getBranchesByMerchantId_whenMerchantHidden_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.SUSPENDED);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doThrow(new MerchantNotFoundException(merchantId))
                .when(merchantVisibilityService).assertMerchantVisible(merchant, viewer);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchesByMerchantId(merchantId, viewer))
                .isInstanceOf(MerchantNotFoundException.class);

        verify(merchantVisibilityService, never()).canSeeClosedBranches(any(), any());
        verifyNoInteractions(branchRepository, branchMapper, clock);
    }

    @Test
    void getBranchesByMerchantId_whenViewerCanSeeClosedBranches_shouldReturnMappedBranches() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), true);
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch firstBranch = branch(UUID.randomUUID(), merchant, BranchStatus.OPEN);
        Branch secondBranch = branch(UUID.randomUUID(), merchant, BranchStatus.CLOSED);
        BranchResponse firstResponse = response(firstBranch, merchantId);
        BranchResponse secondResponse = response(secondBranch, merchantId);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doReturn(true).when(merchantVisibilityService).canSeeClosedBranches(merchant, viewer);
        doReturn(NOW).when(clock).instant();
        doReturn(List.of(firstBranch, secondBranch)).when(branchRepository)
                .findAll(ArgumentMatchers.<Specification<Branch>>any(), eq(EXPECTED_BRANCH_SORT));
        doReturn(firstResponse).when(branchMapper).toResponse(firstBranch, NOW);
        doReturn(secondResponse).when(branchMapper).toResponse(secondBranch, NOW);

        // Act
        List<BranchResponse> result = branchService.getBranchesByMerchantId(merchantId, viewer);

        // Assert
        assertThat(result).containsExactly(firstResponse, secondResponse);

        verify(merchantVisibilityService).assertMerchantVisible(merchant, viewer);
        verify(merchantVisibilityService).canSeeClosedBranches(merchant, viewer);
        verify(branchRepository)
                .findAll(ArgumentMatchers.<Specification<Branch>>any(), eq(EXPECTED_BRANCH_SORT));
        verify(branchMapper).toResponse(firstBranch, NOW);
        verify(branchMapper).toResponse(secondBranch, NOW);
        verify(clock, times(1)).instant();
    }

    @Test
    void getBranchesByMerchantId_whenViewerCannotSeeClosedBranches_shouldReturnMappedBranches() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(UUID.randomUUID(), merchant, BranchStatus.OPEN);
        BranchResponse response = response(branch, merchantId);

        doReturn(Optional.of(merchant)).when(merchantRepository).findById(merchantId);
        doReturn(false).when(merchantVisibilityService).canSeeClosedBranches(merchant, viewer);
        doReturn(NOW).when(clock).instant();
        doReturn(List.of(branch)).when(branchRepository)
                .findAll(ArgumentMatchers.<Specification<Branch>>any(), eq(EXPECTED_BRANCH_SORT));
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        List<BranchResponse> result = branchService.getBranchesByMerchantId(merchantId, viewer);

        // Assert
        assertThat(result).containsExactly(response);

        verify(merchantVisibilityService).canSeeClosedBranches(merchant, viewer);
        verify(branchRepository).findAll(ArgumentMatchers.<Specification<Branch>>any(), eq(EXPECTED_BRANCH_SORT));
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void getBranchById_whenBranchExistsAndVisible_shouldReturnBranchResponse() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);
        BranchResponse response = response(branch, merchantId);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.getBranchById(branchId, viewer);

        // Assert
        assertThat(result).isSameAs(response);

        verify(merchantVisibilityService).assertBranchVisible(branch, viewer);
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void getBranchById_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);

        doThrow(new BranchNotFoundException(branchId))
                .when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchById(branchId, viewer))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(merchantVisibilityService, branchMapper, clock);
    }

    @Test
    void getBranchById_whenBranchHidden_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false);
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(branch).when(branchStateGuard).getBranchWithMerchantOrThrow(branchId);
        doThrow(new BranchNotFoundException(branchId))
                .when(merchantVisibilityService).assertBranchVisible(branch, viewer);

        // Act & Assert
        assertThatThrownBy(() -> branchService.getBranchById(branchId, viewer))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchMapper, clock);
    }

    @Test
    void getBranchesByStaffId_whenBranchesExist_shouldReturnMappedBranches() {
        // Arrange
        UUID staffId = UUID.randomUUID();
        Merchant merchant = merchant(UUID.randomUUID(), UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch firstBranch = branch(UUID.randomUUID(), merchant, BranchStatus.OPEN);
        Branch secondBranch = branch(UUID.randomUUID(), merchant, BranchStatus.CLOSED);
        BranchResponse firstResponse = response(firstBranch, merchant.getId());
        BranchResponse secondResponse = response(secondBranch, merchant.getId());

        doReturn(NOW).when(clock).instant();
        doReturn(List.of(firstBranch, secondBranch)).when(branchRepository).findAllByStaffUserId(staffId);
        doReturn(firstResponse).when(branchMapper).toResponse(firstBranch, NOW);
        doReturn(secondResponse).when(branchMapper).toResponse(secondBranch, NOW);

        // Act
        List<BranchResponse> result = branchService.getBranchesByStaffId(staffId);

        // Assert
        assertThat(result).containsExactly(firstResponse, secondResponse);

        verify(branchRepository).findAllByStaffUserId(staffId);
        verify(branchMapper).toResponse(firstBranch, NOW);
        verify(branchMapper).toResponse(secondBranch, NOW);
        verify(clock, times(1)).instant();
    }

    @Test
    void getBranchesByStaffId_whenNoBranchesExist_shouldReturnEmptyList() {
        // Arrange
        UUID staffId = UUID.randomUUID();

        doReturn(NOW).when(clock).instant();
        doReturn(List.of()).when(branchRepository).findAllByStaffUserId(staffId);

        // Act
        List<BranchResponse> result = branchService.getBranchesByStaffId(staffId);

        // Assert
        assertThat(result).isEmpty();

        verify(branchRepository).findAllByStaffUserId(staffId);
        verifyNoInteractions(branchMapper);
    }

    @Test
    void createBranch_whenValidRequestAndScheduleProvided_shouldCreateOpenBranchWithSortedScheduleAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        OpeningHours mondayLate = openingHours(DayOfWeek.MONDAY, 18);
        OpeningHours mondayEarly = openingHours(DayOfWeek.MONDAY, 8);
        OpeningHours wednesday = openingHours(DayOfWeek.WEDNESDAY, 9);
        CreateBranchRequest request = createRequest(false, List.of(wednesday, mondayLate, mondayEarly));
        Branch mappedBranch = new Branch();
        mappedBranch.setId(branchId);
        BranchResponse response = response(branchId, merchantId, BranchStatus.OPEN);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(mappedBranch).when(branchMapper).toEntity(request);
        doReturn(mappedBranch).when(branchRepository).save(mappedBranch);
        doReturn(event).when(branchEventMapper).toEvent(mappedBranch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(mappedBranch, NOW);

        // Act
        BranchResponse result = branchService.createBranch(merchantId, request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(mappedBranch.getMerchant()).isSameAs(merchant);
        assertThat(mappedBranch.getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(mappedBranch.getOpeningHours()).containsExactly(mondayEarly, mondayLate, wednesday);

        verify(branchAccessService, never()).assertOwnerOf(any(), any());
        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verify(branchStateGuard).assertMerchantActive(merchant);
        verify(branchMapper).toEntity(request);
        verify(branchRepository).save(mappedBranch);
        verify(branchEventMapper).toEvent(mappedBranch);
        verify(outboxEventPublisher).publish(event);
        verify(branchMapper).toResponse(mappedBranch, NOW);
    }

    @Test
    void createBranch_whenOpen24x7_shouldClearOpeningHoursAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        CreateBranchRequest request = createRequest(true, List.of(openingHours(DayOfWeek.MONDAY, 8)));
        Branch mappedBranch = new Branch();
        mappedBranch.setId(UUID.randomUUID());
        mappedBranch.setOpeningHours(List.of(openingHours(DayOfWeek.MONDAY, 8)));
        BranchResponse response = response(mappedBranch.getId(), merchantId, BranchStatus.OPEN);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doReturn(mappedBranch).when(branchMapper).toEntity(request);
        doReturn(mappedBranch).when(branchRepository).save(mappedBranch);
        doReturn(event).when(branchEventMapper).toEvent(mappedBranch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(mappedBranch, NOW);

        // Act
        BranchResponse result = branchService.createBranch(merchantId, request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(mappedBranch.getOpeningHours()).isEmpty();
        verify(branchEventMapper).toEvent(mappedBranch);
        verify(outboxEventPublisher).publish(event);
    }

    @Test
    void createBranch_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        CreateBranchRequest request = createRequest(false, List.of());

        doThrow(new MerchantNotFoundException(merchantId))
                .when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchantId, request, UUID.randomUUID()))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(merchantAccessService, branchAccessService, branchMapper, branchRepository,
                branchEventMapper, outboxEventPublisher, clock);
    }

    @Test
    void createBranch_whenOwnerMismatch_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        CreateBranchRequest request = createRequest(false, List.of());

        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doThrow(new MerchantAccessDeniedException(merchantId))
                .when(merchantAccessService).assertOwner(merchant, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchantId, request, ownerId))
                .isInstanceOf(MerchantAccessDeniedException.class);

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verifyNoInteractions(branchAccessService, branchMapper, branchRepository, branchEventMapper,
                outboxEventPublisher, clock);
    }

    @Test
    void createBranch_whenMerchantNotActive_shouldThrowMerchantNotActiveException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.SUSPENDED);
        CreateBranchRequest request = createRequest(false, List.of());

        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(merchantId);
        doThrow(new MerchantNotActiveException(merchantId, MerchantStatus.SUSPENDED))
                .when(branchStateGuard).assertMerchantActive(merchant);

        // Act & Assert
        assertThatThrownBy(() -> branchService.createBranch(merchantId, request, ownerId))
                .isInstanceOf(MerchantNotActiveException.class);

        verify(merchantAccessService).assertOwner(merchant, ownerId);
        verifyNoInteractions(branchAccessService, branchMapper, branchRepository, branchEventMapper,
                outboxEventPublisher, clock);
    }

    @Test
    void updateBranch_whenValidAndEditable_shouldUpdateSortScheduleAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);
        OpeningHours mondayLate = openingHours(DayOfWeek.MONDAY, 18);
        OpeningHours mondayEarly = openingHours(DayOfWeek.MONDAY, 8);
        UpdateBranchRequest request = updateRequest(false, List.of(mondayLate, mondayEarly));
        BranchResponse response = response(branch, merchantId);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(branch).when(branchRepository).save(branch);
        doReturn(event).when(branchEventMapper).toEvent(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.updateBranch(branchId, request, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getOpeningHours()).containsExactly(mondayEarly, mondayLate);

        verify(branchStateGuard).getMerchantWithLockOrThrow(branch);
        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStateGuard).assertMerchantActive(merchant);
        verify(branchStateGuard).assertBranchEditable(branch);
        verify(branchMapper).updateEntity(request, branch);
        verify(branchRepository).save(branch);
        verify(branchEventMapper).toEvent(branch);
        verify(outboxEventPublisher).publish(event);
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void updateBranch_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doReturn(Optional.empty()).when(branchRepository).findById(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(
                branchId, updateRequest(false, List.of()), UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchStateGuard, branchAccessService, branchMapper, branchEventMapper,
                outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranch_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doThrow(new MerchantNotFoundException(merchantId))
                .when(branchStateGuard).getMerchantWithLockOrThrow(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(
                branchId, updateRequest(false, List.of()), UUID.randomUUID()))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(branchAccessService, branchMapper, branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranch_whenOwnerMismatch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new BranchAccessDeniedException(branchId))
                .when(branchAccessService).assertOwnerOf(branch, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branchId, updateRequest(false, List.of()), ownerId))
                .isInstanceOf(BranchAccessDeniedException.class);

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verify(branchMapper, never()).updateEntity(any(), any());
        verifyNoInteractions(branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranch_whenMerchantNotActive_shouldThrowMerchantNotActiveException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new MerchantNotActiveException(merchantId, MerchantStatus.SUSPENDED))
                .when(branchStateGuard).assertMerchantActive(merchant);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branchId, updateRequest(false, List.of()), ownerId))
                .isInstanceOf(MerchantNotActiveException.class);

        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verify(branchMapper, never()).updateEntity(any(), any());
        verifyNoInteractions(branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranch_whenBranchNotEditable_shouldThrowBranchNotEditableException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.CLOSED);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new BranchNotEditableException(branchId, BranchStatus.CLOSED))
                .when(branchStateGuard).assertBranchEditable(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranch(branchId, updateRequest(false, List.of()), ownerId))
                .isInstanceOf(BranchNotEditableException.class);

        verify(branchStateGuard).assertMerchantActive(merchant);
        verify(branchMapper, never()).updateEntity(any(), any());
        verifyNoInteractions(branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenClosingTemporarily_shouldUpdateStatusAndPublishWithoutActiveMerchantCheck() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);
        BranchResponse response = response(branch, merchantId);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(branch).when(branchRepository).save(branch);
        doReturn(event).when(branchEventMapper).toEvent(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.TEMPORARILY_CLOSED, userId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);

        verify(branchAccessService).assertOwnerOrStaffOf(branch, userId);
        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchRepository).save(branch);
        verify(outboxEventPublisher).publish(event);
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenReopeningAndMerchantActive_shouldUpdateStatusAndPublish() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, userId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.TEMPORARILY_CLOSED);
        BranchResponse response = response(branch, merchantId);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(branch).when(branchRepository).save(branch);
        doReturn(event).when(branchEventMapper).toEvent(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.OPEN, userId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.OPEN);

        verify(branchAccessService).assertOwnerOrStaffOf(branch, userId);
        verify(branchStateGuard).assertMerchantActive(merchant);
        verify(branchRepository).save(branch);
        verify(outboxEventPublisher).publish(event);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenReopeningAndMerchantNotActive_shouldThrowMerchantNotActiveException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.TEMPORARILY_CLOSED);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new MerchantNotActiveException(merchantId, MerchantStatus.SUSPENDED))
                .when(branchStateGuard).assertMerchantActive(merchant);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.OPEN, userId))
                .isInstanceOf(MerchantNotActiveException.class);

        assertThat(branch.getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);

        verify(branchAccessService).assertOwnerOrStaffOf(branch, userId);
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchMapper, branchEventMapper, outboxEventPublisher, clock);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenSameStatus_shouldReturnResponseWithoutSavingOrPublishing() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.TEMPORARILY_CLOSED);
        BranchResponse response = response(branch, merchantId);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.TEMPORARILY_CLOSED, userId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchEventMapper, outboxEventPublisher);
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenTargetIsClosed_shouldThrowBranchStatusNotAllowedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.CLOSED, userId))
                .isInstanceOf(BranchStatusNotAllowedException.class)
                .hasMessageContaining(branchId.toString());

        assertThat(branch.getStatus()).isEqualTo(BranchStatus.OPEN);

        verify(branchAccessService).assertOwnerOrStaffOf(branch, userId);
        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchMapper, branchEventMapper, outboxEventPublisher, clock);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenInvalidTransition_shouldThrowInvalidBranchStatusTransitionException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.CLOSED);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.OPEN, userId))
                .isInstanceOf(InvalidBranchStatusTransitionException.class)
                .hasMessageContaining(branchId.toString());

        assertThat(branch.getStatus()).isEqualTo(BranchStatus.CLOSED);

        verify(branchStateGuard).assertMerchantActive(merchant);
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchMapper, branchEventMapper, outboxEventPublisher, clock);
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doReturn(Optional.empty()).when(branchRepository).findById(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.OPEN, UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchStateGuard, branchAccessService, branchMapper, branchEventMapper,
                outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doThrow(new MerchantNotFoundException(merchantId))
                .when(branchStateGuard).getMerchantWithLockOrThrow(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(branchId, BranchStatus.OPEN, UUID.randomUUID()))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(branchAccessService, branchMapper, branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void updateBranchStatusAsOwnerOrStaff_whenAccessDenied_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new BranchAccessDeniedException(branchId)).when(branchAccessService).assertOwnerOrStaffOf(branch, userId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.updateBranchStatusAsOwnerOrStaff(
                branchId, BranchStatus.TEMPORARILY_CLOSED, userId))
                .isInstanceOf(BranchAccessDeniedException.class);

        assertThat(branch.getStatus()).isEqualTo(BranchStatus.OPEN);

        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchMapper, branchEventMapper, outboxEventPublisher, clock);
    }

    @Test
    void closeBranchAsOwner_whenValidOwner_shouldCloseBranchAndPublishEvent() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.SUSPENDED);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);
        BranchResponse response = response(branch, merchantId);
        BranchUpsertedEvent event = mock(BranchUpsertedEvent.class);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(branch).when(branchRepository).save(branch);
        doReturn(event).when(branchEventMapper).toEvent(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.closeBranchAsOwner(branchId, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.CLOSED);

        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verify(branchRepository).save(branch);
        verify(branchEventMapper).toEvent(branch);
        verify(outboxEventPublisher).publish(event);
        verify(branchMapper).toResponse(branch, NOW);
    }

    @Test
    void closeBranchAsOwner_whenBranchAlreadyClosed_shouldReturnResponseWithoutSavingOrPublishing() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, ownerId, MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.CLOSED);
        BranchResponse response = response(branch, merchantId);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doReturn(NOW).when(clock).instant();
        doReturn(response).when(branchMapper).toResponse(branch, NOW);

        // Act
        BranchResponse result = branchService.closeBranchAsOwner(branchId, ownerId);

        // Assert
        assertThat(result).isSameAs(response);
        assertThat(branch.getStatus()).isEqualTo(BranchStatus.CLOSED);

        verify(branchAccessService).assertOwnerOf(branch, ownerId);
        verify(branchStateGuard, never()).assertMerchantActive(any());
        verify(branchStateGuard, never()).assertBranchEditable(any());
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchEventMapper, outboxEventPublisher);
    }

    @Test
    void closeBranchAsOwner_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doReturn(Optional.empty()).when(branchRepository).findById(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branchId, UUID.randomUUID()))
                .isInstanceOf(BranchNotFoundException.class);

        verifyNoInteractions(branchStateGuard, branchAccessService, branchMapper, branchEventMapper,
                outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void closeBranchAsOwner_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doThrow(new MerchantNotFoundException(merchantId))
                .when(branchStateGuard).getMerchantWithLockOrThrow(branch);

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branchId, UUID.randomUUID()))
                .isInstanceOf(MerchantNotFoundException.class);

        verifyNoInteractions(branchAccessService, branchMapper, branchEventMapper, outboxEventPublisher, clock);
        verify(branchRepository, never()).save(any());
    }

    @Test
    void closeBranchAsOwner_whenOwnerMismatch_shouldThrowBranchAccessDeniedException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, UUID.randomUUID(), MerchantStatus.ACTIVE);
        Branch branch = branch(branchId, merchant, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findById(branchId);
        doReturn(merchant).when(branchStateGuard).getMerchantWithLockOrThrow(branch);
        doThrow(new BranchAccessDeniedException(branchId))
                .when(branchAccessService).assertOwnerOf(branch, ownerId);

        // Act & Assert
        assertThatThrownBy(() -> branchService.closeBranchAsOwner(branchId, ownerId))
                .isInstanceOf(BranchAccessDeniedException.class);

        assertThat(branch.getStatus()).isEqualTo(BranchStatus.OPEN);
        verify(branchRepository, never()).save(any());
        verifyNoInteractions(branchMapper, branchEventMapper, outboxEventPublisher, clock);
    }

    private Merchant merchant(UUID merchantId, UUID ownerId, MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setOwnerId(ownerId);
        merchant.setName("Test merchant");
        merchant.setStatus(status);
        return merchant;
    }

    private Branch branch(UUID branchId, Merchant merchant, BranchStatus status) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setMerchant(merchant);
        branch.setStatus(status);
        branch.setAddress(ADDRESS);
        branch.setLatitude(LATITUDE);
        branch.setLongitude(LONGITUDE);
        branch.setTimezone(TIMEZONE);
        return branch;
    }

    private OpeningHours openingHours(DayOfWeek dayOfWeek, int opensAtHour) {
        return new OpeningHours(dayOfWeek, LocalTime.of(opensAtHour, 0), LocalTime.of(opensAtHour + 4, 0));
    }

    private CreateBranchRequest createRequest(boolean open24x7, List<OpeningHours> openingHours) {
        return new CreateBranchRequest(ADDRESS, LATITUDE, LONGITUDE, TIMEZONE, open24x7, openingHours);
    }

    private UpdateBranchRequest updateRequest(boolean open24x7, List<OpeningHours> openingHours) {
        return new UpdateBranchRequest(ADDRESS, LATITUDE, LONGITUDE, TIMEZONE, open24x7, openingHours);
    }

    private BranchResponse response(Branch branch, UUID merchantId) {
        return response(branch.getId(), merchantId, branch.getStatus());
    }

    private BranchResponse response(UUID branchId, UUID merchantId, BranchStatus status) {
        return new BranchResponse(
                branchId, merchantId, ADDRESS, LATITUDE, LONGITUDE, TIMEZONE,
                false, null, List.of(), status);
    }
}
