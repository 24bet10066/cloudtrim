package com.cloudtrim.waste;

import com.cloudtrim.cloud.CloudAccountRepository;
import com.cloudtrim.common.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@EnableScheduling
public class ScheduledWasteScan {
    private static final Logger log = LoggerFactory.getLogger(ScheduledWasteScan.class);
    private final CloudAccountRepository accountRepository;
    private final WasteRuleService wasteRuleService;

    public ScheduledWasteScan(CloudAccountRepository accountRepository, WasteRuleService wasteRuleService) {
        this.accountRepository = accountRepository;
        this.wasteRuleService = wasteRuleService;
    }

    @Scheduled(cron = "${cloudtrim.schedule.daily-cron:0 0 2 * * *}",
            zone = "${cloudtrim.schedule.zone:UTC}")
    public void runDaily() {
        long started = System.nanoTime();
        var tenants = accountRepository.findDistinctTenantIds();
        int failures = 0;
        int added = 0;
        for (UUID tenantId : tenants) {
            TenantContext.set(tenantId);
            try {
                added += wasteRuleService.runRules();
            } catch (RuntimeException failure) {
                // Each tenant has a separate transaction. Do not log imported data.
                failures++;
                log.error("Daily waste scan failed tenant={} cause={}", tenantId,
                        failure.getClass().getSimpleName());
            } finally {
                TenantContext.clear();
            }
        }
        log.info("Daily waste scan tenants={} failed={} added={} durationMs={}",
                tenants.size(), failures, added, (System.nanoTime() - started) / 1_000_000);
    }
}
