package com.cloudtrim.ai;

import com.cloudtrim.common.TenantContext;
import com.cloudtrim.dashboard.DashboardService;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class FinOpsAiAdvisorService {
    private static final Logger log = LoggerFactory.getLogger(FinOpsAiAdvisorService.class);

    private final ObjectProvider<ChatClient.Builder> chatClientBuilders;
    private final FinOpsToolSet finOpsToolSet;
    private final DashboardService dashboardService;
    private final WasteFindingRepository findingRepository;
    private final String apiKey;

    public FinOpsAiAdvisorService(ObjectProvider<ChatClient.Builder> chatClientBuilders,
                                  FinOpsToolSet finOpsToolSet,
                                  DashboardService dashboardService,
                                  WasteFindingRepository findingRepository,
                                  @Value("${spring.ai.openai.api-key:}") String apiKey) {
        this.chatClientBuilders = chatClientBuilders;
        this.finOpsToolSet = finOpsToolSet;
        this.dashboardService = dashboardService;
        this.findingRepository = findingRepository;
        this.apiKey = apiKey;
    }

    public AiBriefingResponse executiveBriefing() {
        TenantContext.getRequired();
        Map<String, Object> summary = dashboardService.summary();
        List<WasteFinding> openFindings = findingRepository.findByTenantIdAndStatus(
                TenantContext.getRequired(), WasteFinding.Status.OPEN);
        BigDecimal monthly = amount(summary, "detectedMonthlyWasteUsd");
        BigDecimal annual = monthly.multiply(BigDecimal.valueOf(12));
        String prompt = "Prepare a concise executive FinOps briefing using the tenant-scoped tools. "
                + "Prioritize actions by verified monthly recovery and include risks and validation steps. "
                + "Do not invent savings values; Java will provide the authoritative financial totals.";
        return advise(prompt, () -> deterministicBriefing(openFindings, monthly, annual));
    }

    public AiBriefingResponse remediationGuide(UUID findingId) {
        UUID tenantId = TenantContext.getRequired();
        WasteFinding finding = findingRepository.findByIdAndTenantId(findingId, tenantId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Finding not found"));
        BigDecimal monthly = finding.getMonthlyWasteUsd();
        BigDecimal annual = monthly.multiply(BigDecimal.valueOf(12));
        String plan = remediationPlan(finding);
        String prompt = "Create a step-by-step cloud remediation and risk-check guide for this tenant finding. "
                + "Never execute actions. Verify backups, dependencies, owner approval, and rollback before any "
                + "change. Finding: " + finding.getTitle() + ". Description: " + finding.getDescription()
                + ". Suggested CLI command: " + finding.getRemediationCommand();
        return advise(prompt, () -> new AiBriefingResponse(
                "Remediation guide for " + finding.getTitle(),
                List.of("Confirm the resource owner and maintenance window.",
                        "Review dependencies, monitoring, and a tested recovery path."),
                monthly, annual, plan, "DETERMINISTIC_FALLBACK"));
    }

    private AiBriefingResponse advise(String prompt,
                                      java.util.function.Supplier<AiBriefingResponse> fallback) {
        if (apiKey == null || apiKey.isBlank()) {
            return fallback.get();
        }
        ChatClient.Builder builder = chatClientBuilders.getIfAvailable();
        if (builder == null) {
            log.warn("Spring AI is configured with an API key but no ChatClient.Builder is available; using deterministic briefing");
            return fallback.get();
        }
        try {
            AiBriefingResponse generated = builder.build().prompt()
                    .system("You are a cautious FinOps advisor. Use read-only tenant tools. "
                            + "Never alter or calculate financial values.")
                    .user(prompt)
                    .tools(finOpsToolSet)
                    .call()
                    .entity(AiBriefingResponse.class);
            if (generated == null) {
                log.warn("Spring AI returned no structured briefing; using deterministic briefing");
                return fallback.get();
            }
            AiBriefingResponse authoritative = fallback.get();
            return new AiBriefingResponse(
                    generated.executiveSummary() == null
                            ? authoritative.executiveSummary() : generated.executiveSummary(),
                    generated.priorityActions() == null
                            ? authoritative.priorityActions() : generated.priorityActions(),
                    authoritative.estimatedMonthlyRecoveryUsd(),
                    authoritative.estimatedAnnualRecoveryUsd(),
                    generated.remediationPlan() == null
                            ? authoritative.remediationPlan() : generated.remediationPlan(),
                    "SPRING_AI");
        } catch (RuntimeException exception) {
            log.warn("Spring AI briefing unavailable; using deterministic briefing: {}", exception.getMessage());
            return fallback.get();
        }
    }

    private AiBriefingResponse deterministicBriefing(List<WasteFinding> openFindings,
                                                       BigDecimal monthly, BigDecimal annual) {
        List<String> actions = openFindings.stream()
                .sorted(java.util.Comparator.comparing(WasteFinding::getMonthlyWasteUsd).reversed())
                .limit(5)
                .map(finding -> finding.getTitle() + " - recover about $"
                        + finding.getMonthlyWasteUsd().toPlainString() + "/month")
                .toList();
        String plan = openFindings.stream()
                .sorted(java.util.Comparator.comparing(WasteFinding::getMonthlyWasteUsd).reversed())
                .limit(5)
                .map(this::remediationPlan)
                .collect(java.util.stream.Collectors.joining("\n\n"));
        return new AiBriefingResponse(
                "The tenant has $" + monthly.toPlainString()
                        + " in estimated monthly open waste and $" + annual.toPlainString()
                        + " in annualized recovery opportunity.",
                actions.isEmpty() ? List.of("Run a cloud inventory scan to identify optimization opportunities.")
                        : actions,
                monthly, annual, plan.isBlank()
                        ? "No open waste findings require remediation." : plan,
                "DETERMINISTIC_FALLBACK");
    }

    private String remediationPlan(WasteFinding finding) {
        return "Finding: " + finding.getTitle() + "\n"
                + "1. Confirm ownership, business impact, dependencies, and a maintenance window.\n"
                + "2. Verify backups or a rollback path and review recent monitoring data.\n"
                + "3. Review the command below; execute only after approval and provider-side validation.\n"
                + "4. Re-scan and confirm service health and realized savings.\n"
                + "Command: " + (finding.getRemediationCommand() == null
                        ? "No provider command is available." : finding.getRemediationCommand());
    }

    private static BigDecimal amount(Map<String, Object> summary, String key) {
        Object value = summary.get(key);
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
    }
}
