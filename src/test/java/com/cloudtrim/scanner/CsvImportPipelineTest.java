package com.cloudtrim.scanner;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudAccountRepository;
import com.cloudtrim.cloud.CloudResource;
import com.cloudtrim.cloud.CloudResourceRepository;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.dashboard.SavingsSnapshot;
import com.cloudtrim.dashboard.SavingsSnapshotRepository;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.tenant.TenantRepository;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import com.cloudtrim.waste.WasteRule;
import com.cloudtrim.waste.WasteRuleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CsvImportPipelineTest {
    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void csvImportRunsRulesAndPersistsCurrentSavingsSnapshot() {
        UUID tenantId = UUID.randomUUID();
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant-" + tenantId);
        TenantRepository tenants = mock(TenantRepository.class);
        CloudAccountRepository accounts = mock(CloudAccountRepository.class);
        CloudResourceRepository resources = mock(CloudResourceRepository.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        SavingsSnapshotRepository snapshots = mock(SavingsSnapshotRepository.class);
        AtomicReference<CloudAccount> savedAccount = new AtomicReference<>();
        List<CloudResource> savedResources = new ArrayList<>();
        List<WasteFinding> savedFindings = new ArrayList<>();
        AtomicReference<SavingsSnapshot> savedSnapshot = new AtomicReference<>();

        when(tenants.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(tenants.findForUpdateById(tenantId)).thenReturn(Optional.of(tenant));
        when(accounts.findByTenantId(tenantId)).thenReturn(List.of());
        when(accounts.save(any(CloudAccount.class))).thenAnswer(invocation -> {
            CloudAccount account = invocation.getArgument(0);
            savedAccount.set(account);
            return account;
        });
        when(accounts.findByIdAndTenantId(any(UUID.class), any(UUID.class)))
                .thenAnswer(invocation -> Optional.of(savedAccount.get()));
        when(resources.findByTenantIdAndCloudAccountIdAndProviderResourceId(any(), any(), any()))
                .thenReturn(Optional.empty());
        when(resources.save(any(CloudResource.class))).thenAnswer(invocation -> {
            CloudResource resource = invocation.getArgument(0);
            savedResources.add(resource);
            return resource;
        });
        when(resources.findByTenantId(tenantId)).thenAnswer(invocation -> List.copyOf(savedResources));
        when(findings.existsByTenantIdAndCloudResourceIdAndRuleCodeAndStatus(
                any(), any(), any(), any())).thenReturn(false);
        when(findings.save(any(WasteFinding.class))).thenAnswer(invocation -> {
            WasteFinding finding = invocation.getArgument(0);
            savedFindings.add(finding);
            return finding;
        });
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenAnswer(invocation -> List.copyOf(savedFindings));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.RESOLVED))
                .thenReturn(List.of());
        when(snapshots.findByTenantIdAndSnapshotDate(any(), any(LocalDate.class)))
                .thenReturn(Optional.empty());
        when(snapshots.save(any(SavingsSnapshot.class))).thenAnswer(invocation -> {
            SavingsSnapshot snapshot = invocation.getArgument(0);
            savedSnapshot.set(snapshot);
            return snapshot;
        });

        WasteRule idleVmRule = new WasteRule() {
            @Override
            public String code() {
                return "IDLE_VM";
            }

            @Override
            public Optional<com.cloudtrim.waste.WasteFindingCandidate> evaluate(
                    CloudAccount ignored, CloudResource resource) {
                if (!"VM".equals(resource.getResourceType())
                        || !Double.valueOf(2.0).equals(resource.getMetadata().get("averageCpuPercent"))) {
                    return Optional.empty();
                }
                return Optional.of(new com.cloudtrim.waste.WasteFindingCandidate(
                        "Idle VM", "Low utilization", "HIGH", resource.getMonthlyCostUsd(),
                        "aws ec2 stop-instances --dry-run"));
            }
        };
        WasteRuleService wasteRuleService = new WasteRuleService(
                resources, findings, accounts, tenants, List.of(idleVmRule));
        DashboardService dashboardService = new DashboardService(
                resources, findings, tenants, snapshots, BigDecimal.ONE);
        CloudAccountService service = new CloudAccountService(
                accounts, resources, tenants, mock(DemoCloudScanner.class), wasteRuleService, dashboardService);
        TenantContext.set(tenantId);

        CsvImportResult result = service.importCsv("AWS", List.of(new ScannedResource(
                "i-idle", "VM", "idle-worker", "us-east-1", "dev", "RUNNING",
                new BigDecimal("120.00"), Map.of("averageCpuPercent", 2.0, "runningDays", 12))));

        assertEquals(1, result.resourcesImported());
        assertEquals(1, result.findingsAdded());
        assertTrue(result.savingsSnapshotCaptured());
        assertEquals(1, savedFindings.size());
        assertEquals(new BigDecimal("120.00"), savedSnapshot.get().getTotalMonthlySpendUsd());
        assertEquals(new BigDecimal("120.00"), savedSnapshot.get().getDetectedMonthlyWasteUsd());
        assertEquals("csv-import", savedAccount.get().getExternalAccountId());
    }
}
