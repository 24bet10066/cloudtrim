package com.cloudtrim.security;

import com.cloudtrim.auth.JwtService;
import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudResourceRepository;
import com.cloudtrim.common.GlobalExceptionHandler;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.config.SecurityConfig;
import com.cloudtrim.dashboard.DashboardController;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.dashboard.SavingsSnapshotRepository;
import com.cloudtrim.scanner.CloudAccountService;
import com.cloudtrim.scanner.CsvInventoryParser;
import com.cloudtrim.scanner.ScanController;
import com.cloudtrim.ai.AiAdvisorController;
import com.cloudtrim.ai.FinOpsAiAdvisorService;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.tenant.TenantRepository;
import com.cloudtrim.user.User;
import com.cloudtrim.user.UserRole;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {DashboardController.class, ScanController.class, AiAdvisorController.class})
@AutoConfigureMockMvc
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtService.class})
@TestPropertySource(properties = "cloudtrim.jwt.secret=security-test-secret-key-at-least-32-characters")
class SecurityAndTenantIsolationTest {
    private static final UUID TENANT_A = UUID.randomUUID();
    private static final UUID TENANT_B = UUID.randomUUID();

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @MockitoBean private DashboardService dashboardService;
    @MockitoBean private WasteFindingRepository findingRepository;
    @MockitoBean private CloudAccountService cloudAccountService;
    @MockitoBean private CsvInventoryParser csvInventoryParser;
    @MockitoBean private FinOpsAiAdvisorService advisorService;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void dashboardAndAiEndpointsRejectUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/ai/executive-briefing"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void loginAndDemoLandingPageIsPublic() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
    }

    @Test
    void viewerCannotScanOrResolveOrIgnore() throws Exception {
        String viewer = bearer(UserRole.VIEWER, TENANT_A);

        mockMvc.perform(post("/api/scan/demo").header("Authorization", viewer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/findings/{id}/resolve", UUID.randomUUID())
                        .header("Authorization", viewer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/findings/{id}/ignore", UUID.randomUUID())
                        .header("Authorization", viewer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(cloudAccountService, findingRepository);
    }

    @Test
    void adminCanResolveFindingAndResolvedWasteCountsAsRealizedSavings() throws Exception {
        WasteFinding finding = finding(TENANT_A);
        when(findingRepository.findByIdAndTenantId(finding.getId(), TENANT_A))
                .thenReturn(Optional.of(finding));
        when(findingRepository.save(finding)).thenReturn(finding);
        when(findingRepository.findByTenantIdAndStatus(TENANT_A, WasteFinding.Status.RESOLVED))
                .thenAnswer(invocation -> finding.getStatus() == WasteFinding.Status.RESOLVED
                        ? List.of(finding) : List.of());

        mockMvc.perform(post("/api/findings/{id}/resolve", finding.getId())
                        .header("Authorization", bearer(UserRole.ADMIN, TENANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        assertEquals(WasteFinding.Status.RESOLVED, finding.getStatus());
        TenantContext.set(TENANT_A);
        DashboardService dashboard = new DashboardService(mock(CloudResourceRepository.class),
                findingRepository, mock(TenantRepository.class), mock(SavingsSnapshotRepository.class),
                BigDecimal.ONE);
        assertEquals(finding.getMonthlyWasteUsd(), dashboard.summary().get("realizedSavingsUsd"));
        verify(findingRepository).save(finding);
    }

    @Test
    void tenantCannotReadResolveOrRequestGuideForAnotherTenantsFinding() throws Exception {
        WasteFinding tenantBFinding = finding(TENANT_B);
        UUID findingId = tenantBFinding.getId();
        when(findingRepository.findByIdAndTenantId(findingId, TENANT_A)).thenReturn(Optional.empty());
        when(advisorService.remediationGuide(findingId))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Finding not found"));
        String tenantAToken = bearer(UserRole.ADMIN, TENANT_A);

        mockMvc.perform(get("/api/findings/{id}", findingId).header("Authorization", tenantAToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mockMvc.perform(post("/api/findings/{id}/resolve", findingId).header("Authorization", tenantAToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/ai/findings/{id}/remediation-guide", findingId)
                        .header("Authorization", tenantAToken))
                .andExpect(status().isNotFound());

        assertEquals(WasteFinding.Status.OPEN, tenantBFinding.getStatus());
        verify(findingRepository, never()).save(any(WasteFinding.class));
        verify(findingRepository, times(2)).findByIdAndTenantId(findingId, TENANT_A);
    }

    @Test
    void viewerCanAccessTenantDashboardAndAiBriefing() throws Exception {
        when(dashboardService.summary()).thenReturn(java.util.Map.of("realizedSavingsUsd", BigDecimal.ZERO));
        when(advisorService.executiveBriefing()).thenReturn(new com.cloudtrim.ai.AiBriefingResponse(
                "Tenant briefing", List.of(), BigDecimal.ZERO, BigDecimal.ZERO, "No actions", "DETERMINISTIC_FALLBACK"));
        String viewer = bearer(UserRole.VIEWER, TENANT_A);

        mockMvc.perform(get("/api/dashboard").header("Authorization", viewer))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/ai/executive-briefing").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("DETERMINISTIC_FALLBACK"));
    }

    @Test
    void malformedFindingIdReturnsProblemDetails() throws Exception {
        mockMvc.perform(get("/api/findings/not-a-uuid")
                        .header("Authorization", bearer(UserRole.ADMIN, TENANT_A)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(400));
    }

    private String bearer(UserRole role, UUID tenantId) {
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant-" + tenantId);
        User user = new User(UUID.randomUUID(), tenant, "user@example.test", "hash", role);
        return "Bearer " + jwtService.generateToken(user);
    }

    private static WasteFinding finding(UUID tenantId) {
        Tenant tenant = new Tenant(tenantId, "Tenant", "tenant-" + tenantId);
        CloudAccount account = new CloudAccount(UUID.randomUUID(), tenant, "AWS", "account", "Account");
        return new WasteFinding(tenant, account, null, "IDLE_VM", "Idle VM", "Low utilization", "HIGH",
                new BigDecimal("25.00"), "aws ec2 stop-instances --dry-run");
    }
}
