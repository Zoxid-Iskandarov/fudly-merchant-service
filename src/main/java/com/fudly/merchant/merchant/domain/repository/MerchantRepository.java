package com.fudly.merchant.merchant.domain.repository;

import com.fudly.merchant.merchant.domain.model.Merchant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface MerchantRepository extends JpaRepository<Merchant, UUID>, JpaSpecificationExecutor<Merchant> {

    List<Merchant> findAllByOwnerIdOrderByCreatedAtDesc(UUID ownerId);
}
