package com.fudly.merchant.merchant.api.dto;

import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MerchantFilter {

    private MerchantStatus status;
}
