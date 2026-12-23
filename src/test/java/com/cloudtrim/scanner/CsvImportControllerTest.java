package com.cloudtrim.scanner;

import com.cloudtrim.auth.JwtService;
import com.cloudtrim.common.GlobalExceptionHandler;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.config.SecurityConfig;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.user.User;
import com.cloudtrim.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ScanController.class)
@AutoConfigureMockMvc
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtService.class, CsvInventoryParser.class})
@TestPropertySource(properties = "cloudtrim.jwt.secret=security-test-secret-key-at-least-32-characters")
class CsvImportControllerTest {
    private static final UUID TENANT_ID = UUID.randomUUID();
    private static final String VALID_CSV = """
            provider,resource_type,external_id,name,region,environment,status,monthly_cost_usd,average_cpu_percent,running_days
            AWS,VM,i-123,idle-worker,us-east-1,dev,RUNNING,120.00,2.5,12
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @MockitoBean private CloudAccountService accountService;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void adminCanImportCsvAndReceivesRuleAndSnapshotResults() throws Exception {
        when(accountService.importCsv(eq("AWS"), anyList()))
                .thenReturn(new CsvImportResult(1, 1, true));

        mockMvc.perform(multipart("/api/scans/import-csv")
                        .file(csvFile(VALID_CSV))
                        .header("Authorization", bearer(UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.resourcesImported").value(1))
                .andExpect(jsonPath("$.findingsAdded").value(1))
                .andExpect(jsonPath("$.savingsSnapshotCaptured").value(true));

        verify(accountService).importCsv(eq("AWS"), org.mockito.ArgumentMatchers.argThat(resources ->
                resources.size() == 1
                        && resources.getFirst().providerResourceId().equals("i-123")
                        && resources.getFirst().metadata().get("averageCpuPercent").equals(2.5)));
    }

    @Test
    void malformedCsvReturnsRfc7807Problem() throws Exception {
        mockMvc.perform(multipart("/api/scans/import-csv")
                        .file(csvFile("provider,resource_type\nAWS,VM\n"))
                        .header("Authorization", bearer(UserRole.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(accountService);
    }

    @Test
    void viewerCannotImportCsv() throws Exception {
        mockMvc.perform(multipart("/api/scans/import-csv")
                        .file(csvFile(VALID_CSV))
                        .header("Authorization", bearer(UserRole.VIEWER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(accountService);
    }

    private MockMultipartFile csvFile(String content) {
        return new MockMultipartFile("file", "inventory.csv", "text/csv",
                content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String bearer(UserRole role) {
        Tenant tenant = new Tenant(TENANT_ID, "Tenant", "tenant-" + TENANT_ID);
        User user = new User(UUID.randomUUID(), tenant, "user@example.test", "hash", role);
        return "Bearer " + jwtService.generateToken(user);
    }
}
