package com.cloudtrim.waste;

import com.cloudtrim.cloud.CloudAccountRepository;
import com.cloudtrim.common.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduledWasteScanTest {
    private final CloudAccountRepository accounts = mock(CloudAccountRepository.class);
    private final WasteRuleService rules = mock(WasteRuleService.class);
    private final ScheduledWasteScan job = new ScheduledWasteScan(accounts, rules);

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    void failureDoesNotSkipNextWorkspaceOrLeakContext() {
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var seen = new ArrayList<UUID>();
        when(accounts.findDistinctTenantIds()).thenReturn(ids);
        when(rules.runRules()).thenAnswer(call -> {
            var id = TenantContext.getRequired();
            seen.add(id);
            if (!id.equals(ids.get(1))) throw new IllegalStateException("unavailable");
            return 2;
        });
        job.runDaily();
        assertEquals(ids, seen);
        assertThrows(IllegalStateException.class, TenantContext::getRequired);
    }

    @Test
    void emptyInventoryDoesNotRunRules() {
        when(accounts.findDistinctTenantIds()).thenReturn(List.of());
        job.runDaily();
        verifyNoInteractions(rules);
        assertThrows(IllegalStateException.class, TenantContext::getRequired);
    }

    @Test
    void discoveryFailureIsNotReportedAsAnEmptyScan() {
        when(accounts.findDistinctTenantIds()).thenThrow(new IllegalStateException("offline"));
        assertThrows(IllegalStateException.class, job::runDaily);
        verifyNoInteractions(rules);
    }
}
