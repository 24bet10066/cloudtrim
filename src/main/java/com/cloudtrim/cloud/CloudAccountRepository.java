package com.cloudtrim.cloud;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CloudAccountRepository extends JpaRepository<CloudAccount, UUID> {
    @Query("select distinct a.tenant.id from CloudAccount a")
    List<UUID> findDistinctTenantIds();

    List<CloudAccount> findByTenantId(UUID tenantId);
    Optional<CloudAccount> findByIdAndTenantId(UUID id, UUID tenantId);
}
