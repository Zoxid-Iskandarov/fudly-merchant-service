package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchStateGuard {
    private final BranchRepository branchRepository;
    private final MerchantRepository merchantRepository;

    public Branch getBranchWithMerchantOrThrow(UUID branchId) {
        return branchRepository.findWithMerchantById(branchId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
    }

    public Merchant getMerchantWithLockOrThrow(UUID merchantId) {
        return merchantRepository.findWithLockById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    public Merchant getMerchantWithLockOrThrow(Branch branch) {
        return getMerchantWithLockOrThrow(branch.getMerchant().getId());
    }

    public void assertMerchantActive(Merchant merchant) {
        if (merchant.getStatus().isActive()) {
            return;
        }

        throw new MerchantNotActiveException(merchant.getId(), merchant.getStatus());
    }

    public void assertBranchEditable(Branch branch) {
        if (branch.getStatus().isEditable()) {
            return;
        }

        throw new BranchNotEditableException(branch.getId(), branch.getStatus());
    }
}
