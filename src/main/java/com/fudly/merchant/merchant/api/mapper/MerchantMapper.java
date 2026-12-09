package com.fudly.merchant.merchant.api.mapper;

import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface MerchantMapper {

    MerchantResponse toResponse(Merchant merchant);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "name", source = "name")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "phone", source = "phone")
    @Mapping(target = "email", source = "email")
    Merchant toEntity(CreateMerchantRequest request);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "name", source = "name")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "phone", source = "phone")
    @Mapping(target = "email", source = "email")
    void updateEntity(UpdateMerchantRequest request, @MappingTarget Merchant merchant);
}
