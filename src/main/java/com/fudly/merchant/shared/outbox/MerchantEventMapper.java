package com.fudly.merchant.shared.outbox;

import com.fudly.common.merchant.MerchantStatus;
import com.fudly.common.merchant.MerchantUpsertedEvent;
import com.fudly.merchant.merchant.domain.model.Merchant;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ValueMapping;

@Mapper(componentModel = "spring")
public interface MerchantEventMapper {

    @Mapping(target = "merchantId", source = "id")
    MerchantUpsertedEvent toEvent(Merchant merchant);

    @ValueMapping(source = "PENDING_VERIFICATION", target = MappingConstants.THROW_EXCEPTION)
    @ValueMapping(source = "REJECTED", target = MappingConstants.THROW_EXCEPTION)
    MerchantStatus toContractStatus(com.fudly.merchant.merchant.domain.model.MerchantStatus status);
}
