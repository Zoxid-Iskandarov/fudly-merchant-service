package com.fudly.merchant.branch.api.mapper;

import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface BranchStaffMapper {

    @Mapping(target = "branchId", source = "branch.id")
    BranchStaffResponse toResponse(BranchStaff branchStaff);
}
