package com.fudly.merchant.merchant.domain.repository.specification;

import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.model.Merchant_;
import lombok.experimental.UtilityClass;
import org.springframework.data.jpa.domain.Specification;

@UtilityClass
public final class MerchantSpecifications {

    public static Specification<Merchant> hasStatus(MerchantStatus status) {
        return (root, query, criteriaBuilder) -> status == null
                ? null
                : criteriaBuilder.equal(root.get(Merchant_.status), status);
    }
}
