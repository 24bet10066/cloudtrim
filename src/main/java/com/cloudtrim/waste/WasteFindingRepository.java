package com.cloudtrim.waste;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WasteFindingRepository extends JpaRepository<WasteFinding, UUID> {
    @EntityGraph(attributePaths = "cloudResource")
    List<WasteFinding> findByTenantId(UUID tenantId);
    @EntityGraph(attributePaths = "cloudResource")
    List<WasteFinding> findByTenantIdAndStatus(UUID tenantId, WasteFinding.Status status);
    @EntityGraph(attributePaths = "cloudResource")
    Optional<WasteFinding> findByIdAndTenantId(UUID id, UUID tenantId);
    boolean existsByTenantIdAndCloudResourceIdAndRuleCodeAndStatus(
            UUID tenantId, UUID resourceId, String ruleCode, WasteFinding.Status status);
}
