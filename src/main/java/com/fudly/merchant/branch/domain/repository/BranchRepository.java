package com.fudly.merchant.branch.domain.repository;

import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BranchRepository extends JpaRepository<Branch, UUID>, JpaSpecificationExecutor<Branch> {

    @EntityGraph(attributePaths = "merchant")
    Optional<Branch> findWithMerchantById(UUID branchId);

    @Query("""
            select branch.merchant.id
            from Branch branch
            where branch.id = :branchId
            """)
    Optional<UUID> findMerchantIdById(@Param("branchId") UUID branchId);

    List<Branch> findAllByMerchantIdAndStatusIn(UUID merchantId, Collection<BranchStatus> statuses);

    @Query("""
            select branch
            from BranchStaff branchStaff
            join branchStaff.branch branch
            where branchStaff.userId = :userId
            order by branch.createdAt
            """)
    List<Branch> findAllByStaffUserId(@Param("userId") UUID userId);
}
