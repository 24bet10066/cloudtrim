package com.cloudtrim.dashboard;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudResource;
import com.cloudtrim.cloud.CloudResourceRepository;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.tenant.TenantRepository;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardServiceTest {
    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void computesSpendWasteRealizedSavingsAndExchangeRate() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.set(tenantId);
        CloudResourceRepository resources = mock(CloudResourceRepository.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(resources.findByTenantId(tenantId)).thenReturn(List.of(
                resource(tenantId, "vm-1", "1000.00"),
                resource(tenantId, "vm-2", "500.00")));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenReturn(List.of(finding(tenantId, "100.00"), finding(tenantId, "50.00")));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.RESOLVED))
                .thenReturn(List.of(resolvedFinding(tenantId, "25.00")));

        DashboardService service = new DashboardService(resources, findings, mock(TenantRepository.class),
                mock(SavingsSnapshotRepository.class), new BigDecimal("83"));
        Map<String, Object> summary = service.summary();

        assertEquals(new BigDecimal("1500.00"), summary.get("totalMonthlyCloudSpendUsd"));
        assertEquals(new BigDecimal("150.00"), summary.get("detectedMonthlyWasteUsd"));
        assertEquals(new BigDecimal("12450.00"), summary.get("detectedMonthlyWasteInr"));
        assertEquals(new BigDecimal("10.00"), summary.get("savingsPercent"));
        assertEquals(new BigDecimal("25.00"), summary.get("realizedSavingsUsd"));
        assertEquals(new BigDecimal("2075.00"), summary.get("realizedSavingsInr"));
    }

    @Test
    void zeroSpendProducesZeroSavingsPercent() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.set(tenantId);
        CloudResourceRepository resources = mock(CloudResourceRepository.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(resources.findByTenantId(tenantId)).thenReturn(List.of());
        when(findings.findByTenantIdAndStatus(eq(tenantId), any())).thenReturn(List.of());

        DashboardService service = new DashboardService(resources, findings, mock(TenantRepository.class),
                mock(SavingsSnapshotRepository.class), BigDecimal.ONE);

        assertEquals(BigDecimal.ZERO, service.summary().get("savingsPercent"));
    }

    @Test
    void csvExportEscapesQuotesAndCommas() throws Exception {
        UUID tenantId = UUID.randomUUID();
        TenantContext.set(tenantId);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(findings.findByTenantId(tenantId)).thenReturn(List.of(
                finding(tenantId, "10.00", "Disk, \"orphaned\"")));
        DashboardController controller = new DashboardController(mock(DashboardService.class), findings,
                new BigDecimal("83"));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        String csv = mockMvc.perform(get("/api/export/findings.csv"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(csv.contains("\"Disk, \"\"orphaned\"\"\""));
        assertTrue(csv.startsWith("finding_id,rule_code,title,status,severity,monthly_waste_usd"));
    }

    private static CloudResource resource(UUID tenantId, String id, String cost) {
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant");
        CloudAccount account = new CloudAccount(UUID.randomUUID(), tenant, "AWS", "account", "Account");
        return new CloudResource(UUID.randomUUID(), tenant, account, id, "VM", id, "us-east-1",
                "prod", "RUNNING", new BigDecimal(cost), Map.of());
    }

    private static WasteFinding finding(UUID tenantId, String monthlyWaste) {
        return finding(tenantId, monthlyWaste, "Sample finding");
    }

    private static WasteFinding finding(UUID tenantId, String monthlyWaste, String title) {
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant");
        CloudAccount account = new CloudAccount(UUID.randomUUID(), tenant, "AWS", "account", "Account");
        WasteFinding finding = new WasteFinding(tenant, account, null, "TEST_RULE", title,
                "description", "LOW", new BigDecimal(monthlyWaste), "aws cli --dry-run");
        return finding;
    }

    private static WasteFinding resolvedFinding(UUID tenantId, String monthlyWaste) {
        WasteFinding finding = finding(tenantId, monthlyWaste);
        finding.resolve(WasteFinding.Status.RESOLVED);
        return finding;
    }
}
