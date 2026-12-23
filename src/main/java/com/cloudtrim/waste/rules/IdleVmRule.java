package com.cloudtrim.waste.rules;

import com.cloudtrim.cloud.CloudAccount;
import com.cloudtrim.cloud.CloudResource;
import com.cloudtrim.waste.WasteFindingCandidate;
import com.cloudtrim.waste.WasteRule;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class IdleVmRule implements WasteRule {
    @Override public String code() { return "IDLE_VM"; }

    @Override
    public Optional<WasteFindingCandidate> evaluate(CloudAccount account, CloudResource resource) {
        if (!"VM".equals(resource.getResourceType()) || !"RUNNING".equalsIgnoreCase(resource.getStatus())) {
            return Optional.empty();
        }
        Object cpu = resource.getMetadata().get("averageCpuPercent");
        Object days = resource.getMetadata().get("runningDays");
        if (cpu instanceof Number cpuValue && days instanceof Number dayValue
                && cpuValue.doubleValue() < 5 && dayValue.intValue() >= 7) {
            String command = usesAzureCli(account)
                    ? "az vm deallocate --ids " + resource.getProviderResourceId()
                    : "aws ec2 stop-instances --instance-ids " + resource.getProviderResourceId()
                            + " --region " + resource.getRegion() + " --dry-run";
            return Optional.of(new WasteFindingCandidate(
                    "Idle virtual machine: " + resource.getName(),
                    "VM has average CPU below 5% for at least 7 days.",
                    "HIGH", resource.getMonthlyCostUsd(),
                    command));
        }
        return Optional.empty();
    }
}
