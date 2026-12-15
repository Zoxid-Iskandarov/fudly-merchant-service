package com.fudly.merchant.merchant.application;

import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class MerchantAccessService {

    public void assertOwner(Merchant merchant, UUID ownerId) {
        if (!Objects.equals(merchant.getOwnerId(), ownerId)) {
            throw new MerchantAccessDeniedException(merchant.getId());
        }
    }
}
