package com.fudly.merchant.branch.domain.repository.specification;

import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.Branch_;
import com.fudly.merchant.merchant.domain.model.Merchant_;
import lombok.experimental.UtilityClass;
import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

@UtilityClass
public final class BranchSpecifications {

    public static Specification<Branch> belongsToMerchant(UUID merchantId) {
        return (root, query, criteriaBuilder) ->
                criteriaBuilder.equal(root.get(Branch_.merchant).get(Merchant_.id), merchantId);
    }

    public static Specification<Branch> excludesStatus(BranchStatus status) {
        return (root, query, criteriaBuilder) ->
                criteriaBuilder.notEqual(root.get(Branch_.status), status);
    }
}
