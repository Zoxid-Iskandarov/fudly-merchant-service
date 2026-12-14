package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchAccessDeniedException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchAccessService {
    private final BranchStaffRepository branchStaffRepository;

    public void assertOwnerOf(Branch branch, UUID userId) {
        if (!isOwner(branch, userId)) {
            throw new BranchAccessDeniedException(branch.getId());
        }
    }

    public void assertOwnerOrStaffOf(Branch branch, UUID userId) {
        if (isOwner(branch, userId) || branchStaffRepository.existsByBranchIdAndUserId(branch.getId(), userId)) {
            return;
        }

        throw new BranchAccessDeniedException(branch.getId());
    }

    private boolean isOwner(Branch branch, UUID userId) {
        return Objects.equals(branch.getMerchant().getOwnerId(), userId);
    }
}
