package com.fudly.merchant.merchant.application;

import com.fudly.merchant.merchant.domain.exception.InvalidMerchantStatusTransitionException;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotEditableException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.merchant.domain.repository.specification.MerchantSpecifications;
import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantFilter;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.shared.api.PageResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.merchant.api.mapper.MerchantMapper;
import com.fudly.merchant.access.MerchantVisibilityService;
import com.fudly.merchant.shared.outbox.BranchEventMapper;
import com.fudly.merchant.shared.outbox.MerchantEventMapper;
import com.fudly.merchant.shared.outbox.OutboxEventPublisher;
import com.fudly.merchant.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MerchantService {
    private final MerchantRepository merchantRepository;
    private final BranchRepository branchRepository;
    private final MerchantVisibilityService merchantVisibilityService;
    private final MerchantMapper merchantMapper;
    private final OutboxEventPublisher outboxEventPublisher;
    private final MerchantEventMapper merchantEventMapper;
    private final BranchEventMapper branchEventMapper;

    public MerchantResponse getMerchantById(UUID merchantId, CurrentUser viewer) {
        Merchant merchant = getMerchantOrThrow(merchantId);
        merchantVisibilityService.assertMerchantVisible(merchant, viewer);

        return merchantMapper.toResponse(merchant);
    }

    public List<MerchantResponse> getMerchantsByOwnerId(UUID ownerId) {
        return merchantRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerId)
                .stream()
                .map(merchantMapper::toResponse)
                .toList();
    }

    public PageResponse<MerchantResponse> getMerchants(MerchantFilter filter, Pageable pageable) {
        Page<Merchant> merchants = merchantRepository.findAll(
                MerchantSpecifications.hasStatus(filter.getStatus()),
                pageable);

        return PageResponse.from(merchants.map(merchantMapper::toResponse));
    }

    @Transactional
    public MerchantResponse createMerchant(CreateMerchantRequest request, UUID ownerId) {
        Merchant merchant = merchantMapper.toEntity(request);
        merchant.setOwnerId(ownerId);
        merchant.setStatus(MerchantStatus.PENDING_VERIFICATION);

        return merchantMapper.toResponse(merchantRepository.save(merchant));
    }

    @Transactional
    public MerchantResponse updateMerchant(UUID merchantId, UpdateMerchantRequest request, UUID ownerId) {
        Merchant merchant = getMerchantOrThrow(merchantId);
        assertOwner(merchant, ownerId);
        assertEditable(merchant);

        merchantMapper.updateEntity(request, merchant);
        Merchant saved = merchantRepository.save(merchant);
        publishIfActive(saved);

        return merchantMapper.toResponse(saved);
    }

    @Transactional
    public MerchantResponse updateMerchantStatusAsAdmin(UUID merchantId, MerchantStatus targetStatus) {
        return changeStatus(getMerchantWithLockOrThrow(merchantId), targetStatus);
    }

    @Transactional
    public MerchantResponse closeMerchantAsOwner(UUID merchantId, UUID ownerId) {
        Merchant merchant = getMerchantWithLockOrThrow(merchantId);
        assertOwner(merchant, ownerId);

        return changeStatus(merchant, MerchantStatus.CLOSED);
    }

    private MerchantResponse changeStatus(Merchant merchant, MerchantStatus targetStatus) {
        MerchantStatus currentStatus = merchant.getStatus();

        if (currentStatus == targetStatus) {
            return merchantMapper.toResponse(merchant);
        }

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new InvalidMerchantStatusTransitionException(merchant.getId(), currentStatus, targetStatus);
        }

        merchant.setStatus(targetStatus);
        if (targetStatus.isTerminal()) {
            closeBranches(merchant.getId());
        }

        Merchant saved = merchantRepository.save(merchant);
        if (shouldPublishStatusChange(currentStatus, targetStatus)) {
            publish(saved);
        }

        return merchantMapper.toResponse(saved);
    }

    private void closeBranches(UUID merchantId) {
        List<Branch> branches = branchRepository.findAllByMerchantIdAndStatusIn(
                merchantId,
                List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED));

        for (Branch branch : branches) {
            branch.setStatus(BranchStatus.CLOSED);
            outboxEventPublisher.publish(branchEventMapper.toEvent(branch));
        }
    }

    private void publishIfActive(Merchant merchant) {
        if (merchant.getStatus() == MerchantStatus.PENDING_VERIFICATION) {
            return;
        }

        publish(merchant);
    }

    private void publish(Merchant merchant) {
        outboxEventPublisher.publish(merchantEventMapper.toEvent(merchant));
    }

    private boolean shouldPublishStatusChange(MerchantStatus currentStatus, MerchantStatus targetStatus) {
        return currentStatus != MerchantStatus.PENDING_VERIFICATION || targetStatus == MerchantStatus.ACTIVE;
    }

    private Merchant getMerchantOrThrow(UUID merchantId) {
        return merchantRepository.findById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    private Merchant getMerchantWithLockOrThrow(UUID merchantId) {
        return merchantRepository.findWithLockById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    private void assertOwner(Merchant merchant, UUID ownerId) {
        if (!Objects.equals(merchant.getOwnerId(), ownerId)) {
            throw new MerchantAccessDeniedException(merchant.getId());
        }
    }

    private void assertEditable(Merchant merchant) {
        if (merchant.getStatus().isEditable()) {
            return;
        }

        throw new MerchantNotEditableException(merchant.getId(), merchant.getStatus());
    }
}
