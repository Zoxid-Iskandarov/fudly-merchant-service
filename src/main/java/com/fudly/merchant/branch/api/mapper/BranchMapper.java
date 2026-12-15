package com.fudly.merchant.branch.api.mapper;

import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import org.mapstruct.BeanMapping;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

import java.time.Instant;

@Mapper(componentModel = "spring")
public interface BranchMapper {

    @Mapping(target = "merchantId", source = "merchant.id")
    @Mapping(target = "openNow", expression = "java(branch.openAt(now))")
    BranchResponse toResponse(Branch branch, @Context Instant now);

    @BeanMapping(ignoreByDefault = true, nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "address", source = "address")
    @Mapping(target = "latitude", source = "latitude")
    @Mapping(target = "longitude", source = "longitude")
    @Mapping(target = "timezone", source = "timezone", defaultExpression = "java(Branch.DEFAULT_TIMEZONE)")
    @Mapping(target = "open24x7", source = "open24x7")
    @Mapping(target = "openingHours", source = "openingHours")
    Branch toEntity(CreateBranchRequest request);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "address", source = "address")
    @Mapping(target = "latitude", source = "latitude")
    @Mapping(target = "longitude", source = "longitude")
    @Mapping(target = "timezone", source = "timezone")
    @Mapping(target = "open24x7", source = "open24x7")
    @Mapping(target = "openingHours", source = "openingHours")
    void updateEntity(UpdateBranchRequest request, @MappingTarget Branch branch);
}
