package com.fudly.merchant.branch.application;

import com.fudly.merchant.access.BranchAccessService;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStaffAlreadyExistsException;
import com.fudly.merchant.branch.domain.exception.BranchStaffNotFoundException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.branch.api.mapper.BranchStaffMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchStaffService {
    private final BranchRepository branchRepository;
    private final BranchStaffRepository branchStaffRepository;
    private final MerchantRepository merchantRepository;
    private final BranchAccessService branchAccessService;
    private final BranchStaffMapper branchStaffMapper;

    public List<BranchStaffResponse> getStaff(UUID branchId, UUID ownerId) {
        Branch branch = getBranchWithMerchantOrThrow(branchId);
        branchAccessService.assertOwnerOf(branch, ownerId);

        return branchStaffRepository.findAllByBranchIdOrderByCreatedAtAsc(branchId)
                .stream()
                .map(branchStaffMapper::toResponse)
                .toList();
    }

    @Transactional
    public BranchStaffResponse addStaff(UUID branchId, UUID userId, UUID ownerId) {
        UUID merchantId = branchRepository.findMerchantIdById(branchId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
        Merchant merchant = getMerchantWithLockOrThrow(merchantId);

        Branch branch = getBranchWithMerchantOrThrow(branchId);
        branchAccessService.assertOwnerOf(branch, ownerId);
        assertMerchantActive(merchant);
        assertBranchEditable(branch);

        if (branchStaffRepository.existsByBranchIdAndUserId(branchId, userId)) {
            throw new BranchStaffAlreadyExistsException(branchId, userId);
        }

        BranchStaff branchStaff = new BranchStaff();
        branchStaff.setBranch(branch);
        branchStaff.setUserId(userId);

        return branchStaffMapper.toResponse(saveStaffOrThrow(branchStaff, branchId, userId));
    }

    private BranchStaff saveStaffOrThrow(BranchStaff branchStaff, UUID branchId, UUID userId) {
        try {
            return branchStaffRepository.saveAndFlush(branchStaff);
        } catch (DataIntegrityViolationException exception) {
            throw new BranchStaffAlreadyExistsException(branchId, userId);
        }
    }

    @Transactional
    public void removeStaff(UUID branchId, UUID userId, UUID ownerId) {
        Branch branch = getBranchWithMerchantOrThrow(branchId);
        branchAccessService.assertOwnerOf(branch, ownerId);

        BranchStaff branchStaff = branchStaffRepository.findByBranchIdAndUserId(branchId, userId)
                .orElseThrow(() -> new BranchStaffNotFoundException(branchId, userId));

        branchStaffRepository.delete(branchStaff);
    }

    private Branch getBranchWithMerchantOrThrow(UUID branchId) {
        return branchRepository.findWithMerchantById(branchId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
    }

    private Merchant getMerchantWithLockOrThrow(UUID merchantId) {
        return merchantRepository.findWithLockById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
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
}
