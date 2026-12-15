package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.exception.BranchStaffAlreadyExistsException;
import com.fudly.merchant.branch.domain.exception.BranchStaffNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.merchant.domain.model.Merchant;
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
    private final BranchAccessService branchAccessService;
    private final BranchStateGuard branchStateGuard;
    private final BranchStaffMapper branchStaffMapper;

    public List<BranchStaffResponse> getStaff(UUID branchId, UUID ownerId) {
        Branch branch = branchStateGuard.getBranchWithMerchantOrThrow(branchId);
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
        Merchant merchant = branchStateGuard.getMerchantWithLockOrThrow(merchantId);

        Branch branch = branchStateGuard.getBranchWithMerchantOrThrow(branchId);
        branchAccessService.assertOwnerOf(branch, ownerId);
        branchStateGuard.assertMerchantActive(merchant);
        branchStateGuard.assertBranchEditable(branch);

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
        Branch branch = branchStateGuard.getBranchWithMerchantOrThrow(branchId);
        branchAccessService.assertOwnerOf(branch, ownerId);

        BranchStaff branchStaff = branchStaffRepository.findByBranchIdAndUserId(branchId, userId)
                .orElseThrow(() -> new BranchStaffNotFoundException(branchId, userId));

        branchStaffRepository.delete(branchStaff);
    }
}
