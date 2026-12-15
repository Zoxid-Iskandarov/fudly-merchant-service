package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStatusNotAllowedException;
import com.fudly.merchant.branch.domain.exception.InvalidBranchStatusTransitionException;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.Branch_;
import com.fudly.merchant.branch.domain.model.OpeningHours;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.specification.BranchSpecifications;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.api.mapper.BranchMapper;
import com.fudly.merchant.merchant.application.MerchantVisibilityService;
import com.fudly.merchant.shared.outbox.BranchEventMapper;
import com.fudly.merchant.shared.outbox.OutboxEventPublisher;
import com.fudly.merchant.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchService {
    private final BranchRepository branchRepository;
    private final MerchantRepository merchantRepository;
    private final BranchAccessService branchAccessService;
    private final MerchantVisibilityService merchantVisibilityService;
    private final BranchMapper branchMapper;
    private final Clock clock;
    private final OutboxEventPublisher outboxEventPublisher;
    private final BranchEventMapper branchEventMapper;

    public List<BranchResponse> getBranchesByMerchantId(UUID merchantId, CurrentUser viewer) {
        Merchant merchant = getMerchantOrThrow(merchantId);
        merchantVisibilityService.assertMerchantVisible(merchant, viewer);

        Specification<Branch> specification = BranchSpecifications.belongsToMerchant(merchant.getId());
        if (!merchantVisibilityService.canSeeClosedBranches(merchant, viewer)) {
            specification = specification.and(BranchSpecifications.excludesStatus(BranchStatus.CLOSED));
        }

        Instant now = clock.instant();
        return branchRepository.findAll(specification, Sort.by(Sort.Direction.ASC, Branch_.CREATED_AT, Branch_.ID))
                .stream()
                .map(branch -> branchMapper.toResponse(branch, now))
                .toList();
    }

    public BranchResponse getBranchById(UUID branchId, CurrentUser viewer) {
        Branch branch = getBranchWithMerchantOrThrow(branchId);
        merchantVisibilityService.assertBranchVisible(branch, viewer);

        return toResponse(branch);
    }

    public List<BranchResponse> getBranchesByStaffId(UUID staffId) {
        Instant now = clock.instant();
        return branchRepository.findAllByStaffUserId(staffId)
                .stream()
                .map(branch -> branchMapper.toResponse(branch, now))
                .toList();
    }

    @Transactional
    public BranchResponse createBranch(UUID merchantId, CreateBranchRequest request, UUID ownerId) {
        Merchant merchant = getMerchantWithLockOrThrow(merchantId);
        assertOwner(merchant, ownerId);
        assertMerchantActive(merchant);

        Branch branch = branchMapper.toEntity(request);
        branch.setMerchant(merchant);
        branch.setStatus(BranchStatus.OPEN);
        normalizeSchedule(branch, request.open24x7(), request.openingHours());

        return publishAndMap(branchRepository.save(branch));
    }

    @Transactional
    public BranchResponse updateBranch(UUID branchId, UpdateBranchRequest request, UUID ownerId) {
        Branch branch = getBranchOrThrow(branchId);
        Merchant merchant = getMerchantWithLockOrThrow(branch);
        branchAccessService.assertOwnerOf(branch, ownerId);
        assertMerchantActive(merchant);
        assertBranchEditable(branch);

        branchMapper.updateEntity(request, branch);
        normalizeSchedule(branch, request.open24x7(), request.openingHours());

        return publishAndMap(branchRepository.save(branch));
    }

    @Transactional
    public BranchResponse updateBranchStatusAsOwnerOrStaff(UUID branchId, BranchStatus targetStatus, UUID userId) {
        Branch branch = getBranchOrThrow(branchId);
        Merchant merchant = getMerchantWithLockOrThrow(branch);
        branchAccessService.assertOwnerOrStaffOf(branch, userId);
        assertStatusAllowedForUpdate(branch, targetStatus);
        assertOpeningAllowed(merchant, targetStatus);

        return changeStatus(branch, targetStatus);
    }

    @Transactional
    public BranchResponse closeBranchAsOwner(UUID branchId, UUID ownerId) {
        Branch branch = getBranchOrThrow(branchId);
        getMerchantWithLockOrThrow(branch);
        branchAccessService.assertOwnerOf(branch, ownerId);

        return changeStatus(branch, BranchStatus.CLOSED);
    }

    private BranchResponse changeStatus(Branch branch, BranchStatus targetStatus) {
        BranchStatus currentStatus = branch.getStatus();

        if (currentStatus == targetStatus) {
            return toResponse(branch);
        }

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new InvalidBranchStatusTransitionException(branch.getId(), currentStatus, targetStatus);
        }

        branch.setStatus(targetStatus);
        return publishAndMap(branchRepository.save(branch));
    }

    private BranchResponse publishAndMap(Branch branch) {
        outboxEventPublisher.publish(branchEventMapper.toEvent(branch));

        return toResponse(branch);
    }

    private BranchResponse toResponse(Branch branch) {
        return branchMapper.toResponse(branch, clock.instant());
    }

    private void assertStatusAllowedForUpdate(Branch branch, BranchStatus targetStatus) {
        if (targetStatus.canBeSetByStatusUpdate()) {
            return;
        }

        throw new BranchStatusNotAllowedException(branch.getId(), targetStatus);
    }

    private void assertOpeningAllowed(Merchant merchant, BranchStatus targetStatus) {
        if (targetStatus != BranchStatus.OPEN) {
            return;
        }

        assertMerchantActive(merchant);
    }

    private Branch getBranchOrThrow(UUID branchId) {
        return branchRepository.findById(branchId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
    }

    private Branch getBranchWithMerchantOrThrow(UUID branchId) {
        return branchRepository.findWithMerchantById(branchId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
    }

    private Merchant getMerchantWithLockOrThrow(UUID merchantId) {
        return merchantRepository.findWithLockById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    private Merchant getMerchantWithLockOrThrow(Branch branch) {
        return getMerchantWithLockOrThrow(branch.getMerchant().getId());
    }

    private Merchant getMerchantOrThrow(UUID merchantId) {
        return merchantRepository.findById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    private void assertOwner(Merchant merchant, UUID ownerId) {
        if (!Objects.equals(merchant.getOwnerId(), ownerId)) {
            throw new MerchantAccessDeniedException(merchant.getId());
        }
    }

    private void assertMerchantActive(Merchant merchant) {
        if (merchant.getStatus().isActive()) {
            return;
        }

        throw new MerchantNotActiveException(merchant.getId(), merchant.getStatus());
    }

    private void assertBranchEditable(Branch branch) {
        if (branch.getStatus().isEditable()) {
            return;
        }

        throw new BranchNotEditableException(branch.getId(), branch.getStatus());
    }

    private void normalizeSchedule(Branch branch, boolean open24x7, List<OpeningHours> openingHours) {
        if (open24x7) {
            branch.setOpeningHours(List.of());
            return;
        }

        if (openingHours != null) {
            branch.setOpeningHours(sorted(openingHours));
        }
    }

    private List<OpeningHours> sorted(List<OpeningHours> openingHours) {
        return openingHours.stream()
                .sorted(Comparator.comparing(OpeningHours::dayOfWeek).thenComparing(OpeningHours::opensAt))
                .toList();
    }
}
