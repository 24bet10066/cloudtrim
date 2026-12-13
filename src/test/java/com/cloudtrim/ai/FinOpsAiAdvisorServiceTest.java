package com.cloudtrim.ai;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FinOpsAiAdvisorServiceTest {
    private final UUID tenantId = UUID.randomUUID();

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void missingApiKeyUsesDeterministicTenantScopedBriefing() {
        TenantContext.set(tenantId);
        DashboardService dashboard = mock(DashboardService.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(dashboard.summary()).thenReturn(Map.of("detectedMonthlyWasteUsd", new BigDecimal("12.50")));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenReturn(List.of(finding()));
        ObjectProvider<ChatClient.Builder> builders = mock();

        AiBriefingResponse response = new FinOpsAiAdvisorService(builders, mock(FinOpsToolSet.class),
                dashboard, findings, "").executiveBriefing();

        assertEquals("DETERMINISTIC_FALLBACK", response.mode());
        assertEquals(new BigDecimal("12.50"), response.estimatedMonthlyRecoveryUsd());
        assertEquals(new BigDecimal("150.00"), response.estimatedAnnualRecoveryUsd());
        assertTrue(response.priorityActions().getFirst().contains("High value"));
        verify(findings).findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN);
        verifyNoInteractions(builders);
    }

    @Test
    void configuredSpringAiUsesStructuredOutputAndJavaOwnedAmounts() {
        TenantContext.set(tenantId);
        DashboardService dashboard = mock(DashboardService.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(dashboard.summary()).thenReturn(Map.of("detectedMonthlyWasteUsd", new BigDecimal("12.50")));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenReturn(List.of(finding()));
        ObjectProvider<ChatClient.Builder> builders = mock();

        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient client = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec responseSpec = mock(ChatClient.CallResponseSpec.class);
        AiBriefingResponse generated = new AiBriefingResponse("AI summary", List.of("AI action"),
                new BigDecimal("99999"), new BigDecimal("999999"), "AI plan", "UNKNOWN");
        when(builders.getIfAvailable()).thenReturn(builder);
        when(builder.build()).thenReturn(client);
        when(client.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.tools(any(Object[].class))).thenReturn(request);
        when(request.call()).thenReturn(responseSpec);
        when(responseSpec.entity(AiBriefingResponse.class)).thenReturn(generated);
        FinOpsToolSet toolSet = mock(FinOpsToolSet.class);

        AiBriefingResponse result = new FinOpsAiAdvisorService(builders, toolSet, dashboard, findings,
                "configured-key").executiveBriefing();

        assertEquals("SPRING_AI", result.mode());
        assertEquals("AI summary", result.executiveSummary());
        assertEquals(new BigDecimal("12.50"), result.estimatedMonthlyRecoveryUsd());
        assertEquals(new BigDecimal("150.00"), result.estimatedAnnualRecoveryUsd());
        verify(request).tools(toolSet);
    }

    @Test
    void providerFailureFallsBackWithoutLosingAuthoritativeTotals() {
        TenantContext.set(tenantId);
        DashboardService dashboard = mock(DashboardService.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(dashboard.summary()).thenReturn(Map.of("detectedMonthlyWasteUsd", new BigDecimal("12.50")));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenReturn(List.of(finding()));
        ObjectProvider<ChatClient.Builder> builders = mock();
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builders.getIfAvailable()).thenReturn(builder);
        when(builder.build()).thenThrow(new IllegalStateException("provider offline"));

        AiBriefingResponse result = new FinOpsAiAdvisorService(builders, mock(FinOpsToolSet.class),
                dashboard, findings, "configured-key").executiveBriefing();

        assertEquals("DETERMINISTIC_FALLBACK", result.mode());
        assertEquals(new BigDecimal("12.50"), result.estimatedMonthlyRecoveryUsd());
    }

    @Test
    void toolSetRequiresAuthenticatedTenantContext() {
        DashboardService dashboard = mock(DashboardService.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        FinOpsToolSet toolSet = new FinOpsToolSet(dashboard, findings);

        assertThrows(IllegalStateException.class, toolSet::getTopOpenWasteFindings);
        verifyNoInteractions(findings);
    }

    @Test
    void toolSetQueriesOnlyTheActiveTenantsData() {
        TenantContext.set(tenantId);
        DashboardService dashboard = mock(DashboardService.class);
        WasteFindingRepository findings = mock(WasteFindingRepository.class);
        when(dashboard.summary()).thenReturn(Map.of("totalMonthlyCloudSpendUsd", BigDecimal.TEN));
        when(findings.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN))
                .thenReturn(List.of(finding()));
        FinOpsToolSet toolSet = new FinOpsToolSet(dashboard, findings);

        assertEquals(BigDecimal.TEN, toolSet.getTenantSpendSummary().get("totalMonthlyCloudSpendUsd"));
        assertEquals("IDLE_VM", toolSet.getTopOpenWasteFindings().getFirst().get("ruleCode"));
        verify(findings).findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN);
        verify(dashboard).summary();
    }

    private WasteFinding finding() {
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant-" + tenantId);
        CloudAccount account = new CloudAccount(UUID.randomUUID(), tenant, "AWS", "account", "Account");
        return new WasteFinding(tenant, account, null, "IDLE_VM", "High value",
                "Idle resource", "HIGH", new BigDecimal("12.50"), "aws ec2 stop-instances --dry-run");
    }
}
