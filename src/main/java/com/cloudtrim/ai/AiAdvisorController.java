package com.cloudtrim.ai;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/ai")
@PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
public class AiAdvisorController {
    private final FinOpsAiAdvisorService advisorService;

    public AiAdvisorController(FinOpsAiAdvisorService advisorService) {
        this.advisorService = advisorService;
    }

    @PostMapping("/executive-briefing")
    public AiBriefingResponse executiveBriefing() {
        return advisorService.executiveBriefing();
    }

    @PostMapping("/findings/{id}/remediation-guide")
    public AiBriefingResponse remediationGuide(@PathVariable UUID id) {
        return advisorService.remediationGuide(id);
    }
}
