package com.fudly.merchant.shared.outbox;

import com.fudly.common.merchant.BranchStatus;
import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.merchant.branch.domain.model.Branch;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface BranchEventMapper {

    @Mapping(target = "branchId", source = "id")
    @Mapping(target = "merchantId", source = "merchant.id")
    @Mapping(target = "openingHours", defaultExpression = "java(java.util.List.of())")
    BranchUpsertedEvent toEvent(Branch branch);

    BranchStatus toContractStatus(com.fudly.merchant.branch.domain.model.BranchStatus status);
}
