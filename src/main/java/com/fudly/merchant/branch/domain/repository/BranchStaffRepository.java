package com.fudly.merchant.branch.domain.repository;

import com.fudly.merchant.branch.domain.model.BranchStaff;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BranchStaffRepository extends JpaRepository<BranchStaff, UUID> {

    boolean existsByBranchIdAndUserId(UUID branchId, UUID userId);

    boolean existsByBranchMerchantIdAndUserId(UUID merchantId, UUID userId);

    Optional<BranchStaff> findByBranchIdAndUserId(UUID branchId, UUID userId);

    List<BranchStaff> findAllByBranchIdOrderByCreatedAtAsc(UUID branchId);
}
