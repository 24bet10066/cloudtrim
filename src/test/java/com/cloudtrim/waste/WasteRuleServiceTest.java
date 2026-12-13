package com.cloudtrim.waste;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudAccountRepository;
import com.cloudtrim.cloud.CloudResource;
import com.cloudtrim.cloud.CloudResourceRepository;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.tenant.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WasteRuleServiceTest {
    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void repeatScansDoNotDuplicateOpenFindingsAndResolvedFindingCanReopen() {
        UUID tenantId = UUID.randomUUID();
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant");
        CloudAccount account = new CloudAccount(UUID.randomUUID(), tenant, "AWS", "account", "Account");
        CloudResource resource = new CloudResource(UUID.randomUUID(), tenant, account, "i-123", "VM",
                "idle-vm", "us-east-1", "dev", "RUNNING", BigDecimal.TEN, Map.of());
        CloudResourceRepository resources = mock(CloudResourceRepository.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        CloudAccountRepository accounts = mock(CloudAccountRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        AtomicBoolean openFindingExists = new AtomicBoolean(false);
        when(resources.findByTenantId(tenantId)).thenReturn(List.of(resource));
        when(tenants.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(accounts.findByIdAndTenantId(account.getId(), tenantId)).thenReturn(Optional.of(account));
        when(findings.existsByTenantIdAndCloudResourceIdAndRuleCodeAndStatus(
                tenantId, resource.getId(), "TEST_RULE", WasteFinding.Status.OPEN))
                .thenAnswer(invocation -> openFindingExists.get());
        when(findings.save(any(WasteFinding.class))).thenAnswer(invocation -> {
            openFindingExists.set(true);
            return invocation.getArgument(0);
        });
        WasteRule rule = new WasteRule() {
            @Override
            public String code() {
                return "TEST_RULE";
            }

            @Override
            public Optional<WasteFindingCandidate> evaluate(CloudAccount ignored, CloudResource value) {
                return Optional.of(new WasteFindingCandidate("Waste", "Test finding", "LOW",
                        BigDecimal.TEN, "aws example remediation --dry-run"));
            }
        };
        WasteRuleService service = new WasteRuleService(resources, findings, accounts, tenants, List.of(rule));
        TenantContext.set(tenantId);

        assertEquals(1, service.runRules());
        assertEquals(0, service.runRules());
        openFindingExists.set(false);
        assertEquals(1, service.runRules());
        verify(findings, times(2)).save(any(WasteFinding.class));
    }

    @Test
    void scanAddsNoFindingWhenRulesDoNotMatch() {
        UUID tenantId = UUID.randomUUID();
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant");
        CloudResourceRepository resources = mock(CloudResourceRepository.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        when(resources.findByTenantId(tenantId)).thenReturn(List.of());
        when(tenants.findById(tenantId)).thenReturn(Optional.of(tenant));
        WasteRuleService service = new WasteRuleService(resources, findings, mock(CloudAccountRepository.class),
                tenants, List.of());
        TenantContext.set(tenantId);

        assertEquals(0, service.runRules());
        verify(findings, never()).save(any(WasteFinding.class));
    }
}
