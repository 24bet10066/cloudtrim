package com.cloudtrim.dashboard;

import com.cloudtrim.common.TenantContext;
import com.cloudtrim.waste.WasteFinding;
import com.cloudtrim.waste.WasteFindingRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DashboardController {
    private final DashboardService dashboardService;
    private final WasteFindingRepository findingRepository;
    private final java.math.BigDecimal usdInr;

    public DashboardController(DashboardService dashboardService, WasteFindingRepository findingRepository,
                               @Value("${cloudtrim.exchange.usd-inr:83}") java.math.BigDecimal usdInr) {
        this.dashboardService = dashboardService;
        this.findingRepository = findingRepository;
        this.usdInr = usdInr;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return dashboardService.summary();
    }

    @GetMapping("/findings")
    public List<FindingResponse> findings(@RequestParam(required = false) WasteFinding.Status status) {
        UUID tenantId = TenantContext.getRequired();
        List<WasteFinding> findings = status == null ? findingRepository.findByTenantId(tenantId)
                : findingRepository.findByTenantIdAndStatus(tenantId, status);
        return findings.stream().map(finding -> FindingResponse.from(finding, usdInr)).toList();
    }

    @GetMapping("/findings/{id}")
    public FindingResponse finding(@PathVariable UUID id) {
        UUID tenantId = TenantContext.getRequired();
        WasteFinding finding = findingRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Finding not found"));
        return FindingResponse.from(finding, usdInr);
    }

    @PostMapping("/findings/{id}/resolve")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public FindingResponse resolve(@PathVariable UUID id) {
        UUID tenantId = TenantContext.getRequired();
        WasteFinding finding = findingRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND));
        finding.resolve(WasteFinding.Status.RESOLVED);
        return FindingResponse.from(findingRepository.save(finding), usdInr);
    }

    @PostMapping("/findings/{id}/ignore")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public FindingResponse ignore(@PathVariable UUID id) {
        UUID tenantId = TenantContext.getRequired();
        WasteFinding finding = findingRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND));
        finding.resolve(WasteFinding.Status.IGNORED);
        return FindingResponse.from(findingRepository.save(finding), usdInr);
    }

    @GetMapping(value = "/export/findings.csv", produces = "text/csv")
    public ResponseEntity<byte[]> export() {
        UUID tenantId = TenantContext.getRequired();
        StringBuilder csv = new StringBuilder(
                "finding_id,rule_code,title,status,severity,monthly_waste_usd,annual_waste_usd,remediation_command,detected_at\n");
        for (WasteFinding finding : findingRepository.findByTenantId(tenantId)) {
            csv.append(csv(finding.getId().toString())).append(',')
                    .append(csv(finding.getRuleCode())).append(',')
                    .append(csv(finding.getTitle())).append(',')
                    .append(csv(finding.getStatus().name())).append(',')
                    .append(csv(finding.getSeverity())).append(',')
                    .append(csv(finding.getMonthlyWasteUsd().toPlainString())).append(',')
                    .append(csv(finding.getAnnualWasteUsd().toPlainString())).append(',')
                    .append(csv(finding.getRemediationCommand())).append(',')
                    .append(csv(finding.getDetectedAt().toString())).append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=findings.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String csv(String value) {
        return "\"" + (value == null ? "" : value.replace("\"", "\"\"")) + "\"";
    }
}
