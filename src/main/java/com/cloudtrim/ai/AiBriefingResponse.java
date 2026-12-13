package com.cloudtrim.ai;

import java.math.BigDecimal;
import java.util.List;

public record AiBriefingResponse(
        String executiveSummary,
        List<String> priorityActions,
        BigDecimal estimatedMonthlyRecoveryUsd,
        BigDecimal estimatedAnnualRecoveryUsd,
        String remediationPlan,
        String mode
) {}
