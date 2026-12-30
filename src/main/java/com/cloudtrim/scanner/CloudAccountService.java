package com.cloudtrim.scanner;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudAccountRepository;
import com.cloudtrim.cloud.CloudResource;
import com.cloudtrim.cloud.CloudResourceRepository;
import com.cloudtrim.common.TenantContext;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.tenant.TenantRepository;
import com.cloudtrim.waste.WasteRuleService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class CloudAccountService {
    private final CloudAccountRepository accountRepository;
    private final CloudResourceRepository resourceRepository;
    private final TenantRepository tenantRepository;
    private final DemoCloudScanner demoScanner;
    private final WasteRuleService wasteRuleService;
    private final DashboardService dashboardService;

    public CloudAccountService(CloudAccountRepository accountRepository,
                               CloudResourceRepository resourceRepository,
                               TenantRepository tenantRepository, DemoCloudScanner demoScanner,
                               WasteRuleService wasteRuleService, DashboardService dashboardService) {
        this.accountRepository = accountRepository;
        this.resourceRepository = resourceRepository;
        this.tenantRepository = tenantRepository;
        this.demoScanner = demoScanner;
        this.wasteRuleService = wasteRuleService;
        this.dashboardService = dashboardService;
    }

    @Transactional
    public int runDemoScan() {
        UUID tenantId = TenantContext.getRequired();
        // Serialize the first import and first sample scan for this workspace.
        var tenant = tenantRepository.findForUpdateById(tenantId).orElseThrow();
        var accounts = accountRepository.findByTenantId(tenantId);
        if (accounts.stream().anyMatch(a -> !"DEMO".equals(a.getProvider()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This workspace has its own inventory. Open the demo in a separate workspace.");
        }
        CloudAccount account = accounts.stream().findFirst()
                .orElseGet(() -> accountRepository.save(
                        new CloudAccount(UUID.randomUUID(), tenant, "DEMO", "demo-account", "Live Demo Account")));
        int count = persistResources(tenantId, tenant, account, demoScanner.scan());
        account.markScanned();
        accountRepository.save(account);
        wasteRuleService.runRules();
        return count;
    }

    @Transactional
    public CsvImportResult importCsv(String provider, List<ScannedResource> resources) {
        UUID tenantId = TenantContext.getRequired();
        var tenant = tenantRepository.findForUpdateById(tenantId).orElseThrow();
        var accounts = accountRepository.findByTenantId(tenantId);
        if (accounts.stream().anyMatch(a -> "DEMO".equals(a.getProvider()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This workspace contains samples. Create a separate workspace to import your inventory.");
        }
        CloudAccount account = accounts.stream()
                .filter(existing -> provider.equals(existing.getProvider()))
                .filter(existing -> "csv-import".equals(existing.getExternalAccountId()))
                .findFirst()
                .orElseGet(() -> accountRepository.save(new CloudAccount(UUID.randomUUID(), tenant,
                        provider, "csv-import", provider + " CSV import")));
        int count = persistResources(tenantId, tenant, account, resources);
        account.markScanned();
        accountRepository.save(account);
        int findingsAdded = wasteRuleService.runRules();
        dashboardService.captureSnapshot();
        return new CsvImportResult(count, findingsAdded, true);
    }

    private int persistResources(UUID tenantId, Tenant tenant, CloudAccount account,
                                 List<ScannedResource> resources) {
        for (ScannedResource scanned : resources) {
            CloudResource resource = resourceRepository
                    .findByTenantIdAndCloudAccountIdAndProviderResourceId(
                            tenantId, account.getId(), scanned.providerResourceId())
                    .orElseGet(() -> new CloudResource(UUID.randomUUID(), tenant, account,
                            scanned.providerResourceId(), scanned.resourceType(), scanned.name(),
                            scanned.region(), scanned.environment(), scanned.status(),
                            scanned.monthlyCostUsd(), scanned.metadata()));
            resource.refresh(scanned.resourceType(), scanned.name(), scanned.region(),
                    scanned.environment(), scanned.status(), scanned.monthlyCostUsd(),
                    scanned.metadata());
            resourceRepository.save(resource);
        }
        return resources.size();
    }
}
