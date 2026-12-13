package com.cloudtrim.dashboard;

import com.cloudtrim.waste.WasteFinding;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record FindingResponse(
        UUID id,
        String ruleCode,
        String title,
        String description,
        String status,
        String severity,
        BigDecimal monthlyWasteUsd,
        BigDecimal annualWasteUsd,
        BigDecimal monthlyWasteInr,
        String remediationCommand,
        String resourceName,
        String environment,
        Instant detectedAt
) {
    public static FindingResponse from(WasteFinding finding, BigDecimal usdInr) {
        String resourceName = finding.getCloudResource() == null
                ? null : finding.getCloudResource().getName();
        String environment = finding.getCloudResource() == null
                ? null : finding.getCloudResource().getEnvironment();
        return new FindingResponse(
                finding.getId(),
                finding.getRuleCode(),
                finding.getTitle(),
                finding.getDescription(),
                finding.getStatus().name(),
                finding.getSeverity(),
                finding.getMonthlyWasteUsd(),
                finding.getAnnualWasteUsd(),
                finding.getMonthlyWasteUsd().multiply(usdInr)
                        .setScale(2, java.math.RoundingMode.HALF_UP),
                finding.getRemediationCommand(),
                resourceName,
                environment,
                finding.getDetectedAt());
    }
}
