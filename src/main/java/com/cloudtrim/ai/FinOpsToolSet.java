package com.cloudtrim.ai;

import com.cloudtrim.common.TenantContext;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Component
public class FinOpsToolSet {
    private final DashboardService dashboardService;
    private final WasteFindingRepository findingRepository;

    public FinOpsToolSet(DashboardService dashboardService, WasteFindingRepository findingRepository) {
        this.dashboardService = dashboardService;
        this.findingRepository = findingRepository;
    }

    @Tool(description = "Read the authenticated tenant's current cloud spend and savings KPIs.")
    public Map<String, Object> getTenantSpendSummary() {
        TenantContext.getRequired();
        return dashboardService.summary();
    }

    @Tool(description = "Read the authenticated tenant's highest-value open waste findings.")
    public List<Map<String, Object>> getTopOpenWasteFindings() {
        var tenantId = TenantContext.getRequired();
        return findingRepository.findByTenantIdAndStatus(tenantId, WasteFinding.Status.OPEN).stream()
                .sorted(Comparator.comparing(WasteFinding::getMonthlyWasteUsd).reversed())
                .limit(10)
                .map(finding -> Map.<String, Object>of(
                        "ruleCode", finding.getRuleCode(),
                        "title", finding.getTitle(),
                        "severity", finding.getSeverity(),
                        "monthlyWasteUsd", finding.getMonthlyWasteUsd(),
                        "remediationCommand", finding.getRemediationCommand() == null
                                ? "" : finding.getRemediationCommand()))
                .toList();
    }
}
