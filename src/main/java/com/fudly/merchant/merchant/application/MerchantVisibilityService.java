package com.fudly.merchant.merchant.application;

import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MerchantVisibilityService {
    private final BranchStaffRepository branchStaffRepository;

    public void assertMerchantVisible(Merchant merchant, CurrentUser viewer) {
        if (isMerchantVisible(merchant, viewer)) {
            return;
        }

        throw new MerchantNotFoundException(merchant.getId());
    }

    public void assertBranchVisible(Branch branch, CurrentUser viewer) {
        if (isMerchantVisible(branch.getMerchant(), viewer)) {
            return;
        }

        throw new BranchNotFoundException(branch.getId());
    }

    public boolean canSeeClosedBranches(Merchant merchant, CurrentUser viewer) {
        return viewer.admin() || isOwner(merchant, viewer);
    }

    private boolean isMerchantVisible(Merchant merchant, CurrentUser viewer) {
        if (viewer.admin() || merchant.getStatus().isPubliclyVisible() || isOwner(merchant, viewer)) {
            return true;
        }

        return branchStaffRepository.existsByBranchMerchantIdAndUserId(merchant.getId(), viewer.id());
    }

    private boolean isOwner(Merchant merchant, CurrentUser viewer) {
        return Objects.equals(merchant.getOwnerId(), viewer.id());
    }
}
