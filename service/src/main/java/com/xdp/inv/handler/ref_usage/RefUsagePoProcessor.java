package com.xdp.inv.handler.ref_usage;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RefUsagePoProcessor implements RefUsageProcessor<RefUsagePoDTO> {

    private final SharedRefUsagePoAPI sharedRefUsagePoAPI;

    @Override
    public void save(RequestContext context, List<RefUsagePoDTO> refUsages) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCompletion(int status) {
                            if (status == STATUS_ROLLED_BACK) sharedRefUsagePoAPI.releaseOther(context, refUsages);
                        }
                    });
        }
        sharedRefUsagePoAPI.processSaveOther(context, refUsages);
    }

    @Override
    public void cancel(RequestContext context, List<RefUsagePoDTO> refUsages) {
        sharedRefUsagePoAPI.processCancelOther(context, refUsages);
    }

}
