package com.fudly.merchant.branch.api.mapper;

import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

@Mapper(componentModel = "spring")
public interface BranchMapper {

    @Mapping(target = "merchantId", source = "merchant.id")
    BranchResponse toResponse(Branch branch);

    @BeanMapping(ignoreByDefault = true, nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "address", source = "address")
    @Mapping(target = "latitude", source = "latitude")
    @Mapping(target = "longitude", source = "longitude")
    @Mapping(target = "timezone", source = "timezone", defaultExpression = "java(Branch.DEFAULT_TIMEZONE)")
    @Mapping(target = "openingHours", source = "openingHours")
    Branch toEntity(CreateBranchRequest request);

    @BeanMapping(ignoreByDefault = true, nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "address", source = "address")
    @Mapping(target = "latitude", source = "latitude")
    @Mapping(target = "longitude", source = "longitude")
    @Mapping(target = "timezone", source = "timezone")
    @Mapping(target = "openingHours", source = "openingHours")
    void updateEntity(UpdateBranchRequest request, @MappingTarget Branch branch);
}
