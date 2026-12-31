package com.cloudtrim.waste;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;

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

    // A later observation can reopen a reviewed finding. The same observation cannot.
    @Query("""
            select count(f) > 0 from WasteFinding f
            where f.tenant.id = ?1 and f.cloudResource.id = ?2 and f.ruleCode = ?3
              and (f.status = ?4 or f.resolvedAt >= f.cloudResource.lastSeenAt)
            """)
    boolean alreadyReported(UUID tenantId, UUID resourceId, String ruleCode, WasteFinding.Status open);
}
